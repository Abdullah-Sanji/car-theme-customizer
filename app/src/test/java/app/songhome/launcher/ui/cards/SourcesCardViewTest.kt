package app.songhome.launcher.ui.cards

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import app.songhome.launcher.TestSupport
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.ui.Style
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class SourcesCardViewTest {
    private lateinit var activity: Activity

    @Before fun setUp() {
        Style.resetForTest()
        TestSupport.syncBackground()
        activity = TestSupport.setUp(Activity::class.java).get()
        TestSupport.installApp(activity, "com.anghami", "com.anghami.Main", "Anghami")
        TestSupport.installApp(activity, "com.spotify.music", "com.spotify.music.MainActivity", "Spotify")
        for (i in 1..8) TestSupport.installApp(activity, "m.app$i", label = "App$i")
    }

    @After fun tearDown() = TestSupport.reset()

    private fun card(apps: List<String>): SourcesCardView {
        val v = SourcesCardView(activity, apps, AppCatalog.get(activity))
        activity.setContentView(FrameLayout(activity).apply { addView(v, 693, 198) })
        TestSupport.idleMain()
        return v
    }

    @Test fun pillsWithIconAndLabel() {
        val v = card(listOf("com.anghami", "com.spotify.music"))
        val pills = v.pillsForTest()
        assertEquals(2, pills.size)
        assertEquals(listOf("Anghami", "Spotify"), pills.map { (it as SourcesCardView.Pill).label.text.toString() })
        assertTrue((pills[0] as SourcesCardView.Pill).icon.drawable is android.graphics.drawable.BitmapDrawable)
        assertEquals(View.GONE, v.hint.visibility)
    }

    @Test fun uninstalledHidden() {
        val v = card(listOf("com.anghami", "gone.app", "com.spotify.music"))
        assertEquals(listOf("Anghami", "Spotify"), v.apps.map { it.label })
        assertEquals(2, v.pillsForTest().size)
    }

    @Test fun max6() {
        val v = card((1..8).map { "m.app$it" })
        assertEquals(6, v.apps.size)
        assertEquals(6, v.pillsForTest().size)
        val min = (48 * activity.resources.displayMetrics.density).toInt()
        for (p in v.pillsForTest()) assertTrue("${p.width}x${p.height}", p.height >= min && p.right <= v.width && p.bottom <= v.height)
    }

    @Test fun tapLaunchesApp() {
        val v = card(listOf("com.anghami", "com.spotify.music"))
        v.pillsForTest()[1].performClick()
        val started = shadowOf(activity).nextStartedActivity
        assertEquals("com.spotify.music/com.spotify.music.MainActivity", started.component?.flattenToString())
        assertTrue(started.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        TestSupport.idleMain()
        assertEquals(mapOf("com.spotify.music/com.spotify.music.MainActivity" to 1), app.songhome.launcher.apps.UsageCounts.countsBlocking(activity))
    }

    @Test fun tapInertWhileEditing() {
        val v = card(listOf("com.anghami"))
        v.onEditModeChanged(true)
        v.pillsForTest()[0].performClick()
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test fun emptyHint() {
        val v = card(emptyList())
        assertEquals(View.VISIBLE, v.hint.visibility)
        assertEquals("No music apps yet. Long-press, then Edit apps.", v.hint.text.toString())
        assertTrue(v.pillsForTest().isEmpty())
    }

    @Test fun allMissingShowsHint() {
        val v = card(listOf("gone.app"))
        assertEquals(View.VISIBLE, v.hint.visibility)
    }
}
