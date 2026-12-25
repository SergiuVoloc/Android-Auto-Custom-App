package com.sergiuvoloc.carlauncher.split

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import com.sergiuvoloc.carlauncher.R
import com.sergiuvoloc.carlauncher.media.YouTubeMusicController
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Opens Maps and YouTube Music side by side and drags the divider towards 70/30.
 *
 * Android has no public way to size a split, hence the accessibility service. It only acts when
 * asked to by [SplitActivity], and only looks at which apps' windows are where, not their content.
 */
class SplitScreenService : AccessibilityService() {

    private val scope = MainScope()
    private var job: Job? = null

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        scope.cancel()
        super.onDestroy()
    }

    fun openMapsAndMusic() {
        job?.cancel()
        job = scope.launch {
            // From Android 12L, launching "adjacent" starts a split by itself. Before that, the
            // split has to exist first. Firmware varies, so fall back to toggling either way.
            val divider = openPair(toggleFirst = Build.VERSION.SDK_INT < 32) ?: openPair(toggleFirst = true)
            if (divider == null) {
                Toast.makeText(this@SplitScreenService, R.string.split_unsupported, Toast.LENGTH_LONG).show()
                return@launch
            }
            delay(SETTLE_MS)
            resize()
        }
    }

    private suspend fun openPair(toggleFirst: Boolean): Rect? {
        open(MAPS, 0)
        waitFor(APP_TIMEOUT_MS) { appBounds(MAPS) }
        delay(SETTLE_MS)
        if (toggleFirst && divider() == null) {
            performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            delay(SETTLE_MS)
        }
        open(YouTubeMusicController.PACKAGE, Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        return waitFor(SPLIT_TIMEOUT_MS) { divider() }
    }

    private fun open(pkg: String, flags: Int) {
        packageManager.getLaunchIntentForPackage(pkg)
            ?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or flags)) }
    }

    private fun resize() {
        val divider = divider() ?: return
        val screen = DisplayMetrics().also {
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(it)
        }
        val sideBySide = divider.height() > divider.width()
        val length = if (sideBySide) screen.widthPixels else screen.heightPixels
        val from = if (sideBySide) divider.exactCenterX() else divider.exactCenterY()
        val maps = appBounds(MAPS)
        val mapsFirst = maps == null || (if (sideBySide) maps.exactCenterX() else maps.exactCenterY()) < from
        val to = length * if (mapsFirst) MAPS_SHARE else 1 - MAPS_SHARE
        if (abs(to - from) < length * CLOSE_ENOUGH) return

        fun path(a: Float, b: Float) = Path().apply {
            if (sideBySide) {
                moveTo(a, divider.exactCenterY())
                lineTo(b, divider.exactCenterY())
            } else {
                moveTo(divider.exactCenterX(), a)
                lineTo(divider.exactCenterX(), b)
            }
        }
        // Holding still at the end stops Android treating the drag as a fling, which could close an app.
        val drag = StrokeDescription(path(from, to), 0, DRAG_MS, true)
        dispatchGesture(
            GestureDescription.Builder().addStroke(drag).build(),
            object : GestureResultCallback() {
                override fun onCompleted(gesture: GestureDescription) {
                    val hold = drag.continueStroke(path(to, to + 1), 0, HOLD_MS, false)
                    dispatchGesture(GestureDescription.Builder().addStroke(hold).build(), null, null)
                }
            },
            null,
        )
    }

    private fun divider(): Rect? = windows
        .firstOrNull { it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }
        ?.bounds()

    private fun appBounds(pkg: String): Rect? = windows
        .firstOrNull {
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root?.packageName?.toString() == pkg
        }
        ?.bounds()

    private fun AccessibilityWindowInfo.bounds() = Rect().also(::getBoundsInScreen)

    private suspend fun <T : Any> waitFor(timeoutMs: Long, find: () -> T?): T? {
        repeat((timeoutMs / POLL_MS).toInt()) {
            find()?.let { return it }
            delay(POLL_MS)
        }
        return find()
    }

    companion object {
        const val MAPS = "com.google.android.apps.maps"
        const val MAPS_SHARE = 0.7f

        private const val CLOSE_ENOUGH = 0.05f
        private const val POLL_MS = 200L
        private const val SETTLE_MS = 800L
        private const val APP_TIMEOUT_MS = 4_000L
        private const val SPLIT_TIMEOUT_MS = 4_000L
        private const val DRAG_MS = 600L
        private const val HOLD_MS = 300L

        /** Set while the user has the service switched on. */
        var instance: SplitScreenService? = null
            private set
    }
}
