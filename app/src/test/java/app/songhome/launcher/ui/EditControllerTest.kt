package app.songhome.launcher.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Rect
import android.os.Looper
import android.os.StrictMode
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Background
import app.songhome.launcher.FakeMediaSource
import app.songhome.launcher.HomeActivity
import app.songhome.launcher.R
import app.songhome.launcher.TestSupport
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.DefaultLayouts
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.LayoutPreset
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.NavApp
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.layout.Place
import app.songhome.launcher.places.PlacesEditActivity
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.UsbRescue
import app.songhome.launcher.safety.Verdict
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Edit mode, driven through the real HomeActivity on the car's landscape screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class EditControllerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val defaultLoader = HomeActivity.layoutLoader
    private val defaultWriter = LayoutSaves.writer

    /** Leaves free space at cols 2-3 rows 0-1 and cols 4-7 rows 2-3. */
    private val seeded = HomeLayout(
        cards = listOf(
            Card("clock", CardType.CLOCK, 0, 0, 2, 2),
            Card("music", CardType.MUSIC, 4, 0, 4, 2),
            Card("shortcuts", CardType.SHORTCUTS, 0, 2, 4, 2),
        ),
        dock = emptyList(),
    )

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        NowPlaying.factory = { FakeMediaSource() }
        UsbRescue.resetForTest()
        HomeActivity.resetForTest()
        HomeActivity.verdictProvider = { Verdict.NORMAL }
        HomeActivity.background = { Thread(it).apply { start(); join() } }
        RescueScanner.factory = { RescueScanner(File(tmp.root, "storage")) }
        LayoutSaves.resetForTest()
        LayoutSaves.executor = offMainSync
        io { File(app.filesDir, "layouts").deleteRecursively() }
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit(); Prefs.load(app).firstRunDone = true } // no first-run Settings
    }

    @After fun tearDown() {
        TestSupport.reset()
        NowPlaying.factory = { NowPlaying(it) }
        HomeActivity.layoutLoader = defaultLoader
        HomeActivity.resetForTest()
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        RescueScanner.factory = { RescueScanner() }
        LayoutSaves.writer = defaultWriter
        LayoutSaves.resetForTest()
        io { File(app.filesDir, "layouts").deleteRecursively() }
    }

    /** Runs the save on a real helper thread and waits for it, like production minus the queueing. */
    private val offMainSync = Executor { r -> Thread(r).apply { start(); join() } }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun store() = LayoutStore(File(app.filesDir, "layouts"))
    private fun stored(o: Orientation = Orientation.LANDSCAPE) = io { store().load(o) }
    private fun fileExists(o: Orientation) =
        io { File(app.filesDir, if (o == Orientation.LANDSCAPE) "layouts/layout-landscape.json" else "layouts/layout-portrait.json").isFile }
    private fun seed(l: HomeLayout, o: Orientation = Orientation.LANDSCAPE) = io { store().save(o, l) }

    private lateinit var ctl: ActivityController<HomeActivity>
    private val home get() = ctl.get()
    private val edit get() = home.editController!!
    private val grid get() = home.findViewById<CardGridView>(R.id.card_area)
    private val overlay get() = home.findViewById<EditOverlay>(R.id.edit_overlay)
    private val dock get() = home.findViewById<DockView>(R.id.dock)

    private fun start(): HomeActivity {
        ctl = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).setup())
        idle()
        return home
    }

    private fun idle() = TestSupport.idleMain()
    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private var downTime = 0L

    private fun send(target: View, action: Int, x: Float, y: Float) {
        if (action == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        target.dispatchTouchEvent(e)
        e.recycle()
    }

    /** Centre of [v] in window coordinates. */
    private fun centreInWindow(v: View): Pair<Float, Float> {
        val loc = IntArray(2)
        v.getLocationInWindow(loc)
        return (loc[0] + v.width / 2f) to (loc[1] + v.height / 2f)
    }

    /** Presses [v] through the window for [ms], as a finger would. */
    private fun press(v: View, ms: Long) {
        val root = home.window.decorView
        val (x, y) = centreInWindow(v)
        send(root, MotionEvent.ACTION_DOWN, x, y)
        idleFor(ms)
        send(root, MotionEvent.ACTION_UP, x, y)
        idle()
    }

    private fun enterEdit() {
        press(grid.viewFor("clock")!!, 700)
        assertTrue(edit.editing)
    }

    private fun rectOf(c: Card) = grid.cardRect(c)
    private fun card(id: String) = edit.layout!!.cards.first { it.id == id }

    /** Drags card [id] by finger in overlay coordinates so its top-left lands on [target]'s cell. */
    private fun drag(id: String, target: Card) {
        val from = rectOf(card(id))
        val to = rectOf(target)
        val x = from.exactCenterX()
        val y = from.exactCenterY()
        val dx = (to.left - from.left).toFloat()
        val dy = (to.top - from.top).toFloat()
        send(overlay, MotionEvent.ACTION_DOWN, x, y)
        for (i in 1..4) send(overlay, MotionEvent.ACTION_MOVE, x + dx * i / 4, y + dy * i / 4)
        send(overlay, MotionEvent.ACTION_UP, x + dx, y + dy)
        idle()
    }

    /** Drags card [id]'s resize handle so the card would span [w] x [h] cells. */
    private fun resize(id: String, w: Int, h: Int) {
        val c = card(id)
        val from = rectOf(c)
        val to = rectOf(c.copy(w = w, h = h))
        val handle = overlay.decorFor(id)!!.handle
        val x = handle.left + handle.width / 2f
        val y = handle.top + handle.height / 2f
        val dx = (to.right - from.right).toFloat()
        val dy = (to.bottom - from.bottom).toFloat()
        send(overlay, MotionEvent.ACTION_DOWN, x, y)
        for (i in 1..4) send(overlay, MotionEvent.ACTION_MOVE, x + dx * i / 4, y + dy * i / 4)
        send(overlay, MotionEvent.ACTION_UP, x + dx, y + dy)
        idle()
    }

    @Test fun longPressEntersEditMode() {
        start()
        assertFalse(edit.editing)
        assertEquals(View.GONE, overlay.visibility)
        press(grid.viewFor("clock")!!, 300)
        assertFalse("a short press is not a long-press", edit.editing)
        press(grid.viewFor("clock")!!, 650)
        assertTrue(edit.editing)
        assertTrue(grid.editMode)
        assertTrue(dock.editMode)
        assertEquals(View.VISIBLE, overlay.visibility)
        // Every card gets its remove button and resize handle, both at least 64 dp (96 px at hdpi).
        for (c in edit.layout!!.cards) {
            val d = overlay.decorFor(c.id)!!
            assertTrue(d.remove.width >= 96 && d.remove.height >= 96)
            assertTrue(d.handle.width >= 96 && d.handle.height >= 96)
        }
        assertTrue(overlay.addButton.height >= 96)
        assertTrue(overlay.doneButton.height >= 96)
        overlay.doneButton.performClick()
        assertFalse(edit.editing)
        assertEquals(View.GONE, overlay.visibility)
    }

    @Test fun longPressOnEmptyShortcutsCardAndOnDockEntersEditMode() {
        start()
        val shortcuts = grid.viewFor("shortcuts") as app.songhome.launcher.ui.cards.ShortcutsCardView
        assertEquals("Long-press to add apps", shortcuts.hint.text.toString())
        press(shortcuts, 650)
        assertTrue(edit.editing)
        assertEquals("the hint makes way for Edit apps", View.GONE, shortcuts.hint.visibility)
        edit.exit()
        assertEquals(View.VISIBLE, shortcuts.hint.visibility)
        press(dock, 650)
        assertTrue(edit.editing)
    }

    @Test fun contentNotClickableInEditMode() {
        for (p in listOf("app.a", "app.b", "app.c")) TestSupport.installApp(app, p, label = p)
        val apps = listOf("app.a/app.a.Main", "app.b/app.b.Main", "app.c/app.c.Main")
        seed(seeded.copy(cards = seeded.cards.map { if (it.type == CardType.SHORTCUTS) it.copy(apps = apps) else it }))
        start()
        val shortcuts = grid.viewFor("shortcuts") as app.songhome.launcher.ui.cards.ShortcutsCardView
        // The first (left-most) tile: clear of the card's edit-mode buttons.
        val tile = (0 until shortcuts.childCount).map { shortcuts.getChildAt(it) }.filterIsInstance<AppTileView>().first()
        assertEquals("app.a", tile.entry?.label)
        press(tile, 50)
        assertEquals("normal mode launches", "app.a/app.a.Main", shadowOf(app).nextStartedActivity?.component?.flattenToString())
        enterEdit()
        press(tile, 50)
        assertNull(shadowOf(app).nextStartedActivity)
        // The long-press that entered edit mode did not launch anything either.
        assertTrue(edit.editing)
    }

    @Test fun longPressOnTileDoesNotLaunch() {
        TestSupport.installApp(app, "app.a", label = "A")
        seed(seeded.copy(cards = seeded.cards.map { if (it.type == CardType.SHORTCUTS) it.copy(apps = listOf("app.a/app.a.Main")) else it }))
        start()
        val shortcuts = grid.viewFor("shortcuts") as app.songhome.launcher.ui.cards.ShortcutsCardView
        press(shortcuts.getChildAt(shortcuts.childCount - 1), 700)
        assertTrue(edit.editing)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun pendingLongPressIsCancelledByStop() {
        start()
        val root = home.window.decorView
        val (x, y) = centreInWindow(grid.viewFor("clock")!!)
        send(root, MotionEvent.ACTION_DOWN, x, y)
        idleFor(300)
        ctl.pause().stop()
        idleFor(700)
        assertFalse(edit.editing)
        assertEquals(View.GONE, overlay.visibility)
    }

    @Test fun pendingLongPressIsCancelledByHome() {
        start()
        val root = home.window.decorView
        val (x, y) = centreInWindow(grid.viewFor("clock")!!)
        send(root, MotionEvent.ACTION_DOWN, x, y)
        idleFor(300)
        ctl.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        idleFor(700)
        assertFalse(edit.editing)
    }

    private fun multi(target: View, action: Int, pts: List<Pair<Float, Float>>, ids: List<Int> = pts.indices.toList()) {
        val props = Array(pts.size) { i -> MotionEvent.PointerProperties().apply { id = ids[i]; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(pts.size) { i -> MotionEvent.PointerCoords().apply { x = pts[i].first; y = pts[i].second; pressure = 1f; size = 1f } }
        val e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, pts.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        target.dispatchTouchEvent(e)
        e.recycle()
    }

    @Test fun secondFingerIsIgnoredAndLiftingTheFirstCancelsTheDrag() {
        seed(seeded)
        start()
        enterEdit()
        val from = rectOf(card("clock"))
        val to = rectOf(card("clock").copy(col = 4, row = 2))
        val x = from.exactCenterX()
        val y = from.exactCenterY()
        val dx = (to.left - from.left).toFloat()
        val dy = (to.top - from.top).toFloat()
        val free = rectOf(Card("f", CardType.CLOCK, 2, 0, 1, 1)) // an empty cell: no button under the second finger
        val p1 = free.exactCenterX() to free.exactCenterY()
        send(overlay, MotionEvent.ACTION_DOWN, x, y)
        send(overlay, MotionEvent.ACTION_MOVE, x + dx, y + dy)
        multi(overlay, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(x + dx to y + dy, p1))
        multi(overlay, MotionEvent.ACTION_MOVE, listOf(x + dx to y + dy, p1.first + 300f to p1.second + 300f))
        val v = grid.viewFor("clock")!!
        assertEquals("only the first finger moves the card", dx, v.translationX, 0.5f)
        multi(overlay, MotionEvent.ACTION_POINTER_UP or (0 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(x + dx to y + dy, p1))
        multi(overlay, MotionEvent.ACTION_UP, listOf(p1), ids = listOf(1))
        idleFor(200)
        assertEquals(seeded, edit.layout)
        assertEquals(seeded, stored())
        assertEquals(0f, v.translationX)
        assertEquals(0f, v.translationY)
    }

    @Test fun cancelMidDragSettlesWithoutCommit() {
        seed(seeded)
        start()
        enterEdit()
        val from = rectOf(card("clock"))
        val to = rectOf(card("clock").copy(col = 4, row = 2))
        send(overlay, MotionEvent.ACTION_DOWN, from.exactCenterX(), from.exactCenterY())
        send(overlay, MotionEvent.ACTION_MOVE, from.exactCenterX() + (to.left - from.left), from.exactCenterY() + (to.top - from.top))
        send(overlay, MotionEvent.ACTION_CANCEL, 0f, 0f)
        idleFor(200)
        assertEquals(seeded, edit.layout)
        assertEquals(seeded, stored())
        assertEquals(0f, grid.viewFor("clock")!!.translationX)
        assertEquals(0f, grid.viewFor("clock")!!.translationY)
    }

    @Test fun cancelMidResizeSettlesWithoutCommit() {
        seed(seeded)
        start()
        enterEdit()
        val handle = overlay.decorFor("clock")!!.handle
        val x = handle.left + handle.width / 2f
        val y = handle.top + handle.height / 2f
        val w = (rectOf(card("clock").copy(w = 4)).right - rectOf(card("clock")).right).toFloat()
        send(overlay, MotionEvent.ACTION_DOWN, x, y)
        send(overlay, MotionEvent.ACTION_MOVE, x + w, y)
        assertTrue(handle.translationX > 0f)
        send(overlay, MotionEvent.ACTION_CANCEL, x + w, y)
        idleFor(200)
        assertEquals(seeded, edit.layout)
        assertEquals(seeded, stored())
        assertEquals(0f, handle.translationX)
    }

    @Test fun stopMidDragSettlesWithoutCommit() {
        seed(seeded)
        start()
        enterEdit()
        val from = rectOf(card("clock"))
        val to = rectOf(card("clock").copy(col = 4, row = 2))
        send(overlay, MotionEvent.ACTION_DOWN, from.exactCenterX(), from.exactCenterY())
        send(overlay, MotionEvent.ACTION_MOVE, from.exactCenterX() + (to.left - from.left), from.exactCenterY() + (to.top - from.top))
        ctl.pause().stop()
        idleFor(200)
        assertFalse(edit.editing)
        assertEquals(seeded, edit.layout)
        assertEquals(seeded, stored())
        assertEquals(0f, grid.viewFor("clock")!!.translationX)
    }

    @Test fun dragMovesCardAndPersists() {
        seed(seeded)
        start()
        enterEdit()
        drag("clock", card("clock").copy(col = 4, row = 2))
        assertEquals(Card("clock", CardType.CLOCK, 4, 2, 2, 2), card("clock"))
        assertEquals(edit.layout, stored())
        idleFor(200)
        val v = grid.viewFor("clock")!!
        assertEquals(0f, v.translationX)
        assertEquals(0f, v.translationY)
        assertEquals(rectOf(card("clock")), Rect(v.left, v.top, v.right, v.bottom))
    }

    @Test fun dragOntoOtherCardSnapsBack() {
        seed(seeded)
        start()
        enterEdit()
        drag("clock", card("clock").copy(col = 4, row = 0))
        assertEquals(seeded, edit.layout)
        assertEquals(seeded, stored())
        idleFor(200)
        assertEquals(0f, grid.viewFor("clock")!!.translationX)
        assertEquals(0f, grid.viewFor("clock")!!.translationY)
    }

    @Test fun resizePersists() {
        seed(seeded)
        start()
        enterEdit()
        resize("clock", 4, 2)
        assertEquals(Card("clock", CardType.CLOCK, 0, 0, 4, 2), card("clock"))
        assertEquals(edit.layout, stored())
    }

    @Test fun resizeOverlapSnapsBack() {
        seed(seeded)
        start()
        enterEdit()
        resize("clock", 5, 2)
        assertEquals(seeded, edit.layout)
        assertEquals(seeded, stored())
        idleFor(200)
        assertEquals(0f, overlay.decorFor("clock")!!.handle.translationX)
    }

    @Test fun removeCardPersists() {
        seed(seeded)
        start()
        enterEdit()
        overlay.decorFor("music")!!.remove.performClick()
        idle()
        assertEquals(listOf("clock", "shortcuts"), edit.layout!!.cards.map { it.id })
        assertNull(grid.viewFor("music"))
        assertNull(overlay.decorFor("music"))
        assertEquals(edit.layout, stored())
    }

    @Test fun addCardPlacesInFreeSlot() {
        seed(seeded)
        start()
        enterEdit()
        overlay.addButton.performClick()
        val item = edit.addMenuItem(CardType.CLOCK)!!
        assertTrue(item.layoutParams.height >= 96)
        item.performClick()
        idle()
        assertNull(edit.addMenu)
        val added = edit.layout!!.cards.last()
        assertEquals(4, edit.layout!!.cards.size)
        assertEquals(CardType.CLOCK, added.type)
        assertEquals(2 to 0, added.col to added.row)
        assertTrue(java.util.UUID.fromString(added.id) != null)
        assertNotNull(grid.viewFor(added.id))
        assertNotNull(overlay.decorFor(added.id))
        assertEquals(edit.layout, stored())
    }

    @Test fun addCardWhenFullShowsToast() {
        start() // the default landscape layout fills the grid
        enterEdit()
        overlay.addButton.performClick()
        edit.addMenuItem(CardType.MUSIC)!!.performClick()
        idle()
        assertEquals("No free space — remove or shrink a card", ShadowToast.getTextOfLatestToast())
        assertEquals(DefaultLayouts.forOrientation(Orientation.LANDSCAPE), edit.layout)
        assertFalse(fileExists(Orientation.LANDSCAPE))
    }

    @Test fun editAppsPersistsSelectionOrder() {
        TestSupport.installApp(app, "app.a", label = "Alpha")
        TestSupport.installApp(app, "app.b", label = "Bravo")
        TestSupport.installApp(app, "app.c", label = "Charlie")
        seed(seeded.copy(cards = seeded.cards.map { if (it.type == CardType.SHORTCUTS) it.copy(apps = listOf("app.b/app.b.Main")) else it }))
        start()
        enterEdit()
        val button = overlay.decorFor("shortcuts")!!.editApps!!
        assertTrue(button.height >= 96)
        assertNull("only shortcuts cards have Edit apps", overlay.decorFor("clock")!!.editApps)
        button.performClick()
        val request = shadowOf(home).nextStartedActivityForResult
        assertEquals(AppPickerActivity::class.java.name, request.intent.component?.className)

        val picker = TestSupport.track(Robolectric.buildActivity(AppPickerActivity::class.java, request.intent).setup()).get()
        idle()
        val labels = picker.adapter.apps.map { it.label }
        assertEquals(listOf("Alpha", "Bravo", "Charlie", "Song Home"), labels)
        assertEquals(listOf("app.b/app.b.Main"), picker.selected)
        picker.toggle(2) // Charlie appended
        picker.toggle(0) // Alpha appended
        picker.toggle(1) // Bravo removed
        assertEquals(listOf("app.c/app.c.Main", "app.a/app.a.Main"), picker.selected)
        picker.saveButton.performClick()
        assertTrue(picker.isFinishing)
        val result = shadowOf(picker)
        assertEquals(Activity.RESULT_OK, result.resultCode)

        shadowOf(home).receiveResult(request.intent, Activity.RESULT_OK, result.resultIntent)
        idle()
        assertEquals(listOf("app.c/app.c.Main", "app.a/app.a.Main"), card("shortcuts").apps)
        assertEquals(edit.layout, stored())
        assertTrue("still editing after the picker", edit.editing)
        val shortcuts = grid.viewFor("shortcuts") as app.songhome.launcher.ui.cards.ShortcutsCardView
        assertEquals(listOf("Charlie", "Alpha"), shortcuts.apps.map { it.label })
    }

    @Test fun cancelledPickerChangesNothing() {
        seed(seeded)
        start()
        enterEdit()
        overlay.decorFor("shortcuts")!!.editApps!!.performClick()
        val request = shadowOf(home).nextStartedActivityForResult
        val picker = TestSupport.track(Robolectric.buildActivity(AppPickerActivity::class.java, request.intent).setup()).get()
        idle()
        picker.toggle(0)
        picker.cancelButton.performClick()
        assertEquals(Activity.RESULT_CANCELED, shadowOf(picker).resultCode)
        shadowOf(home).receiveResult(request.intent, Activity.RESULT_CANCELED, null)
        idle()
        assertEquals(seeded, edit.layout)
        assertEquals(seeded, stored())
    }

    @Test fun dockRemoveAndAddPersist() {
        TestSupport.installApp(app, "app.a", label = "Alpha")
        TestSupport.installApp(app, "app.b", label = "Bravo")
        seed(seeded.copy(dock = listOf("com.not.installed", "app.a", "app.b")))
        start()
        assertEquals(listOf("Alpha", "Bravo"), dock.apps.map { it.label })
        assertTrue("no edit decorations in normal mode", dock.removeBadges.isEmpty() && dock.addSlots.isEmpty())
        enterEdit()
        assertEquals(2, dock.removeBadges.size)
        assertEquals(4, dock.addSlots.size) // up to 6 apps
        assertTrue(dock.removeBadges.all { it.width >= 96 && it.height >= 96 })

        dock.removeBadges[0].performClick() // Alpha
        idle()
        assertEquals("the missing app's entry is pruned", listOf("app.b"), edit.layout!!.dock)
        assertEquals(edit.layout, stored())
        assertEquals(listOf("Bravo"), dock.apps.map { it.label })
        assertEquals(5, dock.addSlots.size)

        dock.addSlots[0].performClick()
        val request = shadowOf(home).nextStartedActivityForResult
        assertFalse(request.intent.getBooleanExtra(AppPickerActivity.EXTRA_MULTI, true))
        val picker = TestSupport.track(Robolectric.buildActivity(AppPickerActivity::class.java, request.intent).setup()).get()
        idle()
        picker.toggle(0) // Alpha: single select returns at once
        assertTrue(picker.isFinishing)
        shadowOf(home).receiveResult(request.intent, Activity.RESULT_OK, shadowOf(picker).resultIntent)
        idle()
        assertEquals(listOf("app.b", "app.a/app.a.Main"), edit.layout!!.dock)
        assertEquals(edit.layout, stored())
        assertEquals(listOf("Bravo", "Alpha"), dock.apps.map { it.label })
        assertTrue(edit.editing)
    }

    @Test fun unresolvedDockEntriesDoNotTakeSlots() {
        val pkgs = (1..5).map { "app.n$it" }
        pkgs.forEach { TestSupport.installApp(app, it, label = it) }
        TestSupport.installApp(app, "app.x", label = "X")
        seed(seeded.copy(dock = listOf("gone.one", "gone.two") + pkgs))
        start()
        enterEdit()
        assertEquals(5, dock.removeBadges.size)
        assertEquals(1, dock.addSlots.size)
        dock.addSlots[0].performClick()
        val request = shadowOf(home).nextStartedActivityForResult
        val data = Intent(request.intent).putStringArrayListExtra(AppPickerActivity.EXTRA_SELECTED, arrayListOf("app.x/app.x.Main"))
        shadowOf(home).receiveResult(request.intent, Activity.RESULT_OK, data)
        idle()
        assertEquals(pkgs + "app.x/app.x.Main", edit.layout!!.dock)
        assertEquals(edit.layout, stored())
        assertEquals(6, dock.apps.size)
        assertEquals("X", dock.apps.last().label)
        assertTrue(dock.addSlots.isEmpty())
    }

    @Test fun dockAddOfAppAlreadyThereIsIgnored() {
        TestSupport.installApp(app, "app.a", label = "Alpha")
        seed(seeded.copy(dock = listOf("app.a")))
        start()
        enterEdit()
        dock.addSlots[0].performClick()
        val request = shadowOf(home).nextStartedActivityForResult
        val data = Intent(request.intent).putStringArrayListExtra(AppPickerActivity.EXTRA_SELECTED, arrayListOf("app.a/app.a.Main"))
        shadowOf(home).receiveResult(request.intent, Activity.RESULT_OK, data)
        idle()
        assertEquals(listOf("app.a"), edit.layout!!.dock)
        assertEquals("Already in the dock", ShadowToast.getTextOfLatestToast())
    }

    @Test fun dockIconsAndAllAppsDoNothingInEditMode() {
        TestSupport.installApp(app, "app.a", label = "Alpha")
        seed(seeded.copy(dock = listOf("app.a")))
        start()
        enterEdit()
        shadowOf(app).clearNextStartedActivities()
        dock.getChildAt(0).performClick()
        dock.allApps.performClick()
        assertNull(shadowOf(app).nextStartedActivity)
        assertNull(shadowOf(home).nextStartedActivity)
    }

    @Suppress("DEPRECATION")
    @Test fun backExitsEditModeOnly() {
        start()
        enterEdit()
        home.onBackPressed()
        assertFalse(edit.editing)
        assertFalse(home.isFinishing)
        home.onBackPressed()
        assertFalse(home.isFinishing)
    }

    @Test fun homeAndStopExitEditMode() {
        start()
        enterEdit()
        ctl.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        assertFalse(edit.editing)
        enterEdit()
        ctl.pause().stop()
        assertFalse(edit.editing)
    }

    @Test fun openingThePickerKeepsEditMode() {
        start()
        enterEdit()
        overlay.decorFor("shortcuts")!!.editApps!!.performClick()
        ctl.pause().stop()
        assertTrue(edit.editing)
        ctl.restart().start().resume()
        shadowOf(home).receiveResult(shadowOf(home).nextStartedActivityForResult.intent, Activity.RESULT_CANCELED, null)
        idle()
        assertTrue(edit.editing)
    }

    @Test fun pickerCanReopenAfterReturningWithoutAResult() {
        start()
        enterEdit()
        val button = overlay.decorFor("shortcuts")!!.editApps!!
        button.performClick()
        button.performClick() // double tap: one picker
        assertNotNull(shadowOf(home).nextStartedActivityForResult)
        assertNull(shadowOf(home).nextStartedActivityForResult)
        ctl.pause().stop().restart().start().resume() // came back, no result delivered
        button.performClick()
        assertNotNull(shadowOf(home).nextStartedActivityForResult)
    }

    @Test fun rotationDuringEditKeepsOtherOrientationUntouched() {
        seed(seeded)
        start()
        enterEdit()
        drag("clock", card("clock").copy(col = 4, row = 2))
        val moved = edit.layout
        RuntimeEnvironment.setQualifiers("w720dp-h1280dp-port-hdpi")
        ctl.recreate()
        idle()
        assertEquals(Orientation.PORTRAIT, home.orientation)
        assertFalse("recreated activity starts in normal mode", edit.editing)
        assertEquals(View.GONE, overlay.visibility)
        assertEquals(DefaultLayouts.forOrientation(Orientation.PORTRAIT), edit.layout)
        assertFalse(fileExists(Orientation.PORTRAIT))
        assertEquals(moved, stored(Orientation.LANDSCAPE))
    }

    @Test fun pickerResultAfterRotationIsDropped() {
        TestSupport.installApp(app, "app.a", label = "Alpha")
        seed(seeded)
        start()
        enterEdit()
        overlay.decorFor("shortcuts")!!.editApps!!.performClick()
        val request = shadowOf(home).nextStartedActivityForResult
        RuntimeEnvironment.setQualifiers("w720dp-h1280dp-port-hdpi")
        ctl.recreate()
        idle()
        val data = Intent(request.intent).putStringArrayListExtra(AppPickerActivity.EXTRA_SELECTED, arrayListOf("app.a/app.a.Main"))
        shadowOf(home).receiveResult(request.intent, Activity.RESULT_OK, data)
        idle()
        assertEquals("Screen rotated — please choose again", ShadowToast.getTextOfLatestToast())
        assertEquals(DefaultLayouts.forOrientation(Orientation.PORTRAIT), edit.layout)
        assertFalse(fileExists(Orientation.PORTRAIT))
        assertEquals(seeded, stored(Orientation.LANDSCAPE))
    }

    @Test fun resultArrivingBeforeTheLayoutLoadsIsAppliedOnBind() {
        TestSupport.installApp(app, "app.a", label = "Alpha")
        seed(seeded)
        val queue = ArrayDeque<Runnable>()
        Background.executor = Executor { queue.addLast(it) }
        ctl = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).setup())
        assertNull("layout not loaded yet", edit.layout)
        val data = Intent()
            .putStringArrayListExtra(AppPickerActivity.EXTRA_SELECTED, arrayListOf("app.a/app.a.Main"))
            .putExtra(AppPickerActivity.EXTRA_CARD_ID, "shortcuts")
            .putExtra(AppPickerActivity.EXTRA_ORIENTATION, Orientation.LANDSCAPE.name)
        assertTrue(edit.onActivityResult(EditController.REQ_SHORTCUTS, Activity.RESULT_OK, data))
        while (queue.isNotEmpty()) {
            val r = queue.removeFirst()
            Thread(r).apply { start(); join() }
            idle()
        }
        assertEquals(listOf("app.a/app.a.Main"), card("shortcuts").apps)
        assertEquals(edit.layout, stored())
    }

    @Test fun recreateShowsUnsavedLatestLayout() {
        seed(seeded)
        val gate = CountDownLatch(1)
        LayoutSaves.executor = Executors.newSingleThreadExecutor()
        LayoutSaves.writer = { ctx, o, l -> gate.await(5, TimeUnit.SECONDS); defaultWriter(ctx, o, l) }
        start()
        enterEdit()
        overlay.decorFor("music")!!.remove.performClick()
        idle()
        ctl.recreate() // the write is still blocked
        idle()
        assertNull(home.findViewById<CardGridView>(R.id.card_area).viewFor("music"))
        gate.countDown()
    }

    @Test fun savesAreSerialized() {
        seed(seeded)
        val writes = CopyOnWriteArrayList<List<String>>()
        val first = CountDownLatch(1)
        LayoutSaves.executor = Executors.newSingleThreadExecutor()
        LayoutSaves.writer = { ctx, o, l ->
            if (writes.isEmpty()) Thread.sleep(300) // the first write is slow; the second must still land last
            defaultWriter(ctx, o, l)
            writes.add(l.cards.map { it.id })
            first.countDown()
        }
        start()
        enterEdit()
        overlay.decorFor("music")!!.remove.performClick()
        idle()
        overlay.decorFor("shortcuts")!!.remove.performClick()
        idle()
        val done = CountDownLatch(1)
        LayoutSaves.executor.execute { done.countDown() }
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(listOf(listOf("clock", "shortcuts"), listOf("clock")), writes)
        assertEquals(listOf("clock"), stored().cards.map { it.id })
    }

    @Test fun failedSaveKeepsEditingAndLayout() {
        seed(seeded)
        LayoutSaves.writer = { _, _, _ -> throw java.io.IOException("disk full") }
        start()
        enterEdit()
        overlay.decorFor("music")!!.remove.performClick()
        idle()
        assertTrue(edit.editing)
        assertEquals(listOf("clock", "shortcuts"), edit.layout!!.cards.map { it.id })
    }

    @Test fun noDiskIoOnMainDuringEdit() {
        val main = Looper.getMainLooper()
        val onMain = CopyOnWriteArrayList<String>()
        HomeActivity.layoutLoader = { c, o -> if (Looper.myLooper() == main) onMain.add("load"); defaultLoader(c, o) }
        LayoutSaves.writer = { c, o, l -> if (Looper.myLooper() == main) onMain.add("save"); defaultWriter(c, o, l) }
        AppCatalog.onBlockingCall = { if (Looper.myLooper() == main) onMain.add("packageManager") }
        TestSupport.installApp(app, "app.a", label = "Alpha")
        seed(seeded.copy(dock = listOf("app.a")))
        val violations = CopyOnWriteArrayList<android.os.strictmode.Violation>()
        val old = StrictMode.getThreadPolicy()
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites()
                .penaltyListener({ it.run() }) { violations.add(it) }.build()
        )
        try {
            start()
            enterEdit()
            drag("clock", card("clock").copy(col = 4, row = 2))
            resize("shortcuts", 2, 2)
            overlay.addButton.performClick()
            edit.addMenuItem(CardType.CLOCK)!!.performClick()
            idle()
            overlay.decorFor("music")!!.remove.performClick()
            idle()
            dock.removeBadges[0].performClick()
            idle()
            overlay.decorFor("shortcuts")!!.editApps!!.performClick()
            val request = shadowOf(home).nextStartedActivityForResult
            val picker = TestSupport.track(Robolectric.buildActivity(AppPickerActivity::class.java, request.intent).setup()).get()
            idle()
            picker.toggle(0)
            picker.saveButton.performClick()
            shadowOf(home).receiveResult(request.intent, Activity.RESULT_OK, shadowOf(picker).resultIntent)
            idle()
            overlay.doneButton.performClick()
            assertEquals(listOf(CardType.CLOCK, CardType.SHORTCUTS, CardType.CLOCK), stored().cards.map { it.type })
        } finally {
            StrictMode.setThreadPolicy(old)
        }
        assertEquals(emptyList<String>(), onMain)
        assertEquals(emptyList<Any>(), violations)
    }

    // ---- layouts menu -------------------------------------------------------------------------------

    private fun openFrameConfirm(): android.app.AlertDialog {
        enterEdit()
        overlay.layoutsButton.performClick()
        edit.layoutsMenuItem(LayoutPreset.FRAME)!!.performClick()
        idle()
        return edit.confirmDialogOrNull()!!
    }

    @Test fun layoutsMenuOffersClassicAndFrame() {
        start()
        enterEdit()
        idle()
        assertTrue(overlay.layoutsButton.height >= home.dpi(64))
        assertTrue(overlay.layoutsButton.width > 0 && overlay.addButton.width > 0)
        assertTrue(overlay.layoutsButton.right <= overlay.addButton.left)
        overlay.layoutsButton.performClick()
        val classic = edit.layoutsMenuItem(LayoutPreset.CLASSIC)!!
        val frame = edit.layoutsMenuItem(LayoutPreset.FRAME)!!
        assertEquals("Classic", (classic as android.widget.TextView).text.toString())
        assertEquals("Frame", (frame as android.widget.TextView).text.toString())
        assertTrue(classic.layoutParams.height >= home.dpi(64) && frame.layoutParams.height >= home.dpi(64))
    }

    @Test fun choosingFrameAsksToConfirm() {
        seed(seeded)
        start()
        val d = openFrameConfirm()
        assertTrue(d.isShowing)
        assertEquals(seeded, edit.layout) // nothing changes until Replace
        assertNull(edit.layoutsMenu)
        val shadow = shadowOf(d)
        assertEquals("Replace this screen's layout?", shadow.title.toString())
        assertEquals("Replace", d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).text.toString())
        assertEquals("Cancel", d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).text.toString())
    }

    @Test fun confirmReplacesCurrentOrientationOnlyAndKeepsDock() {
        val mine = seeded.copy(dock = listOf("app.a", "app.b"))
        seed(mine)
        seed(DefaultLayouts.forOrientation(Orientation.PORTRAIT), Orientation.PORTRAIT)
        start()
        val d = openFrameConfirm()
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        val l = edit.layout!!
        assertEquals(listOf("app.a", "app.b"), l.dock)
        assertEquals(
            DefaultLayouts.preset(LayoutPreset.FRAME, Orientation.LANDSCAPE).cards.map { it.copy(id = "") },
            l.cards.map { it.copy(id = "") },
        )
        l.cards.forEach { java.util.UUID.fromString(it.id); assertNotNull(grid.viewFor(it.id)); assertNotNull(overlay.decorFor(it.id)) }
        assertEquals(l, stored())
        assertEquals(DefaultLayouts.forOrientation(Orientation.PORTRAIT), stored(Orientation.PORTRAIT))
    }

    @Test fun cancelLeavesLayoutUnchanged() {
        seed(seeded)
        start()
        val d = openFrameConfirm()
        d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertEquals(seeded, edit.layout)
        assertEquals(seeded, stored())
        assertNull(edit.confirmDialogOrNull())
    }

    @Test fun layoutsAndAddMenusDismissEachOther() {
        start()
        enterEdit()
        overlay.addButton.performClick()
        assertNotNull(edit.addMenu)
        overlay.layoutsButton.performClick()
        assertNull(edit.addMenu)
        assertNotNull(edit.layoutsMenu)
        overlay.addButton.performClick()
        assertNull(edit.layoutsMenu)
        assertNotNull(edit.addMenu)
    }

    // ---- Destinations -----------------------------------------------------------------------------

    private val placesSeed = seeded.copy(cards = seeded.cards.filter { it.id != "shortcuts" } +
        Card("places", CardType.PLACES, 0, 2, 2, 1, places = listOf(Place("Home", "🏠", "Abdali"))))

    @Test fun addMenuHasDestinations() {
        seed(seeded)
        start()
        enterEdit()
        overlay.addButton.performClick()
        edit.addMenuItem(CardType.PLACES)!!.let {
            assertEquals("Destinations", (it as android.widget.TextView).text.toString())
            it.performClick()
        }
        idle()
        val added = edit.layout!!.cards.last()
        assertEquals(CardType.PLACES, added.type)
        assertEquals(2 to 1, added.w to added.h)
        assertEquals(edit.layout, stored())
    }

    @Test fun addMenuHasPrayerTimes() {
        seed(seeded)
        start()
        enterEdit()
        overlay.addButton.performClick()
        edit.addMenuItem(CardType.PRAYER)!!.let {
            assertEquals("Prayer times", (it as android.widget.TextView).text.toString())
            it.performClick()
        }
        idle()
        val added = edit.layout!!.cards.last()
        assertEquals(CardType.PRAYER, added.type)
        assertEquals(2 to 2, added.w to added.h)
        assertEquals(edit.layout, stored())
    }

    @Test fun editPlacesOpensEditor() {
        seed(placesSeed)
        start()
        enterEdit()
        val pill = overlay.decorFor("places")!!.editApps!!
        assertEquals("Edit places", (pill as android.widget.TextView).text.toString())
        pill.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        assertEquals(PlacesEditActivity::class.java.name, req.intent.component?.className)
        assertEquals("places", req.intent.getStringExtra(PlacesEditActivity.EXTRA_CARD_ID))
        assertEquals(EditController.REQ_PLACES, req.requestCode)
    }

    private fun placesResult(req: org.robolectric.shadows.ShadowActivity.IntentForResult, json: String, orientation: String = "LANDSCAPE") =
        Intent(req.intent)
            .putExtra(PlacesEditActivity.EXTRA_PLACES, json)
            .putExtra(PlacesEditActivity.EXTRA_ORIENTATION, orientation)

    @Test fun placesResultUpdatesCard() {
        seed(placesSeed)
        start()
        enterEdit()
        overlay.decorFor("places")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        val json = """[{"label":"Work","icon":"🏢","query":"31.9,35.9","app":"WAZE"},{"label":"A","query":"a"},{"label":"B","query":"b"},{"label":"C","query":"c"},{"label":"D","query":"d"}]"""
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, placesResult(req, json))
        idle()
        val places = card("places").places
        assertEquals(4, places.size)
        assertEquals("Work", places[0].label)
        assertEquals(NavApp.WAZE, places[0].app)
        assertEquals(edit.layout, stored())
        assertTrue(edit.editing)
    }

    @Test fun badPlacesJsonIsIgnored() {
        seed(placesSeed)
        start()
        enterEdit()
        overlay.decorFor("places")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, placesResult(req, "{nope"))
        idle()
        assertEquals(placesSeed, edit.layout)
    }

    @Test fun placesResultAfterRotationIsIgnoredWithToast() {
        seed(placesSeed)
        start()
        enterEdit()
        overlay.decorFor("places")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        RuntimeEnvironment.setQualifiers("w720dp-h1280dp-port-hdpi")
        ctl.recreate()
        idle()
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, placesResult(req, """[{"label":"X","query":"x"}]"""))
        idle()
        assertEquals("Screen rotated — please choose again", ShadowToast.getTextOfLatestToast())
        assertEquals(DefaultLayouts.forOrientation(Orientation.PORTRAIT), edit.layout)
        assertEquals(placesSeed, stored(Orientation.LANDSCAPE))
    }

}

/** Portrait: the same gestures map onto the 4 x 8 grid. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w720dp-h1280dp-port-hdpi")
class EditControllerPortraitTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        NowPlaying.factory = { FakeMediaSource() }
        HomeActivity.resetForTest()
        HomeActivity.verdictProvider = { Verdict.NORMAL }
        HomeActivity.background = { Thread(it).apply { start(); join() } }
        RescueScanner.factory = { RescueScanner(File(app.cacheDir, "no-storage")) }
        LayoutSaves.resetForTest()
        LayoutSaves.executor = Executor { r -> Thread(r).apply { start(); join() } }
        Thread {
            File(app.filesDir, "layouts").deleteRecursively()
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            Prefs.load(app).firstRunDone = true // no first-run Settings
        }.apply { start(); join() }
    }

    @After fun tearDown() {
        TestSupport.reset()
        NowPlaying.factory = { NowPlaying(it) }
        HomeActivity.resetForTest()
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        RescueScanner.factory = { RescueScanner() }
        LayoutSaves.resetForTest()
        Thread { File(app.filesDir, "layouts").deleteRecursively() }.apply { start(); join() }
    }

    @Test fun shrinkThenMoveInPortraitPersistsPortraitOnly() {
        val c = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).setup())
        TestSupport.idleMain()
        val home = c.get()
        val edit = home.editController!!
        edit.enter()
        TestSupport.idleMain()
        val overlay = home.findViewById<EditOverlay>(R.id.edit_overlay)
        overlay.decorFor("shortcuts")!!.remove.performClick()
        TestSupport.idleMain()
        assertEquals(listOf("clock", "music"), edit.layout!!.cards.map { it.id })
        var saved: HomeLayout? = null
        var landscapeExists = true
        Thread {
            saved = LayoutStore(File(app.filesDir, "layouts")).load(Orientation.PORTRAIT)
            landscapeExists = File(app.filesDir, "layouts/layout-landscape.json").exists()
        }.apply { start(); join() }
        assertEquals(edit.layout, saved)
        assertFalse(landscapeExists)
    }
}
