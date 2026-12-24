package com.sergiuvoloc.carlauncher.settings

/** Set-up details read from a small text file, one per line in any order. */
data class ConfigImport(
    val folderLink: String? = null,
    val apiKey: String? = null,
    val clientId: String? = null,
) {
    companion object {
        private val GUID = Regex("\\b[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}\\b")
        private val API_KEY = Regex("[A-Za-z0-9._-]{30,}")

        fun parse(text: String): ConfigImport {
            val lines = text.removePrefix("\uFEFF").lines().map { it.trim() }
            return ConfigImport(
                folderLink = lines.firstOrNull { "drive.google.com" in it },
                apiKey = lines.firstOrNull { API_KEY.matches(it) && !GUID.matches(it) },
                clientId = clientId(text),
            )
        }

        /** Finds a Microsoft application (client) ID. */
        fun clientId(text: String): String? = GUID.find(text)?.value
    }
}
