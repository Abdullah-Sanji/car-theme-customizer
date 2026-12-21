package app.songhome.launcher.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppEntry
import app.songhome.launcher.apps.Folder
import app.songhome.launcher.apps.Folders
import app.songhome.launcher.apps.UsageCounts
import app.songhome.launcher.settings.Prefs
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
        assertEquals(listOf("alpha", "Beta", "Song Home", "Zeta"), labels)
    }

    @Test fun homeAliasNeverListedButEntryIs() {
        val comps = drawer().adapter.apps.map { it.component }
        assertFalse(comps.any { it.endsWith(".HomeAlias") })
        assertTrue("app.songhome.launcher/app.songhome.launcher.EntryActivity" in comps)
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

    // ---- v0.6: search, sort, hidden apps, folders ----

    private fun io(block: () -> Unit) {
        Thread { block() }.apply { start(); join() }
    }

    private fun setPrefs(block: (Prefs) -> Unit) {
        io { block(Prefs.load(app)) }
        Prefs.resetForTest()
    }

    private fun labels(a: AppDrawerActivity) = a.sortedForTest().map { if (it is Folder) "[${it.name}]" else (it as AppEntry).label }

    private fun installExtra() {
        TestSupport.installApp(app, "m.app", label = "Maps")
        TestSupport.installApp(app, "g.app", label = "Gamma")
    }

    private fun search(a: AppDrawerActivity, q: String) {
        a.search.setText(q)
        TestSupport.idleMain()
    }

    @Test fun defaultIsAzWithNoSearchFocus() {
        val a = drawer()
        assertEquals(listOf("alpha", "Beta", "Song Home", "Zeta"), labels(a))
        assertFalse(a.search.hasFocus())
        assertEquals("Search apps", a.search.hint.toString())
        assertFalse(shadowOf(a.getSystemService(android.view.inputmethod.InputMethodManager::class.java)).isSoftInputVisible)
    }

    @Test fun searchFiltersCaseInsensitive() {
        installExtra()
        val a = drawer()
        search(a, "MAP")
        assertEquals(listOf("Maps"), labels(a))
        assertEquals(android.view.View.GONE, a.emptyView.visibility)
        search(a, "zzz")
        assertTrue(labels(a).isEmpty())
        assertEquals(android.view.View.VISIBLE, a.emptyView.visibility)
        assertEquals("No apps found", a.emptyView.text.toString())
        search(a, "")
        assertEquals(android.view.View.GONE, a.emptyView.visibility)
        assertEquals(6, labels(a).size) // all apps back
    }

    @Test fun searchShowsAppsInsideFolders() {
        installExtra()
        TestSupport.writeFolders(app, listOf(Folder("abcd1234", "Car", listOf("m.app/m.app.Main"))))
        val a = drawer()
        assertFalse("Maps" in labels(a))
        search(a, "map")
        assertEquals(listOf("Maps"), labels(a))
    }

    @Test fun mostUsedSortsByCountsThenAz() {
        TestSupport.installApp(app, "d.app", label = "Delta")
        setPrefs { it.appSort = "used" }
        TestSupport.writeUsage(app, mapOf("b.app/b.app.Main" to 5, "z.app/z.app.Main" to 2))
        val a = drawer()
        assertEquals(listOf("Beta", "Zeta", "alpha", "Delta", "Song Home"), labels(a))
    }

    @Test fun foldersFirstAndMembersLeaveList() {
        TestSupport.writeFolders(app, listOf(Folder("abcd1234", "Car", listOf("b.app/b.app.Main", "z.app/z.app.Main"))))
        val a = drawer()
        assertEquals(listOf("[Car]", "alpha", "Song Home"), labels(a))
    }

    @Test fun hiddenAppsLeftOut() {
        installExtra()
        setPrefs { it.hiddenApps = setOf("m.app/m.app.Main") }
        val a = drawer()
        assertFalse("Maps" in labels(a))
        search(a, "map")
        assertTrue(labels(a).isEmpty())
        // still resolvable (a shortcuts card keeps working)
        assertEquals(listOf("m.app/m.app.Main"), io2 { AppCatalog.get(app).resolve(listOf("m.app")).map { it.component } })
    }

    private fun <T> io2(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun longPress(a: AppDrawerActivity, pos: Int) {
        a.grid.measure(0, 0)
        a.grid.onItemLongClickListener.onItemLongClick(a.grid, null, pos, 0)
        TestSupport.idleMain()
    }

    private fun menuItems(p: android.widget.PopupWindow): List<android.widget.TextView> {
        val out = ArrayList<android.widget.TextView>()
        fun walk(v: android.view.View) {
            if (v is android.widget.TextView) out.add(v)
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(p.contentView)
        return out
    }

    @Test fun longPressMenuHideAndFolder() {
        val a = drawer()
        longPress(a, 1) // Beta
        val menu = a.longPressMenuForTest()!!
        assertEquals(listOf("Hide from list", "Add to folder…"), menuItems(menu).map { it.text.toString() })
        menuItems(menu).first { it.text == "Hide from list" }.performClick()
        TestSupport.idleMain()
        assertTrue("b.app/b.app.Main" in Prefs.get(app)!!.hiddenApps)
        assertEquals(listOf("alpha", "Song Home", "Zeta"), labels(a))
        assertEquals(null, a.longPressMenuForTest())
    }

    @Test fun addToNewFolderFromMenu() {
        val a = drawer()
        longPress(a, 0) // alpha
        menuItems(a.longPressMenuForTest()!!).first { it.text == "Add to folder…" }.performClick()
        TestSupport.idleMain()
        a.createFolderForTest("a.app/a.app.Main", "  Trip  ")
        TestSupport.idleMain()
        assertEquals(listOf("[Trip]", "Beta", "Song Home", "Zeta"), labels(a))
        assertEquals(listOf(listOf("a.app/a.app.Main")), Folders.current()!!.map { it.apps })
    }

    @Test fun folderRowMenuAndMemberMenu() {
        TestSupport.writeFolders(app, listOf(Folder("abcd1234", "Car", listOf("b.app/b.app.Main"))))
        val a = drawer()
        longPress(a, 0)
        assertEquals(listOf("Rename", "Delete folder"), menuItems(a.longPressMenuForTest()!!).map { it.text.toString() })
        a.dismissMenuForTest()
        search(a, "beta")
        longPress(a, 0)
        assertEquals(listOf("Hide from list", "Remove from folder"), menuItems(a.longPressMenuForTest()!!).map { it.text.toString() })
        menuItems(a.longPressMenuForTest()!!).first { it.text == "Remove from folder" }.performClick()
        TestSupport.idleMain()
        assertEquals(emptyList<String>(), Folders.current()!!.single().apps)
    }

    @Test fun longPressMenuOffWhenLocked() {
        AppDrawerActivity.lockedCheck = { true }
        val a = drawer()
        longPress(a, 1)
        assertEquals(null, a.longPressMenuForTest())
    }

    @Test fun launchRecordsUsage() {
        val a = drawer()
        a.grid.measure(0, 0)
        a.grid.performItemClick(null, 1, 0)
        assertEquals(mapOf("b.app/b.app.Main" to 1), io2 { UsageCounts.countsBlocking(app) })
    }

    @Test fun tapFolderOpensPanelAndStays() {
        TestSupport.writeFolders(app, listOf(Folder("abcd1234", "Car", listOf("b.app/b.app.Main"))))
        val a = drawer()
        a.grid.measure(0, 0)
        a.grid.performItemClick(null, 0, 0)
        TestSupport.idleMain()
        assertTrue(FolderPanel.currentForTest()?.isShowing == true)
        assertFalse(a.isFinishing)
    }

    private fun openPanelTile(a: AppDrawerActivity): android.view.View {
        a.grid.measure(0, 0)
        a.grid.performItemClick(null, 0, 0)
        TestSupport.idleMain()
        val panel = FolderPanel.currentForTest()!!
        fun tiles(v: android.view.View, out: MutableList<AppTileView>) {
            if (v is AppTileView) out.add(v)
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) tiles(v.getChildAt(i), out)
        }
        val out = ArrayList<AppTileView>()
        tiles(panel.contentView, out)
        return out.single()
    }

    @Test fun folderPanelTileLongPressRemovesFromFolder() {
        TestSupport.writeFolders(app, listOf(Folder("abcd1234", "Car", listOf("b.app/b.app.Main"))))
        val a = drawer()
        val tile = openPanelTile(a)
        assertTrue(tile.performLongClick())
        TestSupport.idleMain()
        val menu = a.longPressMenuForTest()!!
        assertEquals(listOf("Remove from folder"), menuItems(menu).map { it.text.toString() })
        menuItems(menu).single().performClick()
        TestSupport.idleMain()
        assertEquals(emptyList<String>(), Folders.current()!!.single().apps)
        assertTrue("Beta is back in the list", "Beta" in labels(a))
    }

    @Test fun folderPanelTileLongPressBlockedWhenLocked() {
        TestSupport.writeFolders(app, listOf(Folder("abcd1234", "Car", listOf("b.app/b.app.Main"))))
        val a = drawer()
        val tile = openPanelTile(a)
        AppDrawerActivity.lockedCheck = { true }
        tile.performLongClick()
        TestSupport.idleMain()
        assertEquals(null, a.longPressMenuForTest())
        assertEquals(listOf("b.app/b.app.Main"), Folders.current()!!.single().apps)
        assertEquals(app.getString(EditController.LOCKED), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test fun reopeningListKeepsNewerInMemoryFolders() {
        TestSupport.writeFolders(app, listOf(Folder("abcd1234", "Car", listOf("b.app/b.app.Main"))))
        drawer()
        Folders.setForTest(listOf(Folder("abcd1234", "Car", emptyList()))) // an edit whose write is still queued
        val a2 = drawer()
        assertEquals(emptyList<String>(), Folders.current()!!.single().apps)
        assertTrue("Beta listed again", "Beta" in labels(a2))
    }

    @Suppress("DEPRECATION")
    @Test fun backCloses() {
        val a = drawer()
        a.onBackPressed()
        assertTrue(a.isFinishing)
    }

    @Test fun valetFiltersListAndSearch() {
        TestSupport.installApp(app, "com.whatsapp", "com.whatsapp.Main", "WhatsApp")
        setPrefs { it.valetOn = true }
        val a = drawer()
        assertFalse("WhatsApp" in labels(a))
        assertTrue("Beta" in labels(a))
        search(a, "wha")
        assertTrue(labels(a).isEmpty())
        assertEquals("No apps found", a.emptyView.text.toString())
        assertEquals(android.view.View.VISIBLE, a.emptyView.visibility)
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
