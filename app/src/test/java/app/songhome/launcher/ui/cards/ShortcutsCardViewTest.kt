package app.songhome.launcher.ui.cards

import app.songhome.launcher.ui.IconSize
import app.songhome.launcher.ui.TextSize
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.Font
import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import app.songhome.launcher.TestSupport
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppLauncher
import app.songhome.launcher.ui.AppTileView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class ShortcutsCardViewTest {
    private lateinit var activity: Activity

    @Before fun setUp() {
        TestSupport.syncBackground()
        activity = TestSupport.setUp(Activity::class.java).get()
        TestSupport.installApp(activity, "com.waze", "com.waze.FreeMapAppActivity", "Waze")
        TestSupport.installApp(activity, "com.spotify.music", "com.spotify.music.MainActivity", "Spotify")
    }

    @After fun tearDown() = TestSupport.reset()

    private fun card(apps: List<String>): ShortcutsCardView {
        val v = ShortcutsCardView(activity, apps, AppCatalog.get(activity))
        // Default landscape shortcuts card: 4x1 cells = 924 x 198 px.
        activity.setContentView(FrameLayout(activity).apply { addView(v, 924, 198) })
        TestSupport.idleMain()
        return v
    }

    private fun tiles(v: ShortcutsCardView) = (0 until v.childCount).map { v.getChildAt(it) }.filterIsInstance<AppTileView>()

    @Test fun emptyShowsHint() {
        val v = card(emptyList())
        assertEquals(View.VISIBLE, v.hint.visibility)
        assertEquals("Long-press to add apps", v.hint.text.toString())
        assertTrue(tiles(v).isEmpty())
    }

    @Test fun missingAppIsNotShown() {
        val v = card(listOf("com.google.android.apps.maps", "com.waze", "com.spotify.music/.MainActivity"))
        assertEquals(listOf("Waze", "Spotify"), tiles(v).map { it.label.text.toString() })
        assertEquals(View.GONE, v.hint.visibility)
    }

    @Test fun allMissingShowsHint() {
        val v = card(listOf("com.not.installed"))
        assertTrue(tiles(v).isEmpty())
        assertEquals(View.VISIBLE, v.hint.visibility)
    }

    @Test fun tapLaunches() {
        val v = card(listOf("com.waze"))
        tiles(v)[0].performClick()
        val started = shadowOf(activity).nextStartedActivity
        assertEquals("com.waze/com.waze.FreeMapAppActivity", started.component?.flattenToString())
        assertTrue(started.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test fun tilesFitTheCardWithMin64dpTargets() {
        val v = card(listOf("com.waze", "com.spotify.music"))
        val min = (64 * activity.resources.displayMetrics.density).toInt()
        for (t in tiles(v)) {
            assertTrue(t.width >= min && t.height >= min)
            assertTrue(t.left >= 0 && t.right <= v.width && t.bottom <= v.height)
            assertEquals(View.VISIBLE, t.label.visibility)
        }
    }

    @Test fun uninstalledAppDisappearsOnRefresh() {
        val v = card(listOf("com.waze", "com.spotify.music"))
        shadowOf(activity.packageManager).removePackage("com.waze")
        AppCatalog.get(activity).invalidate("com.waze")
        v.refresh()
        TestSupport.idleMain()
        assertEquals(listOf("Spotify"), tiles(v).map { it.label.text.toString() })
    }

    @Test fun failedResolveShowsHintNotABlankCard() {
        AppCatalog.onBlockingCall = { throw IllegalStateException("package manager died") }
        val v = card(listOf("com.waze"))
        AppCatalog.onBlockingCall = null
        assertTrue(tiles(v).isEmpty())
        assertEquals(View.VISIBLE, v.hint.visibility)
    }

    @Test fun refreshReloadsIconsEvenForTheSameApps() {
        val v = card(listOf("com.waze"))
        val tile = tiles(v)[0]
        tile.icon.setImageDrawable(null) // stands for the stale icon of the old version
        AppCatalog.get(activity).invalidate("com.waze")
        v.refresh()
        TestSupport.idleMain()
        assertTrue(tiles(v)[0].icon.drawable is android.graphics.drawable.BitmapDrawable)
    }

    @Test fun moreAppsThanFitShowPlusN() {
        for (i in 1..9) TestSupport.installApp(activity, "x.app$i", label = "X$i")
        // 924 x 198 px card: 4 columns x 1 row.
        val v = card((1..9).map { "x.app$it" })
        assertEquals(3, v.visibleTiles)
        assertEquals(View.VISIBLE, v.more.visibility)
        assertEquals("+6", v.more.text.toString())
        assertTrue(v.more.right <= v.width && v.more.width > 0)
        v.more.performClick()
        assertEquals(app.songhome.launcher.ui.AppDrawerActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
    }

    /** M6: re-measuring with the same hidden count must not set the text again (that requests another layout). */
    @Test fun plusNTextIsSetOnlyWhenTheCountChanges() {
        for (i in 1..9) TestSupport.installApp(activity, "x.app$i", label = "X$i")
        val v = card((1..9).map { "x.app$it" })
        val text = v.more.text
        val description = v.more.contentDescription
        v.requestLayout()
        TestSupport.idleMain()
        assertSame("same count: text untouched", text, v.more.text)
        assertSame(description, v.more.contentDescription)
        v.layoutParams = v.layoutParams.apply { width = 462 } // 2 columns x 1 row
        TestSupport.idleMain()
        assertEquals(1, v.visibleTiles)
        assertEquals("+8", v.more.text.toString())
        assertEquals("8 more apps", v.more.contentDescription.toString())
    }

    @Test fun noPlusNWhenEverythingFits() {
        val v = card(listOf("com.waze", "com.spotify.music"))
        assertEquals(2, v.visibleTiles)
        assertEquals(View.INVISIBLE, v.more.visibility)
    }

    @Test fun launchingAMissingAppShowsToastNotCrash() {
        card(emptyList())
        shadowOf(activity.application).checkActivities(true)
        assertEquals(false, AppLauncher.launch(activity, "com.gone/com.gone.Main"))
        assertEquals("App not available", ShadowToast.getTextOfLatestToast())
    }

    @Test fun fontAppliesToCardText() {
        Style.font = Font.SERIF
        val v = card(listOf("com.waze", "com.spotify.music"))
        val ts = StyleCheck.visibleTexts(v)
        assertTrue(ts.isNotEmpty())
        for (t in ts) assertEquals("serif", StyleCheck.family(t.typeface))
    }

    @Test fun extraLargeTextStaysInsideCard() {
        Style.textSize = TextSize.XLARGE
        for ((w, h) in listOf(210 to 200, 240 to 200)) {
            val v = ShortcutsCardView(activity, listOf("com.waze", "com.spotify.music"), AppCatalog.get(activity))
            activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
            TestSupport.idleMain()
            StyleCheck.assertChildrenInside(v)
        }
        val e = ShortcutsCardView(activity, emptyList(), AppCatalog.get(activity))
        activity.setContentView(FrameLayout(activity).apply { addView(e, 210, 200) })
        TestSupport.idleMain()
        StyleCheck.assertChildrenInside(e)
    }

    @Test fun iconSizeAndLabelsFromStyle() {
        val dp = activity.resources.displayMetrics.density
        fun big(): ShortcutsCardView {
            val v = ShortcutsCardView(activity, listOf("com.waze", "com.spotify.music"), AppCatalog.get(activity))
            activity.setContentView(FrameLayout(activity).apply { addView(v, 924, 420) })
            TestSupport.idleMain()
            return v
        }
        val normal = tiles(big())[0].icon.measuredWidth
        assertTrue(normal <= Math.round(72 * dp))
        Style.iconSize = IconSize.LARGE
        val t = tiles(big())[0]
        assertTrue("icon ${t.icon.measuredWidth}", t.icon.measuredWidth <= Math.round(88 * dp) && t.icon.measuredWidth > Math.round(72 * dp))
        Style.iconSize = IconSize.SMALL
        assertTrue(tiles(big())[0].icon.measuredWidth <= Math.round(56 * dp))
        Style.resetForTest()
        Style.showLabels = false
        val labels = tiles(big())
        assertEquals(2, labels.size)
        for (tile in labels) assertEquals(View.GONE, tile.label.visibility)
    }

    @Test fun folderEntryShowsFolderTile() {
        app.songhome.launcher.apps.Folders.setForTest(
            listOf(app.songhome.launcher.apps.Folder("abcd1234", "Car", listOf("com.waze/com.waze.FreeMapAppActivity")))
        )
        val v = card(listOf("com.spotify.music", "folder:abcd1234"))
        assertEquals(listOf("Spotify", "Car"), tiles(v).map { it.label.text.toString() })
        tiles(v)[1].performClick()
        TestSupport.idleMain()
        assertTrue(app.songhome.launcher.ui.FolderPanel.currentForTest()?.isShowing == true)
        assertEquals(null, shadowOf(activity).nextStartedActivity) // no AppLauncher call
    }

    @Test fun unknownFolderEntryNotShown() {
        app.songhome.launcher.apps.Folders.setForTest(emptyList())
        val v = card(listOf("folder:nope0000"))
        assertTrue(tiles(v).isEmpty())
    }
}
