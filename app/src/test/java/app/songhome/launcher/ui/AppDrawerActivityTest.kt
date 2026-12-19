package app.songhome.launcher.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
abstract class AppDrawerActivityTestBase {
    protected val app: Application = ApplicationProvider.getApplicationContext()
    protected abstract val columns: Int

    @Before fun setUp() {
        TestSupport.syncBackground()
        TestSupport.installApp(app, "z.app", label = "Zeta")
        TestSupport.installApp(app, "a.app", label = "alpha")
        TestSupport.installApp(app, "b.app", label = "Beta")
    }

    @After fun tearDown() = TestSupport.reset()

    private fun drawer(): AppDrawerActivity {
        val a = TestSupport.setUp(AppDrawerActivity::class.java).get()
        TestSupport.idleMain()
        return a
    }

    @Test fun alphabeticalAndExcludesHomeAlias() {
        val labels = drawer().adapter.apps.map { it.label }
        assertEquals(listOf("alpha", "Beta", "Song Home Settings", "Zeta"), labels)
    }

    @Test fun homeAliasNeverListedButSettingsIs() {
        val comps = drawer().adapter.apps.map { it.component }
        assertFalse(comps.any { it.endsWith(".HomeAlias") })
        assertTrue("app.songhome.launcher/app.songhome.launcher.SettingsActivity" in comps)
    }

    @Test fun columnsPerOrientation() {
        assertEquals(columns, drawer().grid.numColumns)
    }

    @Test fun tapLaunchesAndCloses() {
        val a = drawer()
        a.grid.measure(0, 0)
        a.grid.performItemClick(null, 1, 0)
        assertEquals("b.app/b.app.Main", shadowOf(a).nextStartedActivity.component?.flattenToString())
        assertTrue(a.isFinishing)
    }

    @Suppress("DEPRECATION")
    @Test fun backCloses() {
        val a = drawer()
        a.onBackPressed()
        assertTrue(a.isFinishing)
    }
}

@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class AppDrawerActivityLandscapeTest : AppDrawerActivityTestBase() {
    override val columns = 6
}

@Config(sdk = [29], qualifiers = "w720dp-h1280dp-port-hdpi")
class AppDrawerActivityPortraitTest : AppDrawerActivityTestBase() {
    override val columns = 4
}
