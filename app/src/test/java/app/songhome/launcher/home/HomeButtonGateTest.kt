package app.songhome.launcher.home

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.SettingsActivity
import app.songhome.launcher.TestSupport
import app.songhome.launcher.apps.AppLauncher
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class HomeButtonGateTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val l3 = "com.android.launcher3"
    private val l3Cls = "com.android.launcher3.Launcher"

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        HomeButtonGate.clock = { 0L }
        HomeButtonGate.policy.targets = setOf(HomeTarget(l3, setOf(l3Cls)))
    }

    @After fun tearDown() = TestSupport.reset()

    @Test fun appLauncherNotesOtherHome() {
        AppLauncher.start(app, Intent().setComponent(ComponentName(l3, l3Cls)))
        HomeButtonGate.policy.onWindowStateChanged("com.waze", "x.Y", 100)
        assertEquals(HomeButtonPolicy.NO_ACTION, HomeButtonGate.policy.onWindowStateChanged(l3, l3Cls, 1000))
    }

    @Test fun appLauncherNormalAppDoesNotNote() {
        AppLauncher.start(app, Intent().setComponent(ComponentName("com.waze", "com.waze.Main")))
        HomeButtonGate.policy.onWindowStateChanged("com.waze", "x.Y", 100)
        assertTrue(HomeButtonGate.policy.onWindowStateChanged(l3, l3Cls, 1000) >= 0)
    }

    @Test fun useBydNotesDeliberate() {
        val c = TestSupport.setUp(SettingsActivity::class.java)
        TestSupport.idleMain()
        fun texts(v: View): List<TextView> =
            if (v is TextView) listOf(v)
            else if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()
        texts(c.get().window.decorView).first { it.text.toString() == "Use BYD home screen" }.performClick()
        TestSupport.idleMain()
        HomeButtonGate.policy.onWindowStateChanged("com.waze", "x.Y", 100)
        assertEquals(HomeButtonPolicy.NO_ACTION, HomeButtonGate.policy.onWindowStateChanged(l3, l3Cls, 1000))
    }

    @Test fun noteNeverThrows() {
        HomeButtonGate.noteIfOtherHome(null)
        HomeButtonGate.noteIfOtherHome(Intent())
        HomeButtonGate.noteIfOtherHome(Intent("x").setPackage(null))
    }
}
