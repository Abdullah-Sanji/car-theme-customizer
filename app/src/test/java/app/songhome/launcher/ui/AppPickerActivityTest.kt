package app.songhome.launcher.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Background
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class AppPickerActivityTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        TestSupport.syncBackground()
        TestSupport.installApp(app, "z.app", label = "Zeta")
        TestSupport.installApp(app, "a.app", label = "alpha")
        TestSupport.installApp(app, "b.app", label = "Beta")
    }

    @After fun tearDown() = TestSupport.reset()

    private fun intent(multi: Boolean, selected: List<String>) = Intent(app, AppPickerActivity::class.java)
        .putExtra(AppPickerActivity.EXTRA_MULTI, multi)
        .putStringArrayListExtra(AppPickerActivity.EXTRA_SELECTED, ArrayList(selected))
        .putExtra(AppPickerActivity.EXTRA_CARD_ID, "card-1")
        .putExtra(AppPickerActivity.EXTRA_ORIENTATION, "LANDSCAPE")

    @Test fun listsAppsAlphabeticallyWithBigRows() {
        val c = TestSupport.track(Robolectric.buildActivity(AppPickerActivity::class.java, intent(true, emptyList())).setup())
        TestSupport.idleMain()
        val p = c.get()
        assertEquals(listOf("alpha", "Beta", "Song Home Settings", "Zeta"), p.adapter.apps.map { it.label })
        val row = p.adapter.getView(0, null, p.list)
        assertTrue(row.layoutParams.height >= 96)
        assertTrue(p.saveButton.layoutParams.height >= 96 && p.cancelButton.layoutParams.height >= 96)
    }

    @Test fun preselectsEntriesIncludingBarePackagesAndDropsMissingOnes() {
        val c = TestSupport.track(Robolectric.buildActivity(AppPickerActivity::class.java,
            intent(true, listOf("z.app/.Main", "gone.app/gone.Main", "b.app"))).setup())
        TestSupport.idleMain()
        assertEquals(listOf("z.app/z.app.Main", "b.app/b.app.Main"), c.get().selected)
    }

    @Test fun saveEchoesRequestExtras() {
        val c = TestSupport.track(Robolectric.buildActivity(AppPickerActivity::class.java, intent(true, emptyList())).setup())
        TestSupport.idleMain()
        val p = c.get()
        p.toggle(3)
        p.saveButton.performClick()
        val data = shadowOf(p).resultIntent
        assertEquals(Activity.RESULT_OK, shadowOf(p).resultCode)
        assertEquals("card-1", data.getStringExtra(AppPickerActivity.EXTRA_CARD_ID))
        assertEquals("LANDSCAPE", data.getStringExtra(AppPickerActivity.EXTRA_ORIENTATION))
        assertEquals(listOf("z.app/z.app.Main"), data.getStringArrayListExtra(AppPickerActivity.EXTRA_SELECTED))
    }

    @Test fun selectionSurvivesRotation() {
        val c = TestSupport.track(Robolectric.buildActivity(AppPickerActivity::class.java, intent(true, listOf("b.app/b.app.Main"))).setup())
        TestSupport.idleMain()
        c.get().toggle(0)
        c.recreate()
        TestSupport.idleMain()
        assertEquals(listOf("b.app/b.app.Main", "a.app/a.app.Main"), c.get().selected)
    }

    @Test fun saveDoesNothingBeforeTheListLoads() {
        Background.executor = java.util.concurrent.Executor { } // never loads
        val c = TestSupport.track(Robolectric.buildActivity(AppPickerActivity::class.java, intent(true, listOf("b.app/b.app.Main"))).setup())
        val p = c.get()
        assertFalse(p.saveButton.isEnabled)
        p.saveButton.performClick()
        assertFalse(p.isFinishing)
    }

    @Test fun singleModeHidesSaveAndReturnsTheTappedApp() {
        val c = TestSupport.track(Robolectric.buildActivity(AppPickerActivity::class.java, intent(false, emptyList())).setup())
        TestSupport.idleMain()
        val p = c.get()
        assertEquals(android.view.View.GONE, p.saveButton.visibility)
        p.list.measure(0, 0)
        p.list.performItemClick(null, 1, 0)
        assertTrue(p.isFinishing)
        assertEquals(listOf("b.app/b.app.Main"), shadowOf(p).resultIntent.getStringArrayListExtra(AppPickerActivity.EXTRA_SELECTED))
    }
}
