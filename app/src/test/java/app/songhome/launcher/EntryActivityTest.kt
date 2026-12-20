package app.songhome.launcher

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.safety.HomeSwitch
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class EntryActivityTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() { TestSupport.reset(); TestSupport.syncBackground() }
    @After fun tearDown() { TestSupport.reset() }

    private fun launch(): EntryActivity {
        val c = TestSupport.track(Robolectric.buildActivity(EntryActivity::class.java).create())
        TestSupport.idleMain()
        return c.get()
    }

    private fun next(a: EntryActivity): Intent? = shadowOf(a).nextStartedActivity

    @Test fun opensHomeWithTheV030LauncherIntent() {
        EntryActivity.homeEnabled = { true }
        val a = launch()
        val i = next(a)!!
        assertEquals(ComponentName("app.songhome.launcher", "app.songhome.launcher.HomeAlias"), i.component)
        assertEquals(Intent.ACTION_MAIN, i.action)
        assertEquals(setOf(Intent.CATEGORY_LAUNCHER), i.categories)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED != 0)
        assertTrue(a.isFinishing)
    }

    @Test fun opensSettingsWhenSwitchedOff() {
        EntryActivity.homeEnabled = { false }
        val a = launch()
        val i = next(a)!!
        assertEquals(SettingsActivity::class.java.name, i.component!!.className)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(a.isFinishing)
    }

    @Test fun opensSettingsWhenCheckFails() {
        EntryActivity.homeEnabled = { throw RuntimeException("pm died") }
        val a = launch()
        assertEquals(SettingsActivity::class.java.name, next(a)!!.component!!.className)
    }

    @Test fun opensSettingsWhenHomeStartFails() {
        EntryActivity.homeEnabled = { true }
        EntryActivity.starter = { _, _ -> throw ActivityNotFoundException("gone") }
        val a = launch()
        assertEquals(SettingsActivity::class.java.name, next(a)!!.component!!.className)
        assertTrue(a.isFinishing)
    }

    @Test fun routesOnlyOnce() {
        EntryActivity.homeEnabled = { true }
        val a = launch()
        assertNotNull(next(a))
        TestSupport.idleMain()
        assertNull(next(a))
    }

    @Test fun afterHandBackEntryStaysEnabledAndOpensSettings() {
        val pm = app.packageManager
        HomeSwitch.handBackToByd(app, "test")
        val entry = ComponentName(app, EntryActivity::class.java)
        assertNotEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, pm.getComponentEnabledSetting(entry))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            pm.getComponentEnabledSetting(ComponentName("app.songhome.launcher", EntryActivity.ALIAS)))
        val names = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName == app.packageName }.map { it.activityInfo.name }
        assertEquals(listOf(EntryActivity::class.java.name), names)
        val a = launch()
        assertEquals(SettingsActivity::class.java.name, next(a)!!.component!!.className)
    }

    @Test fun opensSettingsAfterTimeoutWhenTheCheckNeverRuns() {
        EntryActivity.homeEnabled = { true }
        Background.switchExecutor = java.util.concurrent.Executor { /* never runs */ }
        val c = TestSupport.track(Robolectric.buildActivity(EntryActivity::class.java).create())
        val a = c.get()
        TestSupport.idleMain()
        assertNull(next(a))
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(EntryActivity.TIMEOUT_MS + 100))
        assertEquals(SettingsActivity::class.java.name, next(a)!!.component!!.className)
        assertTrue(a.isFinishing)
    }

    @Test fun lateAnswerAfterTimeoutDoesNotRouteTwice() {
        EntryActivity.homeEnabled = { true }
        var queued: Runnable? = null
        Background.switchExecutor = java.util.concurrent.Executor { queued = it }
        val a = TestSupport.track(Robolectric.buildActivity(EntryActivity::class.java).create()).get()
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(EntryActivity.TIMEOUT_MS + 100))
        assertNotNull(next(a))
        queued!!.run()
        TestSupport.idleMain()
        assertNull(next(a))
    }

    @Test fun entryWindowIsNotTouchableWhileWaiting() {
        EntryActivity.homeEnabled = { true }
        Background.switchExecutor = java.util.concurrent.Executor { }
        val a = TestSupport.track(Robolectric.buildActivity(EntryActivity::class.java).create()).get()
        assertTrue(a.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
    }
}
