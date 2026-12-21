package app.songhome.launcher.ui

import android.app.Activity
import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import app.songhome.launcher.Background
import app.songhome.launcher.TestSupport
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.Folder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class FolderPanelTest {
    private lateinit var activity: Activity
    private lateinit var anchor: View
    private val folder = Folder("abcd1234", "Car", listOf("a.app/a.app.Main", "gone.app/gone.Main", "b.app/b.app.Main"))

    @Before fun setUp() {
        TestSupport.syncBackground()
        activity = TestSupport.setUp(Activity::class.java).get()
        TestSupport.installApp(activity, "a.app", label = "Alpha")
        TestSupport.installApp(activity, "b.app", label = "Beta")
        anchor = View(activity)
        activity.setContentView(FrameLayout(activity).apply { addView(anchor, 200, 200) })
        TestSupport.idleMain()
    }

    @After fun tearDown() { FolderPanel.dismissAll(); TestSupport.reset() }

    private fun tiles(v: View): List<AppTileView> =
        if (v is AppTileView) listOf(v)
        else if (v is ViewGroup) (0 until v.childCount).flatMap { tiles(v.getChildAt(it)) } else emptyList()

    @Test fun showsMembersAndLaunches() {
        val launched = ArrayList<String>()
        val popup = FolderPanel.show(anchor, folder, AppCatalog.get(activity)) { launched.add(it) }
        TestSupport.idleMain()
        assertTrue(popup.isShowing)
        val t = tiles(popup.contentView)
        assertEquals(listOf("Alpha", "Beta"), t.map { it.label.text.toString() }) // the missing app is not shown
        t[1].performClick()
        assertEquals(listOf("b.app/b.app.Main"), launched)
        assertFalse(popup.isShowing)
    }

    @Test fun closesOnOutsideTapAndStop() {
        val popup = FolderPanel.show(anchor, folder, AppCatalog.get(activity)) { }
        TestSupport.idleMain()
        assertTrue(popup.isShowing)
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, -50f, -50f, 0)
        popup.contentView.rootView.dispatchTouchEvent(down)
        TestSupport.idleMain()
        assertFalse(popup.isShowing)
        val again = FolderPanel.show(anchor, folder, AppCatalog.get(activity)) { }
        assertTrue(again.isShowing)
        assertEquals(again, FolderPanel.currentForTest())
        FolderPanel.dismissAll()
        assertFalse(again.isShowing)
        assertEquals(null, FolderPanel.currentForTest())
    }

    @Test fun iconComposesOffMainAtRequestedSize() {
        var bmp: Bitmap? = null
        Background.run { bmp = FolderIcon.compose(AppCatalog.get(activity), folder.apps, 72) }
        assertNotNull(bmp)
        assertEquals(72, bmp!!.width)
        assertEquals(72, bmp!!.height)
    }
}
