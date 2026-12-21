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
import app.songhome.launcher.util.Lang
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
import app.songhome.launcher.layout.PageStore
import app.songhome.launcher.note.NoteEditActivity
import app.songhome.launcher.photos.PhotoFrameEditActivity
import app.songhome.launcher.layout.CallApp
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.people.ContactsEditActivity
import app.songhome.launcher.ui.cards.ContactsCardView
import app.songhome.launcher.ui.cards.SourcesCardView
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import app.songhome.launcher.places.PlacesEditActivity
import app.songhome.launcher.ui.cards.GreetingCardView
import app.songhome.launcher.ui.cards.NoteCardView
import app.songhome.launcher.ui.cards.QuoteCardView
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.UsbRescue
import app.songhome.launcher.safety.Verdict
import app.songhome.launcher.widgets.FakeWidgetBackend
import app.songhome.launcher.widgets.WidgetAdds
import app.songhome.launcher.widgets.WidgetPickerActivity
import app.songhome.launcher.widgets.Widgets
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
    private val widgetFake = FakeWidgetBackend()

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
        Widgets.backend = widgetFake
        io { File(app.filesDir, "layouts").deleteRecursively() }
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit(); Prefs.load(app).firstRunDone = true } // no first-run Settings
    }

    @After fun tearDown() {
        assertEquals(emptyList<String>(), widgetFake.wrongThread)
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

    @Test fun addSlotsFillToMaxApps() {
        for (c in 'a'..'e') TestSupport.installApp(app, "app.$c", label = "App $c")
        seed(seeded.copy(dock = listOf("app.a", "app.b", "app.c", "app.d", "app.e")))
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().clear().putBoolean("firstRunDone", true).commit() }
        Prefs.resetForTest()
        io { Prefs.load(app).dockSlots = 8 }
        Prefs.resetForTest()
        start()
        idle()
        enterEdit()
        assertEquals(8, dock.maxApps)
        assertEquals(5, dock.apps.size)
        assertEquals(3, dock.addSlots.size)
    }

    @Test fun removeKeepsHiddenEntries() {
        for (i in 1..6) TestSupport.installApp(app, "app.n$i", label = "N$i")
        val six = (1..6).map { "app.n$it" }
        seed(seeded.copy(dock = six))
        start()
        dock.maxApps = 4
        idle()
        assertEquals(4, dock.apps.size)
        enterEdit()
        dock.removeBadges[1].performClick()
        idle()
        assertEquals(listOf("app.n1", "app.n3", "app.n4", "app.n5", "app.n6").map { "$it/$it.Main" }, edit.layout!!.dock.map { if ('/' in it) it else "$it/$it.Main" })
        assertTrue("entries 5 and 6 kept", edit.layout!!.dock.takeLast(2).all { "n5" in it || "n6" in it })
        assertEquals(4, dock.apps.size) // n5 slides in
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


    // ---- Pages ------------------------------------------------------------------------------------

    private val p2 = "pagetwo1"
    private val p3 = "pagethr1"
    private val pager get() = home.findViewById<HomePager>(R.id.home_pager)
    private fun pages() = PageStore(File(app.filesDir, "layouts"))
    private fun seedPages(vararg pages: Pair<String, HomeLayout>) = io {
        pages().let { ps ->
            pages.forEach { (id, l) -> ps.savePage(Orientation.LANDSCAPE, id, l) }
            ps.saveManifest(Orientation.LANDSCAPE, pages.map { it.first })
        }
    }

    private val events = CopyOnWriteArrayList<String>()
    private fun recordSaves() {
        LayoutSaves.writer = { _, _, _ -> events.add("page1") }
        LayoutSaves.pageWriter = { _, _, id, _ -> events.add("page:$id") }
        LayoutSaves.manifestWriter = { _, _, ids -> events.add("manifest:$ids") }
        LayoutSaves.pageDeleter = { _, _, id -> events.add("delete:$id") }
        LayoutSaves.idDeleter = { _, ids -> events.add("ids:$ids") }
    }

    private val secondPage = HomeLayout(listOf(Card("c2", CardType.CLOCK, 0, 0, 2, 2)), emptyList())

    private fun openPagesMenu() {
        overlay.pagesButton.performClick()
        assertNotNull(edit.pagesMenu)
    }

    @Test fun pagePopupInArabic() {
        io { File(app.filesDir, "language.json").writeText("{\"lang\":\"ar\",\"digits\":\"latn\"}") }
        Lang.resetForTest()
        try {
            seed(seeded)
            seedPages(p2 to secondPage)
            start()
            enterEdit()
            openPagesMenu()
            assertEquals(listOf("الصفحة 1 ✓", "الصفحة 2", "إضافة صفحة"), texts(edit.pagesMenu!!.contentView))
            edit.pagesMenuItem("الصفحة 2")!!.performClick()
            openPagesMenu()
            assertEquals(listOf("الصفحة 1", "الصفحة 2 ✓", "إضافة صفحة", "إزالة هذه الصفحة"), texts(edit.pagesMenu!!.contentView))
        } finally {
            io { File(app.filesDir, "language.json").delete() }
            Lang.resetForTest()
        }
    }

    @Test fun pagesMenuListsPagesAndActions() {
        seed(seeded)
        seedPages(p2 to secondPage)
        start()
        enterEdit()
        openPagesMenu()
        assertEquals(listOf("Page 1 ✓", "Page 2", "Add page"), texts(edit.pagesMenu!!.contentView))
        edit.pagesMenuItem("Page 2")!!.performClick()
        assertEquals(1, edit.currentPage)
        openPagesMenu()
        assertEquals(listOf("Page 1", "Page 2 ✓", "Add page", "Remove this page"), texts(edit.pagesMenu!!.contentView))
        assertNotNull(edit.pagesMenuItem("Page 1"))
        edit.pagesMenuItem("Page 1")!!.performClick()
        assertEquals(0, edit.currentPage)
        assertEquals(0, pager.currentPage)
    }

    @Test fun addPageAppendsEmptyAndShowsIt() {
        seed(seeded)
        start()
        recordSaves()
        enterEdit()
        assertTrue(edit.addPage())
        assertEquals(1, edit.pageIds.size)
        val id = edit.pageIds[0]
        assertEquals(1, edit.currentPage)
        assertEquals(2, pager.grids.size)
        assertEquals(listOf("page:$id", "manifest:[$id]"), events.toList())
        assertTrue(edit.layout!!.cards.isEmpty())
        assertEquals(View.VISIBLE, home.findViewById<PageDots>(R.id.page_dots).visibility)
    }

    @Test fun addPageDisabledAtFive() {
        seed(seeded)
        seedPages(*(1..4).map { "page000$it" to secondPage }.toTypedArray())
        start()
        enterEdit()
        assertEquals(5, pager.grids.size)
        assertFalse(edit.addPage())
        openPagesMenu()
        assertFalse(edit.pagesMenuItem("Add page")!!.isEnabled)
    }

    @Test fun removePageConfirmsThenDeletesWidgets() {
        seed(seeded)
        val withWidget = HomeLayout(listOf(Card("w7", CardType.WIDGET, 0, 0, 2, 2, widgetId = 7, provider = "a/a.B")), emptyList())
        seedPages(p2 to withWidget)
        start()
        recordSaves()
        enterEdit()
        edit.goToPage(1)
        openPagesMenu()
        edit.pagesMenuItem("Remove this page")!!.performClick()
        val dialog = edit.confirmDialogOrNull()!!
        assertEquals("Remove this page and its 1 cards?", shadowOf(dialog).title.toString())
        // Cancel: nothing happens.
        dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertEquals(emptyList<String>(), events.toList())
        assertEquals(1, edit.pageIds.size)
        // Remove: manifest first, then the file, then the widget ids.
        openPagesMenu()
        edit.pagesMenuItem("Remove this page")!!.performClick()
        edit.confirmDialogOrNull()!!.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertEquals(listOf("manifest:[]", "delete:$p2", "ids:[7]"), events.toList())
        assertEquals(0, edit.pageIds.size)
        assertEquals(0, edit.currentPage)
        assertEquals(1, pager.grids.size)
    }

    @Test fun removeOnPageOneIsNotOffered() {
        seed(seeded)
        seedPages(p2 to secondPage)
        start()
        enterEdit()
        openPagesMenu()
        assertNull(edit.pagesMenuItem("Remove this page"))
    }

    @Test fun swipeOffInEditMode() {
        seed(seeded)
        start()
        assertTrue(pager.swipeEnabled)
        enterEdit()
        assertFalse(pager.swipeEnabled)
        edit.exit()
        assertTrue(pager.swipeEnabled)
    }

    @Test fun addCardGoesToCurrentPage() {
        seed(seeded)
        seedPages(p2 to HomeLayout(emptyList(), emptyList()))
        start()
        recordSaves()
        enterEdit()
        edit.goToPage(1)
        overlay.addButton.performClick()
        edit.addMenuItem(CardType.CLOCK)!!.performClick()
        idle()
        assertEquals(listOf("page:$p2"), events.toList())
        assertEquals(1, LayoutSaves.latest(Orientation.LANDSCAPE, p2)!!.cards.size)
        assertEquals(1, pager.grids[1].childCount)
        assertEquals(3, pager.grids[0].childCount)
    }

    @Test fun presetOnPage2KeepsEmptyDock() {
        seed(seeded.copy(dock = listOf("com.x/com.x.Main")))
        seedPages(p2 to secondPage)
        start()
        recordSaves()
        enterEdit()
        edit.goToPage(1)
        edit.applyPreset(LayoutPreset.CLASSIC)
        assertEquals(listOf("page:$p2"), events.toList())
        assertTrue(LayoutSaves.latest(Orientation.LANDSCAPE, p2)!!.dock.isEmpty())
    }

    @Test fun widgetLimitCountsAllPages() {
        seed(HomeLayout((0 until 3).map { Card("w$it", CardType.WIDGET, it * 2, 0, 2, 2, widgetId = 10 + it, provider = "a/a.B") }, emptyList()))
        seedPages(p2 to HomeLayout(listOf(Card("w9", CardType.WIDGET, 0, 0, 2, 2, widgetId = 19, provider = "a/a.B")), emptyList()))
        start()
        press(grid.viewFor("w0")!!, 700)
        assertTrue(edit.editing)
        edit.goToPage(1)
        overlay.addButton.performClick()
        edit.addMenuItem(CardType.WIDGET)!!.performClick()
        idle()
        assertEquals(app.getString(Widgets.MAX_WIDGETS_MSG), ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(home).nextStartedActivityForResult)
        assertTrue(widgetFake.allocated.isEmpty())
    }

    @Test fun goToPageCancelsDrag() {
        seed(seeded)
        seedPages(p2 to secondPage)
        start()
        recordSaves()
        enterEdit()
        val from = rectOf(card("clock"))
        send(overlay, MotionEvent.ACTION_DOWN, from.exactCenterX(), from.exactCenterY())
        send(overlay, MotionEvent.ACTION_MOVE, from.exactCenterX() + 300f, from.exactCenterY() + 100f)
        edit.goToPage(1)
        assertNull(overlay.preview)
        send(overlay, MotionEvent.ACTION_UP, from.exactCenterX() + 300f, from.exactCenterY() + 100f)
        idle()
        assertEquals(emptyList<String>(), events.toList())
        assertEquals(1, edit.currentPage)
    }

    @Test fun editingPageTwoRepointsOverlayToItsGrid() {
        seed(seeded)
        seedPages(p2 to secondPage)
        start()
        enterEdit()
        edit.goToPage(1)
        assertNotNull(overlay.decorFor("c2"))
        assertNull(overlay.decorFor("clock"))
    }

    // ---- Widgets ----------------------------------------------------------------------------------

    private val clockWidget = android.content.ComponentName("com.example.clock", "com.example.clock.Widget")
    private val widgetSeed = seeded.copy(cards = seeded.cards +
        Card("widget", CardType.WIDGET, 2, 0, 2, 2, widgetId = 42, provider = clockWidget.flattenToString()))

    private fun assertNoWidgetCard() = assertTrue(edit.layout!!.cards.none { it.type == CardType.WIDGET })

    private fun texts(v: View): List<String> =
        if (v is android.widget.TextView) listOf(v.text.toString())
        else if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    private fun clip(): CharSequence? =
        app.getSystemService(android.content.ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text

    /** Edit mode, "+ Add card" -> "Widget", then the picker returns [clockWidget]. */
    private fun pickWidget(configure: Boolean = false) {
        enterEdit()
        overlay.addButton.performClick()
        edit.addMenuItem(CardType.WIDGET)!!.performClick()
        idle()
        val req = shadowOf(home).nextStartedActivityForResult
        assertEquals(WidgetPickerActivity::class.java.name, req.intent.component?.className)
        assertEquals(EditController.REQ_WIDGET_PICK, req.requestCode)
        assertEquals("LANDSCAPE", req.intent.getStringExtra(WidgetPickerActivity.EXTRA_ORIENTATION))
        val data = Intent()
            .putExtra(WidgetPickerActivity.EXTRA_PROVIDER, clockWidget.flattenToString())
            .putExtra(WidgetPickerActivity.EXTRA_HAS_CONFIGURE, configure)
            .putExtra(WidgetPickerActivity.EXTRA_ORIENTATION, "LANDSCAPE")
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, data)
        idle()
    }

    private fun assertWidgetAdded(id: Int) {
        val added = edit.layout!!.cards.last()
        assertEquals(CardType.WIDGET, added.type)
        assertEquals(2 to 2, added.w to added.h)
        assertEquals(2 to 0, added.col to added.row)
        assertEquals(id, added.widgetId)
        assertEquals(clockWidget.flattenToString(), added.provider)
        assertEquals(edit.layout, LayoutSaves.latest(Orientation.LANDSCAPE))
        assertEquals(edit.layout, stored())
        assertTrue(grid.viewFor(added.id) is app.songhome.launcher.ui.cards.WidgetCardView)
        assertNull(WidgetAdds.pending)
        assertTrue(widgetFake.deleted.isEmpty())
    }

    @Test fun addMenuHasWidget() {
        seed(seeded)
        start()
        enterEdit()
        overlay.addButton.performClick()
        val content = (edit.addMenu!!.contentView as android.widget.ScrollView).getChildAt(0)
        assertEquals(listOf("Home", "Clock", "Music", "Shortcuts", "Widget", "Destinations", "Prayer times"), texts(content).take(7))
        assertEquals("Widget", (edit.addMenuItem(CardType.WIDGET) as android.widget.TextView).text.toString())
    }

    @Test fun noWidgetAddsInSafeMode() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        seed(seeded)
        start()
        assertTrue(home.safeMode)
        enterEdit()
        overlay.addButton.performClick()
        edit.addMenuItem(CardType.WIDGET)!!.performClick()
        idle()
        assertEquals(app.getString(Widgets.WIDGETS_PAUSED), ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(home).nextStartedActivityForResult)
        assertTrue(widgetFake.allocated.isEmpty())
    }

    @Test fun widgetAddChecksSpaceBeforeAllocating() {
        start() // the default landscape layout fills the grid
        enterEdit()
        overlay.addButton.performClick()
        edit.addMenuItem(CardType.WIDGET)!!.performClick()
        idle()
        assertEquals(app.getString(EditController.NO_SPACE), ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(home).nextStartedActivityForResult)
        assertTrue(widgetFake.allocated.isEmpty())
    }

    @Test fun maxFourWidgets() {
        seed(HomeLayout((0 until 4).map { Card("w$it", CardType.WIDGET, it * 2, 0, 2, 2, widgetId = 10 + it, provider = "a/a.B") }, emptyList()))
        start()
        press(grid.viewFor("w0")!!, 700)
        assertTrue(edit.editing)
        overlay.addButton.performClick()
        edit.addMenuItem(CardType.WIDGET)!!.performClick()
        idle()
        assertEquals(app.getString(Widgets.MAX_WIDGETS_MSG), ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(home).nextStartedActivityForResult)
        assertTrue(widgetFake.allocated.isEmpty())
    }

    @Test fun allowedBindAddsCard() {
        seed(seeded)
        start()
        pickWidget()
        assertEquals(listOf(100), widgetFake.allocated)
        assertEquals(listOf(100 to clockWidget), widgetFake.bound)
        assertWidgetAdded(100)
        assertTrue(edit.editing)
    }

    @Test fun notAllowedShowsBindDialogWithCommand() {
        widgetFake.allowBind = false
        seed(seeded)
        start()
        pickWidget()
        val d = edit.bindDialogOrNull()!!
        assertTrue(d.isShowing)
        assertEquals("Allow Song Home to show widgets", shadowOf(d).title.toString())
        val shown = texts(d.window!!.decorView)
        assertTrue(shown.contains(app.getString(Widgets.BIND_HINT)))
        assertTrue(shown.contains(Widgets.ADB_GRANT_BIND))
        assertEquals("Ask Android", d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).text.toString())
        assertEquals("Copy", d.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).text.toString())
        assertEquals("Cancel", d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).text.toString())
        d.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick()
        idle()
        assertEquals(Widgets.ADB_GRANT_BIND, clip().toString())
        assertTrue("Copy keeps the dialog open", d.isShowing)
        assertTrue(widgetFake.deleted.isEmpty())
        assertNoWidgetCard()
    }

    @Test fun cancelledBindDeletesId() {
        widgetFake.allowBind = false
        seed(seeded)
        start()
        pickWidget()
        edit.bindDialogOrNull()!!.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertEquals(listOf(100), widgetFake.deleted)
        assertNull(edit.bindDialogOrNull())
        assertNull(WidgetAdds.pending)
        assertNoWidgetCard()
    }

    @Test fun askAndroidStartsBindIntent() {
        widgetFake.allowBind = false
        seed(seeded)
        start()
        pickWidget()
        edit.bindDialogOrNull()!!.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        val req = shadowOf(home).nextStartedActivityForResult
        assertEquals(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_BIND, req.intent.action)
        assertEquals(EditController.REQ_WIDGET_BIND, req.requestCode)
        assertEquals(100, req.intent.getIntExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, 0))
        assertEquals(clockWidget, req.intent.getParcelableExtra<android.content.ComponentName>(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_PROVIDER))
        assertNull("the dialog closes while Android asks", edit.bindDialogOrNull())
        assertTrue(widgetFake.deleted.isEmpty())
        ctl.pause().stop() // Android's screen covers Home: the add stays pending
        assertTrue(widgetFake.deleted.isEmpty())
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, null)
        ctl.start().resume()
        idle()
        assertWidgetAdded(100)
    }

    @Test fun askAndroidCancelledDeletesId() {
        widgetFake.allowBind = false
        seed(seeded)
        start()
        pickWidget()
        edit.bindDialogOrNull()!!.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        val req = shadowOf(home).nextStartedActivityForResult
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_CANCELED, null)
        idle()
        assertEquals(listOf(100), widgetFake.deleted)
        assertNoWidgetCard()
    }

    @Test fun configureOkAddsCard() {
        seed(seeded)
        start()
        pickWidget(configure = true)
        assertEquals(listOf(100), widgetFake.configured)
        assertNoWidgetCard()
        assertTrue(edit.onActivityResult(EditController.REQ_WIDGET_CONFIGURE, Activity.RESULT_OK, null))
        idle()
        assertWidgetAdded(100)
    }

    @Test fun configureCanceledDeletesId() {
        seed(seeded)
        start()
        pickWidget(configure = true)
        edit.onActivityResult(EditController.REQ_WIDGET_CONFIGURE, Activity.RESULT_CANCELED, null)
        idle()
        assertEquals(listOf(100), widgetFake.deleted)
        assertEquals(app.getString(Widgets.WIDGET_FAILED), ShadowToast.getTextOfLatestToast())
        assertNoWidgetCard()
    }

    @Test fun configureStartFailureDeletesIdWithToast() {
        widgetFake.configureResult = false
        seed(seeded)
        start()
        pickWidget(configure = true)
        assertEquals(listOf(100), widgetFake.deleted)
        assertEquals(app.getString(Widgets.WIDGET_FAILED), ShadowToast.getTextOfLatestToast())
        assertNoWidgetCard()
    }

    @Test fun rotatedResultDeletesIdWithToast() {
        seed(seeded)
        start()
        pickWidget(configure = true)
        RuntimeEnvironment.setQualifiers("w720dp-h1280dp-port-hdpi")
        ctl.recreate()
        idle()
        assertTrue("configure screen open: rotation alone keeps the id", widgetFake.deleted.isEmpty())
        edit.onActivityResult(EditController.REQ_WIDGET_CONFIGURE, Activity.RESULT_OK, null)
        idle()
        assertEquals(app.getString(EditController.ROTATED), ShadowToast.getTextOfLatestToast())
        assertEquals(listOf(100), widgetFake.deleted)
        assertEquals(DefaultLayouts.forOrientation(Orientation.PORTRAIT), edit.layout)
        assertEquals(seeded, stored(Orientation.LANDSCAPE))
    }

    @Test fun editExitDuringBindDialogDeletesId() {
        widgetFake.allowBind = false
        seed(seeded)
        start()
        pickWidget()
        assertNotNull(edit.bindDialogOrNull())
        edit.exit()
        idle()
        assertNull(edit.bindDialogOrNull())
        assertEquals(listOf(100), widgetFake.deleted)
        assertNull(WidgetAdds.pending)
    }

    @Test fun stopDuringBindDialogDeletesId() {
        widgetFake.allowBind = false
        seed(seeded)
        start()
        pickWidget()
        ctl.pause().stop()
        idle()
        assertNull(edit.bindDialogOrNull())
        assertEquals(listOf(100), widgetFake.deleted)
    }

    @Test fun removingWidgetCardDeletesItsId() {
        widgetFake.infos[42] = FakeWidgetBackend.info(clockWidget)
        seed(widgetSeed)
        start()
        enterEdit()
        overlay.decorFor("widget")!!.remove.performClick()
        idle()
        assertEquals(listOf(42), widgetFake.deleted)
        assertNull(grid.viewFor("widget"))
    }

    @Test fun presetRemovingWidgetDeletesItsId() {
        seed(widgetSeed)
        start()
        enterEdit()
        edit.applyPreset(LayoutPreset.FRAME)
        idle()
        assertEquals(listOf(42), widgetFake.deleted)
    }

    @Test fun movingWidgetKeepsIdAndView() {
        widgetFake.infos[42] = FakeWidgetBackend.info(clockWidget)
        seed(widgetSeed.copy(cards = widgetSeed.cards.filter { it.id != "shortcuts" }))
        start()
        val view = grid.viewFor("widget") as app.songhome.launcher.ui.cards.WidgetCardView
        val host = view.hostView!!
        enterEdit()
        drag("widget", card("widget").copy(col = 4, row = 2))
        assertEquals(4 to 2, card("widget").col to card("widget").row)
        resize("widget", 3, 2)
        assertEquals(3 to 2, card("widget").w to card("widget").h)
        assertTrue(widgetFake.deleted.isEmpty())
        assertSame(view, grid.viewFor("widget"))
        assertSame(host, view.hostView)
        assertEquals(42, card("widget").widgetId)
    }


    // ---- per-card style ---------------------------------------------------------------------------

    private fun styleResult(c: Card, orientation: Orientation = Orientation.LANDSCAPE, id: String = c.id) = Intent()
        .putExtra(CardStyleActivity.EXTRA_CARD, kotlinx.serialization.json.Json.encodeToString(Card.serializer(), c))
        .putExtra(CardStyleActivity.EXTRA_CARD_ID, id)
        .putExtra(CardStyleActivity.EXTRA_ORIENTATION, orientation.name)

    @Test fun stylePillOpensCardStyle() {
        seed(seeded)
        start()
        enterEdit()
        overlay.decorFor("music")!!.style.performClick()
        val request = shadowOf(home).nextStartedActivityForResult
        assertEquals(CardStyleActivity::class.java.name, request.intent.component?.className)
        assertEquals(EditController.REQ_CARD_STYLE, request.requestCode)
        assertEquals("music", request.intent.getStringExtra(CardStyleActivity.EXTRA_CARD_ID))
    }

    @Test fun styleResultUpdatesOnlyStyleFields() {
        seed(seeded)
        start()
        enterEdit()
        val m = card("music")
        val r = m.copy(color = "wine", transparency = 0, face = "flip", zone2 = "Asia/Tokyo", col = 6, apps = listOf("x/y"))
        assertTrue(edit.onActivityResult(EditController.REQ_CARD_STYLE, Activity.RESULT_OK, styleResult(r)))
        idle()
        assertEquals(m.copy(color = "wine", transparency = 0, face = "flip", zone2 = "Asia/Tokyo"), card("music"))
        assertEquals(edit.layout, stored())
        assertTrue(edit.editing)
    }

    @Test fun styleResultForMissingCardIgnored() {
        seed(seeded)
        start()
        enterEdit()
        edit.onActivityResult(EditController.REQ_CARD_STYLE, Activity.RESULT_OK, styleResult(Card("nope", CardType.MUSIC, 0, 0, 1, 1, color = "wine")))
        idle()
        assertEquals(seeded, edit.layout)
    }

    @Test fun styleResultTypeMismatchIgnored() {
        seed(seeded)
        start()
        enterEdit()
        edit.onActivityResult(EditController.REQ_CARD_STYLE, Activity.RESULT_OK, styleResult(card("music").copy(type = CardType.CLOCK, color = "wine")))
        idle()
        assertEquals(seeded, edit.layout)
    }

    @Test fun styleResultBadJsonIgnoredAndTransparencyClamped() {
        seed(seeded)
        start()
        enterEdit()
        edit.onActivityResult(EditController.REQ_CARD_STYLE, Activity.RESULT_OK, Intent().putExtra(CardStyleActivity.EXTRA_CARD, "{nope")
            .putExtra(CardStyleActivity.EXTRA_ORIENTATION, Orientation.LANDSCAPE.name))
        assertEquals(seeded, edit.layout)
        edit.onActivityResult(EditController.REQ_CARD_STYLE, Activity.RESULT_OK, styleResult(card("music").copy(transparency = 500)))
        idle()
        assertEquals(90, card("music").transparency)
    }

    @Test fun styleResultAfterRotationIsIgnoredWithToast() {
        seed(seeded)
        start()
        enterEdit()
        val before = edit.layout
        edit.onActivityResult(EditController.REQ_CARD_STYLE, Activity.RESULT_OK,
            styleResult(card("music").copy(color = "wine"), orientation = Orientation.PORTRAIT))
        idle()
        assertEquals(app.getString(EditController.ROTATED), ShadowToast.getTextOfLatestToast())
        assertEquals(before, edit.layout)
    }

    @Test fun styleChangeRebuildsThatCardOnly() {
        seed(seeded)
        start()
        enterEdit()
        val clockView = grid.viewFor("clock")
        val musicView = grid.viewFor("music")
        val shortcutsView = grid.viewFor("shortcuts")
        edit.onActivityResult(EditController.REQ_CARD_STYLE, Activity.RESULT_OK, styleResult(card("music").copy(color = "teal")))
        idle()
        assertSame(clockView, grid.viewFor("clock"))
        assertSame(shortcutsView, grid.viewFor("shortcuts"))
        assertFalse(musicView === grid.viewFor("music"))
    }
    // ---- quick options (long-press a card, no edit mode) -------------------------------------------

    private fun quickOn() { Prefs.get(app)!!.cardQuickOptions = true }

    private fun quickItems(): List<String> = texts(edit.quickMenu!!.contentView)

    private fun quickClick(label: String) {
        fun find(v: View): android.widget.TextView? =
            if (v is android.widget.TextView && v.text.toString() == label) v
            else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) } else null
        find(edit.quickMenu!!.contentView)!!.performClick()
        idle()
    }

    @Test fun longPressEntersEditWhenQuickOptionsOff() {
        start()
        press(grid.viewFor("music")!!, 700)
        assertTrue(edit.editing)
        assertNull(edit.quickMenu)
    }

    @Test fun longPressCardShowsQuickOptions() {
        seed(seeded.copy(cards = seeded.cards + Card("places", CardType.PLACES, 4, 2, 4, 2)))
        start()
        quickOn()
        press(grid.viewFor("shortcuts")!!, 700)
        assertFalse(edit.editing)
        assertEquals(listOf("Edit home screen", "Style", "Edit apps", "Remove card"), quickItems())
        edit.quickMenu!!.dismiss()
        press(grid.viewFor("clock")!!, 700)
        assertEquals(listOf("Edit home screen", "Style", "Remove card"), quickItems())
        edit.quickMenu!!.dismiss()
        press(grid.viewFor("places")!!, 700)
        assertEquals(listOf("Edit home screen", "Style", "Edit places", "Remove card"), quickItems())
        assertFalse(edit.editing)
    }

    @Test fun longPressEmptySpaceStillEntersEdit() {
        seed(seeded)
        start()
        quickOn()
        val root = home.window.decorView
        val r = rectOf(Card("", CardType.CLOCK, 2, 0, 1, 1))
        val loc = IntArray(2)
        grid.getLocationInWindow(loc)
        val x = loc[0] + r.exactCenterX()
        val y = loc[1] + r.exactCenterY()
        send(root, MotionEvent.ACTION_DOWN, x, y)
        idleFor(700)
        send(root, MotionEvent.ACTION_UP, x, y)
        idle()
        assertTrue(edit.editing)
        assertNull(edit.quickMenu)
    }

    // ---- layout lock ----------------------------------------------------------------------------------

    private fun lockOn() { Prefs.get(app)!!.layoutLocked = true }

    @Test fun lockedBlocksEditModeAndQuickOptions() {
        start()
        quickOn()
        lockOn()
        press(grid.viewFor("music")!!, 700)
        assertFalse(edit.editing)
        assertNull(edit.quickMenu)
        assertEquals(app.getString(EditController.LOCKED), ShadowToast.getTextOfLatestToast())
        assertEquals(1, ShadowToast.shownToastCount())
        press(dock, 700)
        assertFalse(edit.editing)
        assertEquals(1, ShadowToast.shownToastCount()) // once within 10 s
        idleFor(10_500)
        press(dock, 700)
        assertFalse(edit.editing)
        assertEquals(2, ShadowToast.shownToastCount())
        edit.enter()
        assertFalse(edit.editing)
    }

    @Test fun lockTurnedOnLeavesEditOnResume() {
        start()
        enterEdit()
        lockOn()
        edit.onResume()
        assertFalse(edit.editing)
    }

    @Test fun lockedStillSwipesPages() {
        seedPages("p2aaaaaa" to seeded)
        start()
        lockOn()
        edit.goToPage(1)
        idleFor(400)
        assertEquals(1, edit.currentPage)
    }

    @Test fun longPressDockStillEntersEditWithQuickOptions() {
        start()
        quickOn()
        press(dock, 700)
        assertTrue(edit.editing)
    }

    @Test fun quickRemoveConfirmsAndDeletesWidgetId() {
        seed(seeded.copy(cards = seeded.cards + Card("w5", CardType.WIDGET, 2, 0, 2, 2, widgetId = 5, provider = clockWidget.flattenToString())))
        start()
        quickOn()
        press(grid.viewFor("w5")!!, 700)
        assertFalse(edit.editing)
        quickClick("Remove card")
        val dialog = edit.confirmDialogOrNull()!!
        assertEquals("Remove this card?", shadowOf(dialog).title.toString())
        dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertNotNull(edit.layout!!.cards.firstOrNull { it.id == "w5" })
        press(grid.viewFor("w5")!!, 700)
        quickClick("Remove card")
        edit.confirmDialogOrNull()!!.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertNull(edit.layout!!.cards.firstOrNull { it.id == "w5" })
        assertEquals(edit.layout, stored())
        assertEquals(listOf(5), widgetFake.deleted.toList())
        assertFalse(edit.editing)
    }

    @Test fun quickStyleOpensCardStyleOutsideEditMode() {
        start()
        quickOn()
        press(grid.viewFor("music")!!, 700)
        quickClick("Style")
        val request = shadowOf(home).nextStartedActivityForResult
        assertEquals(CardStyleActivity::class.java.name, request.intent.component?.className)
        assertEquals("music", request.intent.getStringExtra(CardStyleActivity.EXTRA_CARD_ID))
        assertEquals(EditController.REQ_CARD_STYLE, request.requestCode)
        assertFalse(edit.editing)
        assertTrue(edit.onActivityResult(EditController.REQ_CARD_STYLE, Activity.RESULT_OK, styleResult(card("music").copy(color = "wine"))))
        idle()
        assertEquals("wine", card("music").color)
        assertEquals(edit.layout, stored())
        assertFalse(edit.editing)
    }

    @Test fun quickEditAppsOpensPickerOutsideEditMode() {
        start()
        quickOn()
        press(grid.viewFor("shortcuts")!!, 700)
        quickClick("Edit apps")
        val request = shadowOf(home).nextStartedActivityForResult
        assertEquals(AppPickerActivity::class.java.name, request.intent.component?.className)
        assertEquals("shortcuts", request.intent.getStringExtra(AppPickerActivity.EXTRA_CARD_ID))
        assertFalse(edit.editing)
    }

    @Test fun quickEditHomeEntersEditMode() {
        start()
        quickOn()
        press(grid.viewFor("music")!!, 700)
        quickClick("Edit home screen")
        assertTrue(edit.editing)
        assertNull(edit.quickMenu)
    }

    @Test fun quickMenuClosedByStop() {
        start()
        quickOn()
        press(grid.viewFor("music")!!, 700)
        assertNotNull(edit.quickMenu)
        ctl.pause().stop()
        assertNull(edit.quickMenu)
    }


    // ---- v0.7 personal cards: add menu, sticky note ------------------------------------------------------

    private val noteSeed = seeded.copy(cards = seeded.cards.filter { it.id != "shortcuts" } +
        Card("note", CardType.NOTE, 2, 0, 2, 1, text = "Buy bread"))

    @Test fun addMenuHasHomeAndPersonalGroups() {
        seed(seeded)
        start()
        enterEdit()
        overlay.addButton.performClick()
        assertEquals(
            listOf(
                "Home", "Clock", "Music", "Shortcuts", "Widget", "Destinations", "Prayer times",
                "Personal", "Favourite people", "Sticky note", "Timer", "Photo frame", "Greeting", "Quote of the day", "Music apps",
            ),
            edit.addMenuRowsForTest(),
        )
    }

    @Test fun addMenuScrolls() {
        seed(seeded)
        start()
        enterEdit()
        overlay.addButton.performClick()
        assertTrue(edit.addMenu!!.contentView is android.widget.ScrollView)
        assertNotNull(edit.addMenuItem(CardType.QUOTE))
        assertNotNull(edit.addMenuItem(CardType.CLOCK))
    }

    private fun addAndCheck(type: CardType, w: Int, h: Int, label: String) {
        seed(seeded)
        start()
        enterEdit()
        overlay.addButton.performClick()
        edit.addMenuItem(type)!!.let {
            assertEquals(label, (it as android.widget.TextView).text.toString())
            it.performClick()
        }
        idle()
        val added = edit.layout!!.cards.last()
        assertEquals(type, added.type)
        assertEquals(w to h, added.w to added.h)
        assertEquals(edit.layout, stored())
        assertNotNull(grid.viewFor(added.id))
    }

    @Test fun addNoteIs2x1() = addAndCheck(CardType.NOTE, 2, 1, "Sticky note")
    @Test fun addGreetingIs4x1() = addAndCheck(CardType.GREETING, 4, 1, "Greeting")
    @Test fun addQuoteIs4x1() = addAndCheck(CardType.QUOTE, 4, 1, "Quote of the day")
    @Test fun addTimerIs2x2() = addAndCheck(CardType.TIMER, 2, 2, "Timer")
    @Test fun addPhotosIs2x2() = addAndCheck(CardType.PHOTOS, 2, 2, "Photo frame")
    @Test fun addContactsIs3x1() = addAndCheck(CardType.CONTACTS, 3, 1, "Favourite people")
    @Test fun addSourcesIs3x1() = addAndCheck(CardType.SOURCES, 3, 1, "Music apps")

    @Test fun noteGreetingAndQuoteRenderOnHome() {
        Prefs.get(app)!!.greetingName = "Sami"
        seed(HomeLayout(listOf(
            Card("note", CardType.NOTE, 0, 0, 2, 1, text = "Buy bread"),
            Card("greet", CardType.GREETING, 0, 1, 4, 1),
            Card("quote", CardType.QUOTE, 0, 2, 4, 1),
        ), emptyList()))
        start()
        val note = grid.viewFor("note") as NoteCardView
        assertEquals("Buy bread", note.textView.text.toString())
        val greet = grid.viewFor("greet") as GreetingCardView
        assertTrue(greet.lines().first().endsWith(", Sami"))
        assertTrue(grid.viewFor("quote") is QuoteCardView)
    }

    @Test fun editNotePillOpensEditor() {
        seed(noteSeed)
        start()
        enterEdit()
        val pill = overlay.decorFor("note")!!.editApps!!
        assertEquals("Edit note", (pill as android.widget.TextView).text.toString())
        pill.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        assertEquals(NoteEditActivity::class.java.name, req.intent.component?.className)
        assertEquals("note", req.intent.getStringExtra(NoteEditActivity.EXTRA_CARD_ID))
        assertEquals("Buy bread", req.intent.getStringExtra(NoteEditActivity.EXTRA_TEXT))
        assertEquals("LANDSCAPE", req.intent.getStringExtra(NoteEditActivity.EXTRA_ORIENTATION))
        assertEquals(EditController.REQ_NOTE, req.requestCode)
        assertEquals(0x5409, EditController.REQ_NOTE)
    }

    private fun noteResult(req: org.robolectric.shadows.ShadowActivity.IntentForResult, text: String, orientation: String = "LANDSCAPE") =
        Intent(req.intent)
            .putExtra(NoteEditActivity.EXTRA_TEXT, text)
            .putExtra(NoteEditActivity.EXTRA_ORIENTATION, orientation)

    @Test fun noteResultUpdatesCard() {
        seed(noteSeed)
        start()
        enterEdit()
        overlay.decorFor("note")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, noteResult(req, "Pick up Sami"))
        idle()
        assertEquals("Pick up Sami", card("note").text)
        assertEquals(edit.layout, stored())
        assertTrue(edit.editing)
        assertEquals("Pick up Sami", (grid.viewFor("note") as NoteCardView).textView.text.toString())
    }

    @Test fun noteResultIsClampedTo280() {
        seed(noteSeed)
        start()
        enterEdit()
        overlay.decorFor("note")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, noteResult(req, "x".repeat(500)))
        idle()
        assertEquals(280, card("note").text.length)
    }

    @Test fun noteResultAfterRotationIgnoredWithToast() {
        seed(noteSeed)
        start()
        enterEdit()
        overlay.decorFor("note")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        RuntimeEnvironment.setQualifiers("w720dp-h1280dp-port-hdpi")
        ctl.recreate()
        idle()
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, noteResult(req, "late"))
        idle()
        assertEquals("Screen rotated — please choose again", ShadowToast.getTextOfLatestToast())
        assertEquals(DefaultLayouts.forOrientation(Orientation.PORTRAIT), edit.layout)
    }

    @Test fun cancelledNoteResultChangesNothing() {
        seed(noteSeed)
        start()
        enterEdit()
        overlay.decorFor("note")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_CANCELED, null)
        idle()
        assertEquals(noteSeed, edit.layout)
    }

    // ---- v0.7 task 3: favourite people and music apps ----

    private val people = listOf(
        Contact("Mum", "+962791234567"),
        Contact("Ali", "0791234567", app = CallApp.WHATSAPP),
    )
    private val peopleSeed = seeded.copy(cards = seeded.cards.filter { it.id != "shortcuts" } +
        Card("people", CardType.CONTACTS, 0, 2, 3, 1, contacts = people))

    @Test fun editPeopleOpensEditor() {
        seed(peopleSeed)
        start()
        enterEdit()
        val pill = overlay.decorFor("people")!!.editApps!!
        assertEquals("Edit people", (pill as android.widget.TextView).text.toString())
        pill.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        assertEquals(ContactsEditActivity::class.java.name, req.intent.component?.className)
        assertEquals("people", req.intent.getStringExtra(ContactsEditActivity.EXTRA_CARD_ID))
        assertEquals("LANDSCAPE", req.intent.getStringExtra(ContactsEditActivity.EXTRA_ORIENTATION))
        assertEquals(people, Json.decodeFromString(
            ListSerializer(Contact.serializer()),
            req.intent.getStringExtra(ContactsEditActivity.EXTRA_CONTACTS)!!))
        assertEquals(EditController.REQ_CONTACTS, req.requestCode)
        assertEquals(0x5408, EditController.REQ_CONTACTS)
        assertEquals(0x540B, EditController.REQ_CONTACT_PHOTO)
    }

    private fun contactsResult(req: org.robolectric.shadows.ShadowActivity.IntentForResult, list: List<Contact>, orientation: String = "LANDSCAPE") =
        Intent(req.intent)
            .putExtra(ContactsEditActivity.EXTRA_CONTACTS, Json.encodeToString(
                ListSerializer(Contact.serializer()), list))
            .putExtra(ContactsEditActivity.EXTRA_ORIENTATION, orientation)

    @Test fun contactsResultUpdatesCard() {
        seed(peopleSeed)
        start()
        enterEdit()
        overlay.decorFor("people")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        val one = listOf(Contact("Dad", "+962791111111", photo = "abcd1234.jpg"))
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, contactsResult(req, one))
        idle()
        assertEquals(one, card("people").contacts)
        assertEquals(edit.layout, stored())
        assertTrue(edit.editing)
        assertEquals(1, (grid.viewFor("people") as ContactsCardView).facesForTest().size)
    }

    @Test fun contactsResultIsSanitised() {
        seed(peopleSeed)
        start()
        enterEdit()
        overlay.decorFor("people")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        val many = (1..9).map { Contact("N$it".padEnd(40, 'x'), "+96279123456$it".padEnd(40, '0'), photo = if (it == 1) "../evil.jpg" else "") }
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, contactsResult(req, many))
        idle()
        val got = card("people").contacts
        assertEquals(6, got.size)
        assertTrue(got.all { it.name.length <= 24 && it.number.length <= 24 })
        assertEquals("", got[0].photo)
    }

    @Test fun contactsResultAfterRotationIgnored() {
        seed(peopleSeed)
        start()
        enterEdit()
        overlay.decorFor("people")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        RuntimeEnvironment.setQualifiers("w720dp-h1280dp-port-hdpi")
        ctl.recreate()
        idle()
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, contactsResult(req, emptyList()))
        idle()
        assertEquals("Screen rotated — please choose again", ShadowToast.getTextOfLatestToast())
        assertEquals(DefaultLayouts.forOrientation(Orientation.PORTRAIT), edit.layout)
    }

    @Test fun cancelledContactsResultChangesNothing() {
        seed(peopleSeed)
        start()
        enterEdit()
        overlay.decorFor("people")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_CANCELED, null)
        idle()
        assertEquals(peopleSeed, edit.layout)
    }

    @Test fun quickOptionsForPeopleHaveEditPeople() {
        seed(peopleSeed)
        start()
        quickOn()
        press(grid.viewFor("people")!!, 700)
        assertEquals(listOf("Edit home screen", "Style", "Edit people", "Remove card"), quickItems())
        quickClick("Edit people")
        val req = shadowOf(home).nextStartedActivityForResult
        assertEquals(ContactsEditActivity::class.java.name, req.intent.component?.className)
        assertEquals(EditController.REQ_CONTACTS, req.requestCode)
    }

    private val sourcesSeed = seeded.copy(cards = seeded.cards.filter { it.id != "shortcuts" } +
        Card("music-apps", CardType.SOURCES, 0, 2, 3, 1, apps = listOf("app.a/app.a.Main")))

    @Test fun editAppsOnSourcesOpensPickerWithMusicGroup() {
        seed(sourcesSeed)
        start()
        enterEdit()
        val pill = overlay.decorFor("music-apps")!!.editApps!!
        assertEquals("Edit apps", (pill as android.widget.TextView).text.toString())
        pill.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        assertEquals(AppPickerActivity::class.java.name, req.intent.component?.className)
        assertTrue(req.intent.getBooleanExtra(AppPickerActivity.EXTRA_GROUP_MUSIC, false))
        assertEquals(6, req.intent.getIntExtra(AppPickerActivity.EXTRA_LIMIT, 0))
        assertTrue(req.intent.getBooleanExtra(AppPickerActivity.EXTRA_MULTI, false))
        assertEquals("music-apps", req.intent.getStringExtra(AppPickerActivity.EXTRA_CARD_ID))
        assertEquals(arrayListOf("app.a/app.a.Main"), req.intent.getStringArrayListExtra(AppPickerActivity.EXTRA_SELECTED))
    }

    @Test fun shortcutsPickerHasNoMusicGroupOrLimit() {
        seed(seeded)
        start()
        enterEdit()
        overlay.decorFor("shortcuts")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        assertFalse(req.intent.getBooleanExtra(AppPickerActivity.EXTRA_GROUP_MUSIC, false))
        assertEquals(0, req.intent.getIntExtra(AppPickerActivity.EXTRA_LIMIT, 0))
    }

    @Test fun sourcesResultUpdatesApps() {
        seed(sourcesSeed)
        start()
        enterEdit()
        overlay.decorFor("music-apps")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        val picked = (1..8).map { "app.m$it/app.m$it.Main" }
        val data = Intent(req.intent).putStringArrayListExtra(AppPickerActivity.EXTRA_SELECTED, ArrayList(picked))
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, data)
        idle()
        assertEquals(picked.take(6), card("music-apps").apps)
        assertEquals(edit.layout, stored())
    }

    @Test fun quickOptionsForSourcesHaveEditApps() {
        seed(sourcesSeed)
        start()
        quickOn()
        press(grid.viewFor("music-apps")!!, 700)
        assertEquals(listOf("Edit home screen", "Style", "Edit apps", "Remove card"), quickItems())
    }

    @Test fun peopleAndSourcesRenderOnHome() {
        seed(HomeLayout(listOf(
            Card("people", CardType.CONTACTS, 0, 0, 3, 1, contacts = people),
            Card("music-apps", CardType.SOURCES, 3, 0, 3, 1, apps = listOf("app.a/app.a.Main")),
        ), emptyList()))
        start()
        assertTrue(grid.viewFor("people") is ContactsCardView)
        assertTrue(grid.viewFor("music-apps") is SourcesCardView)
    }

    @Test fun quickOptionsForNoteHaveEditNote() {
        seed(noteSeed)
        start()
        quickOn()
        press(grid.viewFor("note")!!, 700)
        assertFalse(edit.editing)
        assertEquals(listOf("Edit home screen", "Style", "Edit note", "Remove card"), quickItems())
        quickClick("Edit note")
        val req = shadowOf(home).nextStartedActivityForResult
        assertEquals(NoteEditActivity::class.java.name, req.intent.component?.className)
        assertEquals(EditController.REQ_NOTE, req.requestCode)
    }

    @Test fun greetingAndQuoteHaveNoEditPill() {
        seed(HomeLayout(listOf(
            Card("clock", CardType.CLOCK, 0, 0, 2, 2),
            Card("greet", CardType.GREETING, 0, 2, 4, 1),
            Card("quote", CardType.QUOTE, 4, 2, 4, 1),
        ), emptyList()))
        start()
        enterEdit()
        assertNull(overlay.decorFor("greet")!!.editApps)
        assertNull(overlay.decorFor("quote")!!.editApps)
    }


    // ---- v0.7 task 4: photo frame ----

    private val frameSeed = seeded.copy(cards = seeded.cards.filter { it.id != "shortcuts" } +
        Card("frame", CardType.PHOTOS, 0, 2, 2, 2, frame = "abcd1234", seconds = 30))

    @Test fun editPhotosOpensEditor() {
        seed(frameSeed)
        start()
        enterEdit()
        val pill = overlay.decorFor("frame")!!.editApps!!
        assertEquals("Edit photos", (pill as android.widget.TextView).text.toString())
        pill.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        assertEquals(PhotoFrameEditActivity::class.java.name, req.intent.component?.className)
        assertEquals("frame", req.intent.getStringExtra(PhotoFrameEditActivity.EXTRA_CARD_ID))
        assertEquals("abcd1234", req.intent.getStringExtra(PhotoFrameEditActivity.EXTRA_FRAME))
        assertEquals(30, req.intent.getIntExtra(PhotoFrameEditActivity.EXTRA_SECONDS, 0))
        assertEquals("LANDSCAPE", req.intent.getStringExtra(PhotoFrameEditActivity.EXTRA_ORIENTATION))
        assertEquals(0x540A, EditController.REQ_PHOTOS)
        assertEquals(EditController.REQ_PHOTOS, req.requestCode)
    }

    @Test fun photosResultUpdatesCard() {
        seed(frameSeed)
        start()
        enterEdit()
        overlay.decorFor("frame")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        val result = Intent(req.intent)
            .putExtra(PhotoFrameEditActivity.EXTRA_FRAME, "zzzz9999")
            .putExtra(PhotoFrameEditActivity.EXTRA_SECONDS, 300)
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, result)
        idle()
        assertEquals("zzzz9999", card("frame").frame)
        assertEquals(300, card("frame").seconds)
        assertEquals(edit.layout, stored())
        assertTrue(edit.editing)
    }

    @Test fun photosResultRejectsBadFrameName() {
        seed(frameSeed)
        start()
        enterEdit()
        overlay.decorFor("frame")!!.editApps!!.performClick()
        val req = shadowOf(home).nextStartedActivityForResult
        val result = Intent(req.intent)
            .putExtra(PhotoFrameEditActivity.EXTRA_FRAME, "../evil")
            .putExtra(PhotoFrameEditActivity.EXTRA_SECONDS, 7)
        shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, result)
        idle()
        assertEquals("", card("frame").frame)
        assertEquals(60, card("frame").seconds)
    }

    @Test fun addPhotoFrameIs2x2() = addAndCheck(CardType.PHOTOS, 2, 2, "Photo frame")

    @Test fun thirdPhotoFrameRefused() {
        val two = seeded.copy(cards = seeded.cards.filter { it.id != "shortcuts" } +
            Card("f1", CardType.PHOTOS, 0, 2, 2, 2) + Card("f2", CardType.PHOTOS, 6, 2, 2, 2))
        seed(two)
        start()
        enterEdit()
        val before = edit.layout!!.cards.size
        overlay.addButton.performClick()
        edit.addMenuItem(CardType.PHOTOS)!!.performClick()
        idle()
        assertEquals("Up to 2 photo frames — remove one first", ShadowToast.getTextOfLatestToast())
        assertEquals(before, edit.layout!!.cards.size)
    }


    // ---- valet mode ----

    private fun valetOn() { Prefs.get(app)!!.valetOn = true }

    @Test fun valetBlocksEditAndSaves() {
        start()
        quickOn()
        valetOn()
        val saved = java.util.concurrent.atomic.AtomicInteger()
        LayoutSaves.writer = { _, _, _ -> saved.incrementAndGet() }
        press(grid.viewFor("music")!!, 700)
        assertFalse(edit.editing)
        assertNull(edit.quickMenu)
        assertEquals("Valet mode is on", ShadowToast.getTextOfLatestToast())
        press(dock, 700)
        assertFalse(edit.editing)
        edit.enter()
        assertFalse(edit.editing)
        press(grid, 700)
        assertFalse(edit.editing)
        assertEquals(0, saved.get())
    }

    @Test fun valetWhileEditingLeavesEditOnResume() {
        start()
        enterEdit()
        valetOn()
        edit.onResume()
        assertFalse(edit.editing)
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
