package app.songhome.launcher.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.FakeMediaSource
import app.songhome.launcher.HomeActivity
import app.songhome.launcher.R
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.UsbRescue
import app.songhome.launcher.safety.Verdict
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.widgets.FakeWidgetBackend
import app.songhome.launcher.widgets.Widgets
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.util.concurrent.Executor

/** Opt-in gestures (swipe up, double-tap dim), driven through the real HomeActivity on the car's landscape screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class HomeGesturesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val defaultLoader = HomeActivity.layoutLoader
    private val widgetFake = FakeWidgetBackend()
    private val offMainSync = Executor { r -> Thread(r).apply { start(); join() } }

    /** Free cells at cols 2-3 rows 0-1 and cols 4-7 rows 2-3. */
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
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit(); Prefs.load(app).firstRunDone = true }
        seed(seeded)
    }

    @After fun tearDown() {
        TestSupport.reset()
        NowPlaying.factory = { NowPlaying(it) }
        HomeActivity.layoutLoader = defaultLoader
        HomeActivity.resetForTest()
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        RescueScanner.factory = { RescueScanner() }
        LayoutSaves.resetForTest()
        io { File(app.filesDir, "layouts").deleteRecursively() }
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun seed(l: HomeLayout) = io { LayoutStore(File(app.filesDir, "layouts")).save(Orientation.LANDSCAPE, l) }

    private lateinit var ctl: ActivityController<HomeActivity>
    private val home get() = ctl.get()
    private val edit get() = home.editController!!
    private val grid get() = home.findViewById<CardGridView>(R.id.card_area)
    private val dim get() = home.findViewById<View>(R.id.dim_layer)

    private fun start(): HomeActivity {
        ctl = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).setup())
        TestSupport.idleMain()
        return home
    }

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun on(swipe: Boolean = false, dim: Boolean = false, quick: Boolean = false) {
        val p = Prefs.get(app)!!
        p.swipeUpApps = swipe
        p.doubleTapDim = dim
        p.cardQuickOptions = quick
    }

    private val dp get() = app.resources.displayMetrics.density

    /** Window position of ([x], [y]) in the grid. */
    private fun inWindow(x: Float, y: Float): Pair<Float, Float> {
        val loc = IntArray(2)
        grid.getLocationInWindow(loc)
        return (loc[0] + x) to (loc[1] + y)
    }

    private fun centre(c: Card): Pair<Float, Float> {
        val r = grid.cardRect(c)
        return inWindow(r.exactCenterX(), r.exactCenterY())
    }

    private val emptySpot get() = centre(Card("", CardType.CLOCK, 2, 0, 1, 1))

    private var t = SystemClock.uptimeMillis()

    private fun ev(action: Int, down: Long, time: Long, x: Float, y: Float) {
        val e = MotionEvent.obtain(down, time, action, x, y, 0)
        home.window.decorView.dispatchTouchEvent(e)
        e.recycle()
    }

    /** One finger from ([x], [y]) by ([dx], [dy]) in 8 moves over [ms]. */
    private fun drag(x: Float, y: Float, dx: Float, dy: Float, ms: Long = 200) {
        val start = t
        ev(MotionEvent.ACTION_DOWN, start, start, x, y)
        for (i in 1..8) ev(MotionEvent.ACTION_MOVE, start, start + ms * i / 8, x + dx * i / 8, y + dy * i / 8)
        ev(MotionEvent.ACTION_UP, start, start + ms, x + dx, y + dy)
        t = start + ms + 1000
    }

    private fun tap(x: Float, y: Float, at: Long) {
        ev(MotionEvent.ACTION_DOWN, at, at, x, y)
        ev(MotionEvent.ACTION_UP, at, at + 40, x, y)
    }

    private fun doubleTap(x: Float, y: Float, gap: Long = 120) {
        val s = t
        tap(x, y, s)
        tap(x, y, s + 40 + gap)
        t = s + 2000
    }

    private fun press(v: View, ms: Long) {
        val loc = IntArray(2)
        v.getLocationInWindow(loc)
        val x = loc[0] + v.width / 2f
        val y = loc[1] + v.height / 2f
        val s = SystemClock.uptimeMillis()
        ev(MotionEvent.ACTION_DOWN, s, s, x, y)
        idleFor(ms)
        ev(MotionEvent.ACTION_UP, s, SystemClock.uptimeMillis(), x, y)
        TestSupport.idleMain()
    }

    private fun startedAppDrawer() = shadowOf(app).nextStartedActivity?.component?.className == AppDrawerActivity::class.java.name

    // ---- default: untouched v0.5 behaviour ----------------------------------------------------------

    @Test fun touchPathUnchangedWithGesturesOff() {
        TestSupport.installApp(app, "app.a", label = "A")
        seed(seeded.copy(cards = seeded.cards.map { if (it.type == CardType.SHORTCUTS) it.copy(apps = listOf("app.a/app.a.Main")) else it }))
        start()
        on()
        val (x, y) = emptySpot
        drag(x, y + 100, 0f, -300f * dp / 1.5f)
        doubleTap(x, y)
        TestSupport.idleMain()
        assertNull("no drawer", shadowOf(app).nextStartedActivity)
        assertEquals(View.GONE, dim.visibility)
        assertFalse(home.dimShown())
        // A card's button still gets its click.
        val shortcuts = grid.viewFor("shortcuts") as app.songhome.launcher.ui.cards.ShortcutsCardView
        val tile = (0 until shortcuts.childCount).map { shortcuts.getChildAt(it) }.filterIsInstance<AppTileView>().first()
        press(tile, 50)
        assertEquals("app.a/app.a.Main", shadowOf(app).nextStartedActivity?.component?.flattenToString())
        // And long-press still enters edit mode.
        press(grid.viewFor("clock")!!, 700)
        assertTrue(edit.editing)
        assertNull(edit.quickMenu)
    }

    // ---- swipe up -----------------------------------------------------------------------------------

    @Test fun swipeDoesNotFireAfterEditModeStartedMidGesture() {
        start()
        on(swipe = true)
        val (x, y) = emptySpot
        val s = t
        ev(MotionEvent.ACTION_DOWN, s, s, x, y + 100)
        edit.enter() // a long-press started edit mode
        for (i in 1..8) ev(MotionEvent.ACTION_MOVE, s, s + 25L * i, x, y + 100 - 20f * dp * i)
        ev(MotionEvent.ACTION_UP, s, s + 200, x, y + 100 - 160f * dp)
        TestSupport.idleMain()
        assertFalse("no app list while editing", startedAppDrawer())
    }

    @Test fun swipeUpOpensAppList() {
        start()
        on(swipe = true)
        val (x, y) = emptySpot
        drag(x, y + 100, 0f, -150f * dp)
        TestSupport.idleMain()
        assertTrue(startedAppDrawer())
    }

    @Test fun swipeUpFromACardOpensAppList() {
        start()
        on(swipe = true)
        val (x, y) = centre(seeded.cards[0])
        drag(x, y, 0f, -150f * dp)
        assertTrue(startedAppDrawer())
    }

    @Test fun shortOrDiagonalSwipeDoesNothing() {
        start()
        on(swipe = true)
        val (x, y) = emptySpot
        drag(x, y + 100, 0f, -60f * dp)
        assertNull(shadowOf(app).nextStartedActivity)
        drag(x, y + 100, -150f * dp, -150f * dp)
        assertNull(shadowOf(app).nextStartedActivity)
        drag(x, y, 0f, 150f * dp) // down is not up
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun swipeNeverStartsOnWidget() {
        val widget = Card("widget", CardType.WIDGET, 2, 0, 2, 2, widgetId = 42, provider = "com.example.clock/com.example.clock.Widget")
        seed(seeded.copy(cards = seeded.cards + widget))
        start()
        on(swipe = true)
        val (x, y) = centre(widget)
        drag(x, y, 0f, -150f * dp)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun noSwipeUpInEditMode() {
        start()
        on(swipe = true, dim = true)
        edit.enter()
        val (x, y) = emptySpot
        drag(x, y + 100, 0f, -150f * dp)
        doubleTap(x, y)
        assertNull(shadowOf(app).nextStartedActivity)
        assertFalse(home.dimShown())
    }

    @Test fun swipeCancelsTheChildrenOfTheGesture() {
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val pager = HomePager(activity)
        pager.addView(CardGridView(activity), android.view.ViewGroup.LayoutParams(-1, -1))
        class Probe(c: Context) : View(c) {
            val actions = ArrayList<Int>()
            override fun onTouchEvent(event: MotionEvent): Boolean { actions.add(event.actionMasked); return true }
        }
        val probe = Probe(activity)
        pager.grids[0].bind(HomeLayout(listOf(Card("c", CardType.CLOCK, 0, 0, 8, 4)), emptyList())) { probe }
        pager.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
        pager.layout(0, 0, 1920, 900)
        var swiped = 0
        val prefs = io { Prefs.load(app) }.also { it.swipeUpApps = true }
        pager.grids[0].touchInterceptor = HomeGestures(activity, pager, { prefs }, { false }, { swiped++ }, {})
        val s = SystemClock.uptimeMillis()
        fun e(a: Int, y: Float, time: Long) = MotionEvent.obtain(s, time, a, 900f, y, 0).also { pager.dispatchTouchEvent(it); it.recycle() }
        e(MotionEvent.ACTION_DOWN, 800f, s)
        for (i in 1..8) e(MotionEvent.ACTION_MOVE, 800f - 40f * dp * i, s + 25L * i)
        e(MotionEvent.ACTION_UP, 800f - 320f * dp, s + 220)
        assertEquals(1, swiped)
        assertEquals(MotionEvent.ACTION_CANCEL, probe.actions.last())
        assertFalse(MotionEvent.ACTION_UP in probe.actions)
    }

    // ---- double-tap dim -----------------------------------------------------------------------------

    @Test fun doubleTapEmptyDims() {
        start()
        on(dim = true)
        val (x, y) = emptySpot
        doubleTap(x, y)
        TestSupport.idleMain()
        assertEquals(View.VISIBLE, dim.visibility)
        assertEquals(0.8f, dim.alpha, 0.001f)
        assertTrue(home.dimShown())
        // A single tap on the dim layer undoes it and reaches nothing underneath.
        shadowOf(app).clearNextStartedActivities()
        val (cx, cy) = centre(seeded.cards[1])
        tap(cx, cy, t)
        t += 1000
        TestSupport.idleMain()
        assertEquals(View.GONE, dim.visibility)
        assertFalse(home.dimShown())
        assertNull(shadowOf(app).nextStartedActivity)
        assertFalse(edit.editing)
    }

    @Test fun slowOrFarSecondTapDoesNotDim() {
        start()
        on(dim = true)
        val (x, y) = emptySpot
        doubleTap(x, y, gap = 400)
        assertFalse(home.dimShown())
        val s = t
        tap(x, y, s)
        tap(x + 60f * dp, y, s + 150)
        t = s + 2000
        assertFalse(home.dimShown())
    }

    @Test fun doubleTapOnCardDoesNotDim() {
        start()
        on(dim = true)
        val (x, y) = centre(seeded.cards[0])
        doubleTap(x, y)
        assertFalse(home.dimShown())
    }

    @Test fun dimClearedOnStopAndHome() {
        start()
        on(dim = true)
        val (x, y) = emptySpot
        doubleTap(x, y)
        assertTrue(home.dimShown())
        ctl.pause().stop()
        assertEquals(View.GONE, dim.visibility)
        ctl.restart().start().resume()
        doubleTap(x, y)
        assertTrue(home.dimShown())
        ctl.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        TestSupport.idleMain()
        assertEquals(View.GONE, dim.visibility)
        doubleTap(x, y)
        assertTrue(home.dimShown())
        edit.enter()
        assertEquals(View.GONE, dim.visibility)
    }
}
