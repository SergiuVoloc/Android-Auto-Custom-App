package com.sergiuvoloc.carlauncher.photos

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A problem the user has to fix; retrying won't help. */
class SetupException(message: String) : Exception(message)

data class DeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val intervalSeconds: Int,
    val expiresInSeconds: Int,
)

enum class SignInResult { PENDING, SLOW_DOWN, SIGNED_IN }

/** Where the long-lived sign-in is kept. Empty means signed out. */
interface TokenStore {
    var refreshToken: String
}

/**
 * Microsoft's device code sign-in: the head unit shows a short code, and the password is only ever
 * typed on the user's phone.
 */
class OneDriveAuth(
    private val clientId: String,
    private val store: TokenStore,
    private val baseUrl: String = "https://login.microsoftonline.com",
) {
    private var accessToken: String? = null
    private var expiresAtNanos = 0L

    fun requestCode(): DeviceCode {
        val (status, reply) = post("devicecode", "client_id" to clientId, "scope" to SCOPE)
        if (status != 200) throw errorFor(status, reply)
        return DeviceCode(
            deviceCode = reply.getString("device_code"),
            userCode = reply.getString("user_code"),
            verificationUrl = reply.getString("verification_uri"),
            intervalSeconds = reply.optInt("interval", 5),
            expiresInSeconds = reply.optInt("expires_in", 900),
        )
    }

    fun poll(code: DeviceCode): SignInResult {
        val (status, reply) = post(
            "token",
            "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
            "client_id" to clientId,
            "device_code" to code.deviceCode,
        )
        if (status == 200) {
            save(reply)
            return SignInResult.SIGNED_IN
        }
        return when (reply.optString("error")) {
            "authorization_pending" -> SignInResult.PENDING
            "slow_down" -> SignInResult.SLOW_DOWN
            "authorization_declined", "access_denied" -> throw SetupException("Sign-in was declined")
            "expired_token" -> throw SetupException("The code expired. Try again")
            else -> throw errorFor(status, reply)
        }
    }

    @Synchronized
    fun accessToken(): String {
        accessToken?.takeIf { System.nanoTime() < expiresAtNanos }?.let { return it }
        val refreshToken = store.refreshToken
        if (refreshToken.isEmpty()) throw SetupException(SIGN_IN_AGAIN)
        val (status, reply) = post(
            "token",
            "grant_type" to "refresh_token",
            "client_id" to clientId,
            "refresh_token" to refreshToken,
            "scope" to SCOPE,
        )
        if (status != 200) {
            if (reply.optString("error") in setOf("invalid_grant", "interaction_required")) {
                store.refreshToken = ""
                throw SetupException(SIGN_IN_AGAIN)
            }
            throw errorFor(status, reply)
        }
        save(reply)
        return accessToken!!
    }

    @Synchronized
    fun invalidate() {
        accessToken = null
    }

    @Synchronized
    private fun save(reply: JSONObject) {
        accessToken = reply.getString("access_token")
        expiresAtNanos = System.nanoTime() + (reply.optLong("expires_in", 3600) - 300) * 1_000_000_000L
        // Microsoft replaces the refresh token on use.
        reply.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { store.refreshToken = it }
    }

    private fun errorFor(status: Int, reply: JSONObject): Exception {
        if (status == 429 || status >= 500) return IOException("Microsoft sign-in is busy ($status)")
        val code = Regex("AADSTS\\d+").find(reply.optString("error_description"))?.value
            ?: reply.optString("error")
        return SetupException("Microsoft refused the sign-in ($code). Check the app ID and its settings")
    }

    private fun post(path: String, vararg form: Pair<String, String>): Pair<Int, JSONObject> {
        val connection = URL("$baseUrl/common/oauth2/v2.0/$path").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            val body = form.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
            connection.outputStream.use { it.write(body.toByteArray()) }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            return status to JSONObject(stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } catch (e: JSONException) {
            // Typically a Wi-Fi login page answering instead of Microsoft.
            throw IOException("Unexpected reply from Microsoft", e)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val SCOPE = "Files.Read offline_access"
        const val SIGN_IN_AGAIN = "Sign in to OneDrive in Settings"
    }
}
