package com.sergiuvoloc.carlauncher

import android.accessibilityservice.AccessibilityService
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PathMeasure
import android.graphics.Rect
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ApplicationProvider
import com.sergiuvoloc.carlauncher.media.YouTubeMusicController
import com.sergiuvoloc.carlauncher.split.SplitActivity
import com.sergiuvoloc.carlauncher.split.SplitScreenService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w2000dp-h1200dp-land-mdpi")
class SplitScreenTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val controller = Robolectric.buildService(SplitScreenService::class.java)
    private val service get() = controller.get()
    private val adjacent = Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT

    @Before
    fun setUp() {
        for (pkg in listOf(SplitScreenService.MAPS, YouTubeMusicController.PACKAGE)) {
            val component = ComponentName(pkg, "$pkg.Main")
            shadowOf(app.packageManager).apply {
                addActivityIfNotPresent(component)
                addIntentFilterForActivity(
                    component,
                    IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
                )
            }
        }
    }

    @After
    fun tearDown() {
        if (SplitScreenService.instance != null) controller.destroy()
    }

    private fun connect() {
        controller.create()
        AccessibilityService::class.java.getDeclaredMethod("onServiceConnected")
            .apply { isAccessible = true }.invoke(service)
    }

    private fun window(type: Int, bounds: Rect, pkg: String? = null): AccessibilityWindowInfo {
        val window = AccessibilityWindowInfo.obtain()
        shadowOf(window).apply {
            setType(type)
            setBoundsInScreen(bounds)
            if (pkg != null) setRoot(AccessibilityNodeInfo.obtain().apply { packageName = pkg })
        }
        return window
    }

    private fun show(vararg windows: AccessibilityWindowInfo) = shadowOf(service).setWindows(windows.toList())
    private fun maps(left: Int, right: Int) =
        window(AccessibilityWindowInfo.TYPE_APPLICATION, Rect(left, 0, right, 1200), SplitScreenService.MAPS)
    private fun divider(x: Int) =
        window(AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER, Rect(x - 10, 0, x + 10, 1200))

    private fun tapIcon() = Robolectric.buildActivity(SplitActivity::class.java).create().get()
    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun nextStarted(): Intent? = shadowOf(app).nextStartedActivity

    /** Where the finger goes down and where it is lifted after the first stroke. */
    private fun drag(): Pair<Float, Float> {
        val path = shadowOf(service).gesturesDispatched.first().description().getStroke(0).path
        val measure = PathMeasure(path, false)
        val point = FloatArray(2)
        measure.getPosTan(0f, point, null)
        val from = point[0]
        measure.getPosTan(measure.length, point, null)
        return from to point[0]
    }

    @Test
    fun `explains the service before it is switched on`() {
        val activity = tapIcon()
        ShadowAlertDialog.getLatestAlertDialog().getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        pass(100)
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(activity).nextStartedActivity.action)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun `opens both apps and gives Maps 70 percent`() {
        connect()
        show(maps(0, 2000))
        assertTrue(tapIcon().isFinishing)
        pass(500)
        assertEquals(SplitScreenService.MAPS, nextStarted()!!.component!!.packageName)
        pass(500)
        val music = nextStarted()!!
        assertEquals(YouTubeMusicController.PACKAGE, music.component!!.packageName)
        assertEquals(adjacent, music.flags and adjacent)
        assertTrue(shadowOf(service).globalActionsPerformed.isEmpty())

        show(maps(0, 990), divider(1000))
        pass(2_000)
        assertEquals(1000f to 1400f, drag())
    }

    @Test
    fun `Maps still gets 70 percent on the right`() {
        connect()
        show(maps(1010, 2000), divider(1000))
        tapIcon()
        pass(3_000)
        assertEquals(1000f to 600f, drag())
    }

    @Test
    fun `leaves a good split alone`() {
        connect()
        show(maps(0, 1330), divider(1340))
        tapIcon()
        pass(3_000)
        assertTrue(shadowOf(service).gesturesDispatched.isEmpty())
    }

    @Test
    fun `tries the older method and then gives up`() {
        connect()
        show(maps(0, 2000))
        tapIcon()
        pass(20_000)
        assertEquals(
            listOf(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN),
            shadowOf(service).globalActionsPerformed,
        )
        assertTrue(shadowOf(service).gesturesDispatched.isEmpty())
    }

    @Test
    @Config(sdk = [29])
    fun `Android 10 splits the screen before opening the second app`() {
        connect()
        show(maps(0, 2000))
        tapIcon()
        pass(1_000)
        assertEquals(
            listOf(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN),
            shadowOf(service).globalActionsPerformed,
        )
        assertEquals(SplitScreenService.MAPS, nextStarted()!!.component!!.packageName)
        assertEquals(null, nextStarted())
        pass(1_000)
        assertEquals(YouTubeMusicController.PACKAGE, nextStarted()!!.component!!.packageName)
    }
}
