package com.sergiuvoloc.carlauncher

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Head units report arbitrary densities, so dp sizes would vary wildly between them. This makes
 * every screen 600dp tall: 2000x1200 is always laid out as 1000x600dp.
 */
abstract class ScaledActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (newBase.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
            .defaultDisplay.getRealMetrics(metrics)
        val shortSide = minOf(metrics.widthPixels, metrics.heightPixels)
        if (shortSide > 0) {
            applyOverrideConfiguration(Configuration().apply {
                densityDpi = densityFor(shortSide)
                fontScale = 1f
            })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    companion object {
        const val DESIGN_HEIGHT_DP = 600
        fun densityFor(shortSidePx: Int) =
            shortSidePx * DisplayMetrics.DENSITY_DEFAULT / DESIGN_HEIGHT_DP
    }
}
