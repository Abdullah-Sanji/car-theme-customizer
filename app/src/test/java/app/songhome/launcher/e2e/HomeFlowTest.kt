package app.songhome.launcher.e2e

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.EntryActivity
import app.songhome.launcher.FakeMediaSource
import app.songhome.launcher.HomeActivity
import app.songhome.launcher.R
import app.songhome.launcher.SettingsActivity
import app.songhome.launcher.StartupState
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.DefaultLayouts
import app.songhome.launcher.layout.GridSpec
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.safety.EventKind
import app.songhome.launcher.safety.GuardService
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.SafetyEvent
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.safety.SafetyPolicy
import app.songhome.launcher.safety.UsbRescue
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.CardGridView
import app.songhome.launcher.ui.EditOverlay
import app.songhome.launcher.ui.LayoutSaves
import app.songhome.launcher.ui.cards.WidgetCardView
import app.songhome.launcher.ui.cards.PlacesCardView
import app.songhome.launcher.ui.cards.PrayerCardView
import app.songhome.launcher.widgets.FakeWidgetBackend
import app.songhome.launcher.widgets.Widgets
import app.songhome.launcher.widgets.WidgetPickerActivity
import app.songhome.launcher.ui.EditController
import app.songhome.launcher.ui.CardStyleActivity
import app.songhome.launcher.ui.Corner
import app.songhome.launcher.ui.Font
import app.songhome.launcher.ui.IconShape
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.cards.CardSurface
import app.songhome.launcher.ui.scenes.FakeFrameSource
import app.songhome.launcher.ui.scenes.SceneView
import app.songhome.launcher.look.CardColors
import app.songhome.launcher.settings.WallpaperFiles
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.app.Activity
import app.songhome.launcher.apps.Folder
import app.songhome.launcher.apps.Folders
import app.songhome.launcher.layout.PageStore
import app.songhome.launcher.ui.HomePager
import app.songhome.launcher.ui.DockView
import app.songhome.launcher.ui.cards.ShortcutsCardView
import app.songhome.launcher.settings.Lock
import app.songhome.launcher.ui.AppDrawerActivity
import app.songhome.launcher.note.NoteEditActivity
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.people.ContactsEditActivity
import app.songhome.launcher.photos.PhotoFrameEditActivity
import app.songhome.launcher.ui.AppPickerActivity
import app.songhome.launcher.ui.cards.PhotoFrameCardView
import app.songhome.launcher.ui.cards.TimerCardView
import app.songhome.launcher.timer.TimerState
import app.songhome.launcher.share.ShareExport
import app.songhome.launcher.share.ShareImport
import app.songhome.launcher.share.ShareSwap
import app.songhome.launcher.share.ShareVolumes
import app.songhome.launcher.share.UsbDir
import app.songhome.launcher.util.Lang
import app.songhome.launcher.home.HomeButtonGate
import app.songhome.launcher.home.HomeButtonPolicy
import app.songhome.launcher.home.HomeButtonService
import app.songhome.launcher.home.HomeTarget
import android.view.accessibility.AccessibilityEvent
import org.robolectric.shadows.ShadowLooper
import org.junit.After
import org.junit.Assert.*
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
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.util.concurrent.Executor

/**
 * Whole-flow checks through the real HomeActivity, SafetyLog, SafetyPolicy, HomeSwitch, RescueScanner,
 * LayoutStore and Prefs (no verdict stub). Only threads are made controllable: every background task
 * runs to completion on a helper thread, then its main-thread posts are delivered.
 */
@RunWith(RobolectricTestRunner::class)
abstract class HomeFlowTestBase {
    @get:Rule val tmp = TemporaryFolder()
    protected val app: Application = ApplicationProvider.getApplicationContext()
    protected abstract val orientation: Orientation

    private val offMain = Executor { r -> Thread(r).apply { start(); join() } }
    private val defaultWriter = LayoutSaves.writer
    private lateinit var ctl: ActivityController<HomeActivity>
    protected val home get() = ctl.get()
    private val grid get() = home.findViewById<CardGridView>(R.id.card_area)
    private val overlay get() = home.findViewById<EditOverlay>(R.id.edit_overlay)
    private val banner get() = home.findViewById<View>(R.id.safe_banner)

    private val other get() = if (orientation == Orientation.LANDSCAPE) Orientation.PORTRAIT else Orientation.LANDSCAPE
    private val otherQualifiers get() =
        if (orientation == Orientation.LANDSCAPE) "w720dp-h1280dp-port-hdpi" else "w1280dp-h720dp-land-hdpi"
    private val ownQualifiers get() =
        if (orientation == Orientation.LANDSCAPE) "w1280dp-h720dp-land-hdpi" else "w720dp-h1280dp-port-hdpi"

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        NowPlaying.factory = { FakeMediaSource() }
        UsbRescue.resetForTest()
        HomeActivity.resetForTest()
        HomeActivity.background = { Thread(it).apply { start(); join() } }
        RescueScanner.factory = { RescueScanner(File(tmp.root, "storage")) }
        LayoutSaves.resetForTest()
        LayoutSaves.executor = offMain
        io {
            File(app.filesDir, "layouts").deleteRecursively()
            SafetyLog.forContext(app).clear()
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            Prefs.load(app).firstRunDone = true
        }
        HomeSwitch.enableOurHome(app)
    }

    @After fun tearDown() {
        TestSupport.reset()
        NowPlaying.factory = { NowPlaying(it) }
        HomeActivity.resetForTest()
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        RescueScanner.factory = { RescueScanner() }
        LayoutSaves.writer = defaultWriter
        LayoutSaves.resetForTest()
        RuntimeEnvironment.setQualifiers(ownQualifiers)
        io {
            File(app.filesDir, "layouts").deleteRecursively()
            SafetyLog.forContext(app).clear()
        }
    }

    protected fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun idle() = TestSupport.idleMain()
    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun store() = LayoutStore(File(app.filesDir, "layouts"))
    private fun stored(o: Orientation) = io { store().load(o) }
    private fun aliasEnabled() = HomeSwitch.isOurHomeEnabled(app)

    private fun launch(): HomeActivity {
        ctl = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).setup())
        idle()
        return home
    }

    private fun recordEvents(vararg kinds: EventKind) = io {
        val log = SafetyLog.forContext(app)
        kinds.forEachIndexed { i, k -> log.record(SafetyEvent(k, System.currentTimeMillis() - 1_000L * (i + 1))) }
    }

    private fun cardIds() =
        (0 until grid.childCount).map { (grid.getChildAt(it).layoutParams as CardGridView.LayoutParams).card?.id }

    private var downTime = 0L
    private fun send(target: View, action: Int, x: Float, y: Float) {
        if (action == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
        target.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun enterEdit() {
        val v = grid.viewFor("clock")!!
        val loc = IntArray(2)
        v.getLocationInWindow(loc)
        val x = loc[0] + v.width / 2f
        val y = loc[1] + v.height / 2f
        val root = home.window.decorView
        send(root, MotionEvent.ACTION_DOWN, x, y)
        idleFor(700)
        send(root, MotionEvent.ACTION_UP, x, y)
        idle()
        assertTrue(home.editController!!.editing)
    }

    /** Drags the clock card by finger to the top-left cell of [target]. */
    private fun dragClockTo(target: Card) {
        val edit = home.editController!!
        val from = grid.cardRect(edit.layout!!.cards.first { it.id == "clock" })
        val to = grid.cardRect(target)
        val x = from.exactCenterX()
        val y = from.exactCenterY()
        val dx = (to.left - from.left).toFloat()
        val dy = (to.top - from.top).toFloat()
        send(overlay, MotionEvent.ACTION_DOWN, x, y)
        for (i in 1..4) send(overlay, MotionEvent.ACTION_MOVE, x + dx * i / 4, y + dy * i / 4)
        send(overlay, MotionEvent.ACTION_UP, x + dx, y + dy)
        idle()
    }

    private fun rotate(to: String) {
        RuntimeEnvironment.setQualifiers(to)
        ctl.recreate()
        idle()
    }

    @Test fun homeStartsAndShowsDefaultCards() {
        val a = launch()
        assertEquals(orientation, a.orientation)
        assertEquals(StartupState.NORMAL, a.startupState)
        assertEquals(View.GONE, banner.visibility)
        assertFalse(a.isFinishing)
        assertEquals(DefaultLayouts.forOrientation(orientation).cards.map { it.id }, cardIds())
        assertTrue(aliasEnabled())
    }

    @Test fun rotationLoadsOtherOrientationLayout() {
        launch()
        assertEquals(DefaultLayouts.forOrientation(orientation).cards.map { it.id to it.w }, cardsOf(home))
        rotate(otherQualifiers)
        assertEquals(other, home.orientation)
        assertEquals(DefaultLayouts.forOrientation(other).cards.map { it.id to it.w }, cardsOf(home))
        rotate(ownQualifiers)
        assertEquals(orientation, home.orientation)
        assertEquals(DefaultLayouts.forOrientation(orientation).cards.map { it.id to it.w }, cardsOf(home))
    }

    private fun cardsOf(a: HomeActivity) = a.editController!!.layout!!.cards.map { it.id to it.w }

    @Test fun twoRecordedEventsHandBackOnStart() {
        recordEvents(EventKind.FREEZE, EventKind.CRASH)
        val a = launch()
        assertFalse("hand-back disables the HOME alias", aliasEnabled())
        assertTrue(a.isFinishing)
        assertEquals("the log is kept as evidence", 2, io { SafetyLog.forContext(app).events() }.size)
    }

    @Test fun oneRecordedEventShowsSafeModeBanner() {
        recordEvents(EventKind.FREEZE)
        val a = launch()
        assertEquals(StartupState.SAFE_MODE, a.startupState)
        assertEquals(View.VISIBLE, banner.visibility)
        assertTrue(aliasEnabled())
        assertFalse(a.isFinishing)
        assertEquals("cards still show in safe mode", DefaultLayouts.forOrientation(orientation).cards.size, grid.childCount)
    }

    @Test fun staleEventsDoNotTriggerSafeMode() {
        io {
            val log = SafetyLog.forContext(app)
            log.record(SafetyEvent(EventKind.FREEZE, System.currentTimeMillis() - SafetyPolicy.WINDOW_MS - 60_000L))
            log.record(SafetyEvent(EventKind.CRASH, System.currentTimeMillis() - SafetyPolicy.WINDOW_MS - 120_000L))
        }
        val a = launch()
        assertEquals(StartupState.NORMAL, a.startupState)
        assertTrue(aliasEnabled())
    }

    @Test fun safeModeBannerTapClearsLogAndRestoresNormal() {
        recordEvents(EventKind.CRASH)
        val a = launch()
        assertEquals(View.VISIBLE, banner.visibility)
        banner.performClick()
        idle()
        assertEquals(View.GONE, banner.visibility)
        assertEquals(StartupState.NORMAL, a.startupState)
        assertEquals(emptyList<SafetyEvent>(), io { SafetyLog.forContext(app).events() })
        assertTrue(aliasEnabled())
    }

    @Test fun useBydHomeButtonDisablesAlias() {
        val c = Robolectric.buildActivity(SettingsActivity::class.java, Intent())
        TestSupport.track(c).setup()
        idle()
        val a = c.get()
        fun texts(v: View): List<TextView> =
            if (v is TextView) listOf(v)
            else if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()
        texts(a.window.decorView).first { it.text.toString() == "Use BYD home screen" }.performClick()
        idle()
        assertEquals(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            app.packageManager.getComponentEnabledSetting(ComponentName(app, "app.songhome.launcher.HomeAlias"))
        )
        // and Home, if it is launched anyway, hands straight back
        shadowOf(app).clearNextStartedActivities()
        val h = launch()
        assertTrue(h.isFinishing)
        val started = shadowOf(app).nextStartedActivity
        assertTrue(started.hasCategory(Intent.CATEGORY_HOME))
    }

    @Test fun recoveryAfterHandBackDoesNotImmediatelyHandBackAgain() {
        recordEvents(EventKind.FREEZE, EventKind.FREEZE)
        assertTrue(launch().isFinishing)
        assertFalse(aliasEnabled())
        val c = Robolectric.buildActivity(SettingsActivity::class.java, Intent())
        TestSupport.track(c).setup()
        idle()
        fun texts(v: View): List<TextView> =
            if (v is TextView) listOf(v)
            else if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()
        texts(c.get().window.decorView).first { it.text.toString() == "Use Song Home" }.performClick()
        idle()
        assertTrue(aliasEnabled())
        RuntimeEnvironment.setQualifiers(ownQualifiers)
        HomeActivity.resetForTest()
        val again = launch()
        assertFalse(again.isFinishing)
        assertEquals(StartupState.NORMAL, again.startupState)
        assertTrue(aliasEnabled())
    }

    @Test fun singleIconAfterHandBackOpensSettingsThenHomeAfterUseSongHome() {
        fun texts(v: View): List<TextView> =
            if (v is TextView) listOf(v)
            else if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()
        fun tapEntry(): Intent? {
            shadowOf(app).clearNextStartedActivities()
            val e = TestSupport.track(Robolectric.buildActivity(EntryActivity::class.java).create())
            idle()
            return shadowOf(e.get()).nextStartedActivity
        }
        try {
            HomeSwitch.handBackToByd(app, "test")
            assertFalse(aliasEnabled())
            val toSettings = tapEntry()!!
            assertEquals(SettingsActivity::class.java.name, toSettings.component!!.className)
            val c = Robolectric.buildActivity(SettingsActivity::class.java, Intent())
            TestSupport.track(c).setup()
            idle()
            texts(c.get().window.decorView).first { it.text.toString() == "Use Song Home" }.performClick()
            idle()
            assertTrue(aliasEnabled())
            val toHome = tapEntry()!!
            assertEquals(ComponentName(app.packageName, "app.songhome.launcher.HomeAlias"), toHome.component)
            assertEquals(Intent.ACTION_MAIN, toHome.action)
        } finally {
            EntryActivity.resetForTest()
        }
    }

    /** App start binds the guard, whose start-up scan finds the stick; Home then never stays on screen. */
    @Test fun rescueFileOnStartHandsBack() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        File(tmp.root, "storage/ABCD-1234").mkdirs()
        File(tmp.root, "storage/ABCD-1234/Restore_BYD_Home.txt").writeText("")
        val guard = Robolectric.buildService(GuardService::class.java).create()
        try {
            guard.get().startupScanThread!!.join(5_000)
            assertFalse(aliasEnabled())
            val a = launch()
            assertTrue(a.isFinishing)
        } finally {
            guard.destroy()
        }
    }

    /** The guard's scan hands back while Home is already on screen: our own PACKAGE_CHANGED makes it leave. */
    @Test fun rescueFileWhileHomeIsShownMakesHomeLeave() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        val a = launch()
        assertFalse(a.isFinishing)
        File(tmp.root, "storage/ABCD-1234").mkdirs()
        File(tmp.root, "storage/ABCD-1234/RESTORE_BYD_HOME.txt").writeText("")
        val guard = Robolectric.buildService(GuardService::class.java).create()
        try {
            guard.get().startupScanThread!!.join(5_000)
            assertFalse(aliasEnabled())
            TestSupport.deliverPackageChanged(app, app.packageName)
            idle()
            assertTrue(a.isFinishing)
        } finally {
            guard.destroy()
        }
    }

    @Test fun rescueFileOnEmulatedStorageIsIgnored() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        File(tmp.root, "storage/emulated").mkdirs()
        File(tmp.root, "storage/emulated/RESTORE_BYD_HOME.txt").writeText("")
        val a = launch()
        assertTrue(aliasEnabled())
        assertFalse(a.isFinishing)
    }

    @Test fun firstRunThenSettingsUseBydHandsBack() {
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit(); Prefs.resetForTest(); Prefs.load(app) }
        val a = launch()
        val started = generateSequence { shadowOf(app).nextStartedActivity }.toList()
        val settings = started.single { it.component?.className == SettingsActivity::class.java.name }
        assertTrue(settings.getBooleanExtra(SettingsActivity.EXTRA_FIRST_RUN, false))
        assertFalse(a.isFinishing)

        val c = Robolectric.buildActivity(SettingsActivity::class.java, settings)
        TestSupport.track(c).setup()
        idle()
        fun texts(v: View): List<TextView> =
            if (v is TextView) listOf(v)
            else if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()
        texts(c.get().window.decorView).first { it.text.toString() == "Use BYD home screen" }.performClick()
        idle()
        assertFalse(aliasEnabled())
        shadowOf(home).clearNextStartedActivities()
        ctl.pause().resume() // back on the running Home: it sees HomeAlias is off and leaves for BYD's
        idle()
        assertTrue(home.isFinishing)
        assertTrue(generateSequence { shadowOf(home).nextStartedActivity }.any { it.hasCategory(Intent.CATEGORY_HOME) })
        shadowOf(app).clearNextStartedActivities()
        val again = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).create())
        assertTrue(again.get().isFinishing)
    }

    @Test fun editModeMoveIsPersisted() {
        val seeded = HomeLayout(
            cards = listOf(
                Card("clock", CardType.CLOCK, 0, 0, 2, 2),
                Card("music", CardType.MUSIC, 4, 0, 4, 2),
                Card("shortcuts", CardType.SHORTCUTS, 0, 2, 4, 2),
            ),
            dock = emptyList(),
        )
        io { store().save(Orientation.LANDSCAPE, seeded) }
        if (orientation == Orientation.PORTRAIT) return // the seeded grid is the landscape one
        launch()
        enterEdit()
        dragClockTo(Card("t", CardType.CLOCK, 4, 2, 2, 2))
        val moved = home.editController!!.layout!!.cards.first { it.id == "clock" }
        assertEquals(4, moved.col)
        assertEquals(2, moved.row)
        assertEquals(moved, stored(Orientation.LANDSCAPE).cards.first { it.id == "clock" })
        // a fresh process-like start reads it back from disk
        LayoutSaves.resetForTest()
        LayoutSaves.executor = offMain
        ctl.destroy()
        val again = launch()
        assertEquals(moved, again.editController!!.layout!!.cards.first { it.id == "clock" })
    }

    @Test fun editThenRotateThenBackKeepsBothOrientationsIndependent() {
        // Default layouts fill the grid, so seed this orientation with a free slot beside the clock.
        val roomy = if (orientation == Orientation.LANDSCAPE) HomeLayout(
            listOf(
                Card("clock", CardType.CLOCK, 0, 0, 2, 2),
                Card("music", CardType.MUSIC, 4, 0, 4, 2),
                Card("shortcuts", CardType.SHORTCUTS, 0, 2, 4, 2),
            ), emptyList()
        ) else HomeLayout(
            listOf(
                Card("clock", CardType.CLOCK, 0, 0, 2, 2),
                Card("music", CardType.MUSIC, 0, 2, 4, 2),
                Card("shortcuts", CardType.SHORTCUTS, 0, 4, 4, 4),
            ), emptyList()
        )
        io { store().save(orientation, roomy) }
        launch()
        enterEdit()
        val edit = home.editController!!
        val target = freeCell(edit.layout!!)
        dragClockTo(target)
        val movedHere = edit.layout!!
        assertNotEquals(DefaultLayouts.forOrientation(orientation), movedHere)
        assertEquals(movedHere, stored(orientation))

        rotate(otherQualifiers)
        assertFalse(home.editController!!.editing)
        assertEquals(DefaultLayouts.forOrientation(other), home.editController!!.layout)
        assertEquals("other orientation untouched on disk", DefaultLayouts.forOrientation(other), stored(other))

        rotate(ownQualifiers)
        assertEquals(movedHere, home.editController!!.layout)
        assertEquals(DefaultLayouts.forOrientation(other), stored(other))
    }

    /** Destinations + Prayer times + a (fake backend) widget in landscape: saved, restored, widget id freed. */

    @Test fun pagesFlow() {
        val a = launch()
        val before = stored(orientation)
        enterEdit()
        overlay.pagesButton.performClick()
        a.editController!!.pagesMenuItem("Add page")!!.performClick()
        idle()
        overlay.addButton.performClick()
        a.editController!!.addMenuItem(CardType.CLOCK)!!.performClick()
        idle()
        overlay.doneButton.performClick()
        idle()
        ctl.recreate()
        idle()
        val pager = home.findViewById<app.songhome.launcher.ui.HomePager>(R.id.home_pager)
        assertEquals(2, pager.grids.size)
        assertEquals(View.VISIBLE, home.findViewById<View>(R.id.page_dots).visibility)
        assertEquals(1, pager.grids[1].childCount)
        assertTrue(pager.grids[1].getChildAt(0) is app.songhome.launcher.ui.cards.ClockCardView)
        assertEquals(before, stored(orientation))
    }

    /** v0.6: page 2 with a folder, gestures, 8-slot dock with labels, lock + PIN, all surviving a recreate. */
    @Test fun moreSpaceFlow() {
        TestSupport.installApp(app, "app.a", label = "A")
        val folder = Folder("abcd1234", "Car", listOf("app.a/app.a.Main"))
        TestSupport.writeFolders(app, listOf(folder))
        Folders.resetForTest()
        io {
            val ps = PageStore(File(app.filesDir, "layouts"))
            ps.savePage(orientation, "pagetwo1", HomeLayout(listOf(Card("shortcuts", CardType.SHORTCUTS, 0, 0, 4, 2, apps = listOf("folder:abcd1234"))), emptyList()))
            ps.saveManifest(orientation, listOf("pagetwo1"))
        }
        val p = io { Prefs.load(app) }
        p.swipeUpApps = true
        p.doubleTapDim = true
        p.dockSlots = 8
        p.dockLabels = true
        launch()
        idle()
        val pager = home.findViewById<HomePager>(R.id.home_pager)
        assertEquals(2, pager.grids.size)
        assertEquals(1, pager.grids[1].childCount)
        val dock = home.findViewById<DockView>(R.id.dock)
        assertEquals(8, dock.maxApps)
        assertTrue(dock.showLabels)

        // lock with a PIN, then restart: pages, folder tile, dock and lock all come back
        Lock.setPin(app, "1234") { }
        idle()
        p.layoutLocked = true
        ctl.recreate()
        idle()
        val pager2 = home.findViewById<HomePager>(R.id.home_pager)
        assertEquals(2, pager2.grids.size)
        assertTrue(pager2.grids[1].getChildAt(0) is ShortcutsCardView)
        assertEquals(8, home.findViewById<DockView>(R.id.dock).maxApps)
        assertTrue(Lock.isLocked(app))

        // locked: long-press refused
        val v = grid.viewFor("clock")!!
        val loc = IntArray(2)
        v.getLocationInWindow(loc)
        val x = loc[0] + v.width / 2f
        val y = loc[1] + v.height / 2f
        val root = home.window.decorView
        send(root, MotionEvent.ACTION_DOWN, x, y)
        idleFor(700)
        send(root, MotionEvent.ACTION_UP, x, y)
        idle()
        assertFalse(home.editController!!.editing)

        // swipe up opens the app list (the gesture is not part of the lock)
        val dp = app.resources.displayMetrics.density
        val t0 = SystemClock.uptimeMillis()
        fun ev(a: Int, t: Long, yy: Float) {
            val e = MotionEvent.obtain(t0, t, a, x, yy, 0)
            root.dispatchTouchEvent(e)
            e.recycle()
        }
        ev(MotionEvent.ACTION_DOWN, t0, y)
        for (i in 1..8) ev(MotionEvent.ACTION_MOVE, t0 + 25L * i, y - 20f * dp * i)
        ev(MotionEvent.ACTION_UP, t0 + 220, y - 160f * dp)
        idle()
        assertEquals(AppDrawerActivity::class.java.name,
            shadowOf(app).nextStartedActivity?.component?.className)

        // unlock through the PIN, then edit mode works
        var result: Lock.Result? = null
        Lock.checkPin(app, "1234") { result = it }
        idle()
        assertEquals(Lock.Result.OK, result)
        p.layoutLocked = false
        enterEdit()
        Folders.resetForTest()
        io { File(app.filesDir, "folders.json").delete() }
    }

    @Test fun liveCardsFlow() {
        if (orientation == Orientation.PORTRAIT) return
        val fake = FakeWidgetBackend()
        val clockWidget = ComponentName("com.example.clock", "com.example.clock.Widget")
        Widgets.backend = fake
        try {
            val roomy = HomeLayout(
                listOf(Card("clock", CardType.CLOCK, 0, 0, 2, 2), Card("music", CardType.MUSIC, 4, 0, 4, 2)),
                emptyList(),
            )
            io { store().save(Orientation.LANDSCAPE, roomy) }
            launch()
            enterEdit()
            val edit = home.editController!!
            val overlay = home.findViewById<EditOverlay>(R.id.edit_overlay)

            overlay.addButton.performClick()
            edit.addMenuItem(CardType.PLACES)!!.performClick()
            idle()
            overlay.addButton.performClick()
            edit.addMenuItem(CardType.PRAYER)!!.performClick()
            idle()
            overlay.addButton.performClick()
            edit.addMenuItem(CardType.WIDGET)!!.performClick()
            idle()
            val req = shadowOf(home).nextStartedActivityForResult
            assertEquals(EditController.REQ_WIDGET_PICK, req.requestCode)
            val data = Intent()
                .putExtra(WidgetPickerActivity.EXTRA_PROVIDER, clockWidget.flattenToString())
                .putExtra(WidgetPickerActivity.EXTRA_HAS_CONFIGURE, false)
                .putExtra(WidgetPickerActivity.EXTRA_ORIENTATION, "LANDSCAPE")
            shadowOf(home).receiveResult(req.intent, Activity.RESULT_OK, data)
            idle()

            val types = edit.layout!!.cards.map { it.type }
            assertTrue(types.containsAll(listOf(CardType.PLACES, CardType.PRAYER, CardType.WIDGET)))
            val widgetCard = edit.layout!!.cards.first { it.type == CardType.WIDGET }
            assertEquals(listOf(100), fake.allocated)
            assertEquals(100, widgetCard.widgetId)
            assertEquals(edit.layout, stored(Orientation.LANDSCAPE))
            val portraitFile = File(app.filesDir, "layouts/layout-portrait.json")
            assertFalse("portrait untouched", portraitFile.exists())

            // restart from the saved file: all three come back
            val saved = stored(Orientation.LANDSCAPE)
            LayoutSaves.resetForTest()
            LayoutSaves.executor = offMain
            ctl.destroy()
            launch()
            assertEquals(saved, home.editController!!.layout)
            fun kind(c: Card) = grid.viewFor(c.id)
            assertTrue(kind(saved.cards.first { it.type == CardType.PLACES }) is PlacesCardView)
            assertTrue(kind(saved.cards.first { it.type == CardType.PRAYER }) is PrayerCardView)
            assertTrue(kind(saved.cards.first { it.type == CardType.WIDGET }) is WidgetCardView)

            // removing the widget frees its id
            enterEdit()
            overlay.decorFor(widgetCard.id)!!.remove.performClick()
            idle()
            assertEquals(listOf(100), fake.deleted)
            assertTrue(stored(Orientation.LANDSCAPE).cards.none { it.type == CardType.WIDGET })
            assertFalse("portrait still untouched", portraitFile.exists())
            assertEquals(emptyList<String>(), fake.wrongThread)
        } finally {
            Widgets.resetForTest()
        }
    }

    private fun fillColor(id: String): Int {
        val d = grid.viewFor(id)!!.background
        val g = if (d is LayerDrawable) d.getDrawable(0) as GradientDrawable else d as GradientDrawable
        return g.color!!.defaultColor
    }

    /** v0.5: global look, one styled card and a scene survive a restart; Reset style goes back to the original look. */
    @Test fun styleFlow() {
        SceneView.resetForTest()
        val sources = ArrayList<FakeFrameSource>()
        SceneView.frameSourceFactory = { FakeFrameSource().also { sources.add(it) } }
        try {
            io {
                val p = Prefs.load(app)
                p.cardCorner = Corner.LARGE
                p.cardFont = Font.SERIF
                p.iconShape = IconShape.ROUND
            }
            launch()
            assertEquals(Corner.LARGE, Style.corner)
            enterEdit()
            val music = home.editController!!.layout!!.cards.first { it.id == "music" }
            val styled = music.copy(color = "navy")
            val result = Intent()
                .putExtra(CardStyleActivity.EXTRA_CARD, kotlinx.serialization.json.Json.encodeToString(Card.serializer(), styled))
                .putExtra(CardStyleActivity.EXTRA_CARD_ID, "music")
                .putExtra(CardStyleActivity.EXTRA_ORIENTATION, orientation.name)
            assertTrue(home.editController!!.onActivityResult(EditController.REQ_CARD_STYLE, Activity.RESULT_OK, result))
            idle()
            assertEquals("navy", stored(orientation).cards.first { it.id == "music" }.color)
            WallpaperFiles.chooseScene(app, Prefs.get(app)!!, "stars")
            idle()

            // restart: everything comes back from files and prefs
            Style.resetForTest()
            ctl.destroy()
            Prefs.resetForTest()
            TestSupport.syncBackground()
            launch()
            idle()
            assertEquals(Corner.LARGE, Style.corner)
            assertEquals(Font.SERIF, Style.font)
            assertEquals(IconShape.ROUND, Style.iconShape)
            assertEquals(CardColors.resolve("navy", Palette.accent) and 0xFFFFFF, fillColor("music") and 0xFFFFFF)
            assertEquals(CardColors.resolve("", Palette.accent) and 0xFFFFFF, fillColor("clock") and 0xFFFFFF)
            val scene = home.findViewById<SceneView>(R.id.scene_wallpaper)
            assertEquals(StartupState.NORMAL, home.startupState)
            assertEquals(View.VISIBLE, scene.visibility)
            assertTrue(scene.isStarted)
            assertTrue(sources.any { it.pending != null })

            // Reset style: original look, the card colour stays
            Prefs.get(app)!!.resetStyle()
            ctl.destroy()
            Style.resetForTest()
            Prefs.resetForTest()
            TestSupport.syncBackground()
            launch()
            idle()
            assertEquals(Corner.MEDIUM, Style.corner)
            assertEquals(Font.DEFAULT, Style.font)
            assertEquals(IconShape.ORIGINAL, Style.iconShape)
            assertEquals("navy", stored(orientation).cards.first { it.id == "music" }.color)
            assertEquals(CardColors.resolve("navy", Palette.accent) and 0xFFFFFF, fillColor("music") and 0xFFFFFF)
        } finally {
            SceneView.resetForTest()
        }
    }

    private fun textsOf(v: View): List<String> =
        if (v is TextView) listOf(v.text.toString())
        else if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { textsOf(v.getChildAt(it)) } else emptyList()

    private fun cardOf(type: CardType) = home.editController!!.layout!!.cards.first { it.type == type }
    private fun viewOf(type: CardType) = grid.viewFor(cardOf(type).id)

    private fun result(code: Int, intent: Intent) =
        assertTrue(home.editController!!.onActivityResult(code, Activity.RESULT_OK, intent))

    private fun findText(v: View, label: String): View? =
        if (v is TextView && v.text.toString() == label) v
        else if (v is android.view.ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { findText(v.getChildAt(it), label) } else null

    /** v0.7: all seven personal cards added and edited on page 1, restored after a restart; timer, valet and idle clock. */
    @Test fun personalFlow() {
        if (orientation == Orientation.PORTRAIT) return
        val frames = File(app.filesDir, "frames")
        try {
            TestSupport.installApp(app, "com.spotify.music", "com.spotify.music.Main", "Spotify")
            io {
                store().save(Orientation.LANDSCAPE, HomeLayout(listOf(Card("clock", CardType.CLOCK, 0, 0, 2, 1)), emptyList()))
                Prefs.get(app)!!.greetingName = "Sami"
                val dir = File(frames, "abcd1234")
                dir.mkdirs()
                for (n in 1..2) {
                    val b = android.graphics.Bitmap.createBitmap(64, 48, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
                    File(dir, "slide-0$n.jpg").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                }
            }
            launch()
            enterEdit()
            val edit = home.editController!!
            val types = listOf(CardType.NOTE, CardType.TIMER, CardType.CONTACTS, CardType.PHOTOS, CardType.GREETING, CardType.QUOTE, CardType.SOURCES)
            for (t in types) {
                overlay.addButton.performClick()
                edit.addMenuItem(t)!!.performClick()
                idle()
            }
            assertTrue("all seven added", edit.layout!!.cards.map { it.type }.containsAll(types))

            result(EditController.REQ_NOTE, Intent()
                .putExtra(NoteEditActivity.EXTRA_TEXT, "Buy bread")
                .putExtra(NoteEditActivity.EXTRA_CARD_ID, cardOf(CardType.NOTE).id)
                .putExtra(NoteEditActivity.EXTRA_ORIENTATION, "LANDSCAPE"))
            val people = listOf(Contact("Sami", "+962790000000"))
            result(EditController.REQ_CONTACTS, Intent()
                .putExtra(ContactsEditActivity.EXTRA_CONTACTS,
                    kotlinx.serialization.json.Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Contact.serializer()), people))
                .putExtra(ContactsEditActivity.EXTRA_CARD_ID, cardOf(CardType.CONTACTS).id)
                .putExtra(ContactsEditActivity.EXTRA_ORIENTATION, "LANDSCAPE"))
            result(EditController.REQ_PHOTOS, Intent()
                .putExtra(PhotoFrameEditActivity.EXTRA_FRAME, "abcd1234")
                .putExtra(PhotoFrameEditActivity.EXTRA_SECONDS, 30)
                .putExtra(PhotoFrameEditActivity.EXTRA_CARD_ID, cardOf(CardType.PHOTOS).id)
                .putExtra(PhotoFrameEditActivity.EXTRA_ORIENTATION, "LANDSCAPE"))
            result(EditController.REQ_SHORTCUTS, Intent()
                .putStringArrayListExtra(AppPickerActivity.EXTRA_SELECTED, arrayListOf("com.spotify.music/com.spotify.music.Main"))
                .putExtra(AppPickerActivity.EXTRA_CARD_ID, cardOf(CardType.SOURCES).id)
                .putExtra(AppPickerActivity.EXTRA_ORIENTATION, "LANDSCAPE"))
            idle()
            overlay.doneButton.performClick()
            idle()
            val saved = stored(Orientation.LANDSCAPE)
            assertEquals("Buy bread", saved.cards.first { it.type == CardType.NOTE }.text)
            assertEquals("abcd1234", saved.cards.first { it.type == CardType.PHOTOS }.frame)

            // restart: everything restored with its content
            LayoutSaves.resetForTest(); LayoutSaves.executor = offMain
            Prefs.resetForTest()
            ctl.recreate(); idle()
            assertEquals(saved, home.editController!!.layout)
            assertTrue(textsOf(viewOf(CardType.NOTE)!!).contains("Buy bread"))
            assertTrue(textsOf(viewOf(CardType.CONTACTS)!!).contains("Sami"))
            assertTrue(textsOf(viewOf(CardType.GREETING)!!).any { it.contains("Sami") })
            assertTrue(textsOf(viewOf(CardType.QUOTE)!!).let { it.contains("Quote of the day") || it.contains("Verse of the day") })
            assertTrue(viewOf(CardType.PHOTOS) is PhotoFrameCardView)
            assertTrue(textsOf(viewOf(CardType.SOURCES)!!).contains("Spotify"))

            // a running timer survives a restart with a fresh Prefs
            val timer = viewOf(CardType.TIMER) as TimerCardView
            findText(timer, "15 min")!!.performClick()
            idle()
            assertTrue(timer.stateForTest() is TimerState.Running)
            Prefs.resetForTest()
            ctl.recreate(); idle()
            assertTrue((viewOf(CardType.TIMER) as TimerCardView).stateForTest() is TimerState.Running)

            // valet: personal cards hidden, editing refused, layout untouched; off: everything back
            val before = stored(Orientation.LANDSCAPE)
            val p = Prefs.get(app)!!
            p.valetOn = true
            ctl.recreate(); idle()
            for (t in listOf(CardType.CONTACTS, CardType.PHOTOS, CardType.NOTE, CardType.GREETING)) assertNull("$t hidden", viewOf(t))
            assertNotNull(viewOf(CardType.QUOTE))
            home.editController!!.enter()
            assertFalse(home.editController!!.editing)
            assertEquals(before, stored(Orientation.LANDSCAPE))
            p.valetOn = false
            ctl.recreate(); idle()
            for (t in listOf(CardType.CONTACTS, CardType.PHOTOS, CardType.NOTE, CardType.GREETING)) assertNotNull("$t back", viewOf(t))

            // idle clock after 1 minute; the touch that wakes it is consumed
            p.idleMinutes = 1
            ctl.recreate(); idle()
            ctl.windowFocusChanged(true)
            idle()
            idleFor(61_000)
            assertTrue(home.idleShowing)
            val t0 = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, 100f, 100f, 0)
            assertTrue("waking touch consumed", home.dispatchTouchEvent(down))
            down.recycle()
            val up = MotionEvent.obtain(t0, t0 + 10, MotionEvent.ACTION_UP, 100f, 100f, 0)
            home.dispatchTouchEvent(up)
            up.recycle()
            idle()
            assertFalse(home.idleShowing)
            assertNull("nothing launched", shadowOf(home).nextStartedActivity)
        } finally {
            io { frames.deleteRecursively() }
        }
    }

    /** v0.8: seed a look and personal data, back up and save a theme, wipe like a reinstall, restore, then switch to Arabic. */
    @Test fun shareAndLanguageFlow() {
        val files = io { app.filesDir }
        fun jpeg(w: Int, h: Int, color: Int): ByteArray = io {
            val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
            java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
        }
        fun write(rel: String, bytes: ByteArray) = io { File(files, rel).apply { parentFile!!.mkdirs(); writeBytes(bytes) } }
        val land = """{"cards":[{"id":"clock","type":"CLOCK","col":0,"row":0,"w":3,"h":2,"color":"navy"},""" +
            """{"id":"note","type":"NOTE","col":3,"row":0,"w":3,"h":2,"text":"Buy milk"},""" +
            """{"id":"widget","type":"WIDGET","col":0,"row":2,"w":4,"h":2,"widgetId":42,"provider":"com.example.clock/com.example.clock.Widget"}],""" +
            """"dock":["app.a/app.a.Main","folder:abc12345"]}"""
        val port = """{"cards":[{"id":"clock","type":"CLOCK","col":0,"row":0,"w":4,"h":2}],"dock":[]}"""
        val page2 = """{"cards":[{"id":"p2clock","type":"CLOCK","col":0,"row":0,"w":2,"h":2}],"dock":[]}"""
        TestSupport.installApp(app, "app.a", label = "A")
        TestSupport.installApp(app, "app.b", label = "B")
        write("wallpaper", jpeg(640, 360, 0xFF102030.toInt()))
        write("layouts/layout-landscape.json", land.toByteArray())
        write("layouts/layout-portrait.json", port.toByteArray())
        write("layouts/pages-landscape.json", """{"pages":["page0002"]}""".toByteArray())
        write("layouts/page-landscape-page0002.json", page2.toByteArray())
        write("folders.json", """{"folders":[{"id":"abc12345","name":"Tools","apps":["app.b/app.b.Main"]}]}""".toByteArray())
        write("people/pppp0001.jpg", jpeg(192, 192, 0xFF0000FF.toInt()))
        write("frames/ffff0002/slide-00.jpg", jpeg(320, 200, 0xFF00FFFF.toInt()))
        write("language.json", """{"lang":"en","digits":"latn"}""".toByteArray())
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear()
                .putBoolean("firstRunDone", true)
                .putString("wallpaperPath", File(files, "wallpaper").path)
                .putInt("accent", 0xFF3D8BFF.toInt()).putInt("cardTransparency", 35).putBoolean("cardGlow", true)
                .putString("greetingName", "Layla").putString("lockPinHash", "HASH").putString("lockPinSalt", "SALT")
                .putBoolean("layoutLocked", false).putInt("videoFailures", 2)
                .commit()
        }
        Prefs.resetForTest()
        TestSupport.syncBackground()

        fun snapshot(): Map<String, String> = io {
            val sh = java.security.MessageDigest.getInstance("MD5")
            files.walkTopDown().filter { it.isFile && !it.relativeTo(files).path.startsWith("share") }
                .associate { it.relativeTo(files).path to sh.digest(it.readBytes()).joinToString("") { b -> "%02x".format(b) } }
        }
        val never = setOf("lockPinHash", "lockPinSalt", "layoutLocked", "valetOn", "timers", "videoFailures", "videoDisabled",
            "videoDeaths", "firstRunDone", "wallpaperPath", "wallpaperIsVideo", "nightWallpaperPath")
        fun prefsNoNever(): Map<String, Any?> = io { HashMap(app.getSharedPreferences(Prefs.NAME, 0).all).filterKeys { it !in never } }

        val usb = io { File(tmp.root, "usb").apply { mkdirs() } }
        val dir = UsbDir(usb, "USB")
        val backup = io { ShareExport.exportBackup(app, dir, java.time.Instant.now(), {}, { false }) }
        val backupFile = (backup as ShareExport.Result.Saved).file
        val theme = io { ShareExport.exportTheme(app, "Night blue", dir, {}, { false }) }
        assertTrue(theme is ShareExport.Result.Saved)
        val zipText = io { java.util.zip.ZipFile(backupFile).use { z -> z.entries().asSequence().joinToString("\n") { it.name } } }
        assertFalse("no PIN in a backup", zipText.contains("lock"))

        val layoutsBefore = snapshot().filterKeys { it.startsWith("layouts/") || it == "folders.json" || it.startsWith("people/") || it.startsWith("frames/") || it == "language.json" }
        val prefsBefore = prefsNoNever()

        // simulated reinstall: files and prefs gone
        TestSupport.reset()
        io {
            files.listFiles()!!.forEach { it.deleteRecursively() }
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
        }
        Prefs.resetForTest()
        TestSupport.syncBackground()
        assertTrue(snapshot().isEmpty())

        val staged = io { ShareImport.stage(app, backupFile, ShareVolumes.Kind.BACKUP, true, {}, { false }) }
        assertTrue(staged is ShareImport.Staged)
        assertTrue(io { ShareSwap.apply(app, staged as ShareImport.Staged, ShareSwap.Op.RESTORE) })

        val after = snapshot()
        val layoutsAfter = after.filterKeys { it.startsWith("layouts/") || it == "folders.json" || it.startsWith("people/") || it.startsWith("frames/") || it == "language.json" }
        // the widget id is dropped on export, so only that file differs
        // pictures are decoded and re-encoded on import, so people photos and frames match by name
        for ((k, v) in layoutsBefore) {
            if (k == "layouts/layout-landscape.json" || k.startsWith("people/") || k.startsWith("frames/")) assertNotNull(k, layoutsAfter[k])
            else assertEquals(k, v, layoutsAfter[k])
        }
        assertEquals(layoutsBefore.keys, layoutsAfter.keys)
        assertEquals(prefsBefore.filterKeys { it != "wallpaper.kind" }, prefsNoNever().filterKeys { it in prefsBefore.keys })
        assertNull("PIN not restored", io { app.getSharedPreferences(Prefs.NAME, 0).getString("lockPinHash", null) })
        val restored = io { LayoutStore(File(files, "layouts")).load(Orientation.LANDSCAPE) }
        val w = restored.cards.first { it.type == CardType.WIDGET }
        assertEquals("widget id dropped (placeholder)", 0, w.widgetId)
        assertEquals("com.example.clock/com.example.clock.Widget", w.provider)
        assertEquals("Buy milk", restored.cards.first { it.id == "note" }.text)

        // Home shows it, then Arabic: RTL text, same grid geometry
        Prefs.resetForTest()
        TestSupport.syncBackground()
        val h1 = launch()
        idle()
        fun geometry() = (0 until grid.childCount).map { val v = grid.getChildAt(it); listOf(v.left, v.top, v.width, v.height) }
        val englishGeometry = geometry()
        assertFalse(Lang.isRtl(h1))
        var saved = false
        Lang.save(app, Lang.Choice.AR, Lang.Digits.WESTERN) { saved = true }
        idle()
        assertTrue(saved)
        ctl.recreate()
        idle()
        assertTrue("Arabic is right-to-left", Lang.isRtl(home))
        assertEquals(View.LAYOUT_DIRECTION_LTR, grid.layoutDirection)
        assertEquals("grid geometry equal in Arabic", englishGeometry, geometry())
    }

    /** v0.9: service + real readConditions. Redirect only while Song Home is the chosen home. */
    @Test fun homeButtonRedirectsOnlyWhileSongHomeIsHome() {
        fun texts(v: View): List<TextView> =
            if (v is TextView) listOf(v)
            else if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()
        val l3 = "com.android.launcher3"
        val l3Cls = "com.android.launcher3.Launcher"
        val started = ArrayList<Intent>()
        var now = 1_000_000L
        HomeButtonGate.resetForTest()
        HomeButtonGate.clock = { now }
        HomeButtonService.findTargets = { setOf(HomeTarget(l3, setOf(l3Cls))) }
        HomeButtonService.conditions = { HomeButtonService.readConditions(it) }
        HomeButtonService.starter = { _, i -> started.add(i) }
        try {
            TestSupport.awaitPrefs(app)
            Prefs.get(app)!!.homeButtonRedirect = true
            val svc = Robolectric.setupService(HomeButtonService::class.java)
            svc.onServiceConnected()
            idle()
            fun event(pkg: String, cls: String) {
                val e = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
                e.packageName = pkg
                e.className = cls
                svc.onAccessibilityEvent(e)
            }
            fun toLauncher3() {
                now += 10_000 // past the redirect interval
                event("com.waze", "com.waze.Main")
                event(l3, l3Cls)
                now += 500
                ShadowLooper.idleMainLooper(HomeButtonPolicy.SETTLE_MS + 50, java.util.concurrent.TimeUnit.MILLISECONDS)
                idle()
            }
            assertTrue(aliasEnabled())
            toLauncher3()
            assertEquals(1, started.size)
            assertEquals("app.songhome.launcher.HomeAlias", started.single().component!!.className)

            // handed back: no redirect
            HomeSwitch.handBackToByd(app, "test")
            assertFalse(aliasEnabled())
            started.clear()
            toLauncher3()
            assertTrue(started.isEmpty())

            // "Use Song Home" (fake RescueScanner, no file): redirects again
            val c = Robolectric.buildActivity(SettingsActivity::class.java, Intent())
            TestSupport.track(c).setup()
            idle()
            texts(c.get().window.decorView).first { it.text.toString() == "Use Song Home" }.performClick()
            idle()
            assertTrue(aliasEnabled())
            started.clear()
            toLauncher3()
            assertEquals(1, started.size)
        } finally {
            HomeButtonService.resetForTest()
            HomeButtonGate.resetForTest()
        }
    }

    /** Some cell where the clock card can be dropped and end up different from where it is. */
    private fun freeCell(l: HomeLayout): Card {
        val clock = l.cards.first { it.id == "clock" }
        val spec = GridSpec.forOrientation(orientation)
        for (row in spec.rows - clock.h downTo 0) for (col in spec.cols - clock.w downTo 0) {
            val cand = clock.copy(col = col, row = row)
            if (cand == clock) continue
            val others = l.cards.filter { it.id != "clock" }
            if (others.none { overlaps(it, cand) }) return cand
        }
        throw AssertionError("no free cell in default layout")
    }

    private fun overlaps(a: Card, b: Card) =
        a.col < b.col + b.w && b.col < a.col + a.w && a.row < b.row + b.h && b.row < a.row + a.h
}

@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeFlowLandscapeTest : HomeFlowTestBase() {
    override val orientation = Orientation.LANDSCAPE
}

@Config(sdk = [29], qualifiers = "w720dp-h1280dp-port-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeFlowPortraitTest : HomeFlowTestBase() {
    override val orientation = Orientation.PORTRAIT
}
