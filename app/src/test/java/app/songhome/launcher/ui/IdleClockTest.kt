package app.songhome.launcher.ui

import android.app.Application
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Background
import app.songhome.launcher.HomeActivity
import app.songhome.launcher.R
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.safety.GuardService
import app.songhome.launcher.safety.Heartbeat
import app.songhome.launcher.safety.Verdict
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.timer.Timers
import app.songhome.launcher.ui.cards.TimerCardView
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IdleClockTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var c: ActivityController<HomeActivity>
    private val defaultLoader = HomeActivity.layoutLoader

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        HomeActivity.resetForTest()
        HomeActivity.clock = { wall }
        HomeActivity.verdictProvider = { Verdict.NORMAL }
        HomeActivity.background = { Thread(it).apply { start(); join() } }
        TestSupport.installApp(app, "com.waze", "com.waze.Main", "Waze")
    }

    @After fun tearDown() {
        HomeActivity.layoutLoader = defaultLoader
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        TestSupport.reset()
    }

    private fun home(minutes: Int = 1, layout: HomeLayout? = null, prefs: (Prefs) -> Unit = {}): HomeActivity {
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            Prefs.load(app).also { it.firstRunDone = true; it.idleMinutes = minutes; prefs(it) }
        }
        Prefs.resetForTest()
        if (layout != null) HomeActivity.layoutLoader = { _, _ -> layout }
        c = TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).create().start().resume().visible())
        c.windowFocusChanged(true)
        settle()
        return c.get()
    }

    private fun settle() { TestSupport.idleMain(); TestSupport.idleMain() }

    private var wall = 1_766_300_000_000L

    private fun advance(ms: Long) {
        wall += ms
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    }

    private val a get() = c.get()
    private fun clock() = a.findViewById<View>(R.id.idle_clock)
    private fun dock() = a.findViewById<View>(R.id.dock)
    private fun pager() = a.findViewById<View>(R.id.home_pager)

    private fun touch(action: Int, x: Float = 100f, y: Float = 100f): Boolean {
        val t = SystemClock.uptimeMillis()
        val ev = MotionEvent.obtain(t, t, action, x, y, 0)
        return try { a.dispatchTouchEvent(ev) } finally { ev.recycle() }
    }

    private fun texts(v: View): List<TextView> =
        if (v is TextView) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    @Test fun showsAfterIdleMinutes() {
        home(1)
        assertEquals(View.GONE, clock().visibility)
        advance(59_000)
        assertEquals(View.GONE, clock().visibility)
        advance(2_000)
        assertEquals(View.VISIBLE, clock().visibility)
        assertEquals(View.INVISIBLE, pager().visibility)
        assertEquals(View.INVISIBLE, dock().visibility)
        assertTrue(a.idleShowing)
    }

    @Test fun clockLooksAsSpecified() {
        home(1)
        advance(61_000)
        val all = texts(clock())
        val time = all.first { it.textSize >= 150f * app.resources.displayMetrics.scaledDensity }
        assertEquals(0xFF5A5A5A.toInt(), time.currentTextColor)
        val date = all.first { it !== time && it.text.isNotEmpty() }
        assertEquals(0xFF3A3A3A.toInt(), date.currentTextColor)
        assertEquals(0xFF000000.toInt(), (clock().background as android.graphics.drawable.ColorDrawable).color)
    }

    @Test fun offByDefault() {
        home(0)
        advance(31 * 60_000L)
        assertEquals(View.GONE, clock().visibility)
        assertEquals(View.VISIBLE, dock().visibility)
    }

    @Test fun touchResetsTimer() {
        home(1)
        advance(50_000)
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_UP)
        advance(11_000) // 61 s after start
        assertEquals(View.GONE, clock().visibility)
        advance(50_000) // 111 s
        assertEquals(View.VISIBLE, clock().visibility)
    }

    @Test fun wakingTouchIsConsumed() {
        home(1)
        advance(61_000)
        assertEquals(View.VISIBLE, clock().visibility)
        shadowOf(app).clearNextStartedActivities()
        assertTrue(touch(MotionEvent.ACTION_DOWN, 200f, 600f))
        assertEquals(View.GONE, clock().visibility)
        assertEquals(View.VISIBLE, dock().visibility)
        assertEquals(View.VISIBLE, pager().visibility)
        assertTrue("the rest of the waking gesture is consumed too", touch(MotionEvent.ACTION_MOVE, 210f, 600f))
        assertTrue(touch(MotionEvent.ACTION_UP, 210f, 600f))
        assertNull(shadowOf(app).nextStartedActivity)
        // the next gesture is delivered as usual
        assertFalse(a.idleShowing)
        touch(MotionEvent.ACTION_DOWN, 5f, 5f)
        touch(MotionEvent.ACTION_UP, 5f, 5f)
        assertFalse(a.idleShowing)
    }

    @Test fun keyWakesAndIsConsumed() {
        home(1)
        advance(61_000)
        val ev = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(a.dispatchKeyEvent(ev))
        assertEquals(View.GONE, clock().visibility)
    }

    @Test fun idleNeverArmsWhenPausedOrUnfocused() {
        home(1)
        c.pause()
        advance(5 * 60_000L)
        assertEquals(View.GONE, clock().visibility)
        c.resume()
        c.windowFocusChanged(true)
        advance(30_000)
        c.windowFocusChanged(false)
        advance(5 * 60_000L)
        assertEquals(View.GONE, clock().visibility)
        c.windowFocusChanged(true)
        advance(61_000)
        assertEquals(View.VISIBLE, clock().visibility)
    }

    @Test fun pauseWhileShowingRemovesTheClock() {
        home(1)
        advance(61_000)
        c.pause()
        assertEquals(View.GONE, clock().visibility)
        assertEquals(View.VISIBLE, dock().visibility)
    }

    @Test fun noIdleInEditMode() {
        home(1)
        a.editController!!.enter()
        assertTrue(a.editController!!.editing)
        advance(5 * 60_000L)
        assertEquals(View.GONE, clock().visibility)
        a.editController!!.exit()
        advance(61_000)
        assertEquals(View.VISIBLE, clock().visibility)
    }

    @Test fun noIdleWithPopup() {
        home(1) { it.cardQuickOptions = true }
        val card = a.findViewById<CardGridView>(R.id.card_area).viewFor("clock")!!
        val loc = IntArray(2); card.getLocationInWindow(loc)
        touch(MotionEvent.ACTION_DOWN, loc[0] + card.width / 2f, loc[1] + card.height / 2f)
        advance(800)
        assertNotNull(a.editController!!.quickMenu)
        advance(5 * 60_000L)
        assertEquals(View.GONE, clock().visibility)
        a.editController!!.quickMenu!!.dismiss()
        c.windowFocusChanged(true)
        advance(61_000)
        assertEquals(View.VISIBLE, clock().visibility)
    }

    @Test fun homeIntentWakes() {
        home(1)
        advance(61_000)
        c.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        assertEquals(View.GONE, clock().visibility)
        assertEquals(View.VISIBLE, dock().visibility)
        advance(61_000)
        assertEquals("arms again after waking", View.VISIBLE, clock().visibility)
    }

    @Test fun timerDoneWakes() {
        val layout = HomeLayout(listOf(Card("timer1", CardType.TIMER, 0, 0, 2, 2)), emptyList())
        home(1, layout)
        val timer = a.findViewById<CardGridView>(R.id.card_area).viewFor("timer1") as TimerCardView
        advance(61_000)
        assertEquals(View.VISIBLE, clock().visibility)
        // a timer that ends while the clock is up wakes it
        Timers { Prefs.get(app) }.start("timer1", 1, wall)
        timer.refresh()
        advance(61_000)
        assertEquals(View.GONE, clock().visibility)
    }

    @Test fun timerEndingAtTheIdleMomentCountsAsActivity() {
        val layout = HomeLayout(listOf(Card("timer1", CardType.TIMER, 0, 0, 2, 2)), emptyList())
        home(1, layout)
        val timer = a.findViewById<CardGridView>(R.id.card_area).viewFor("timer1") as TimerCardView
        Timers { Prefs.get(app) }.start("timer1", 1, wall)
        timer.refresh()
        advance(61_000)
        assertEquals(View.GONE, clock().visibility)
        advance(60_000)
        assertEquals(View.VISIBLE, clock().visibility)
    }

    @Test fun noBrightnessOrSystemWrites() {
        home(1)
        val before = a.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        advance(61_000)
        assertEquals(View.VISIBLE, clock().visibility)
        val attrs = a.window.attributes
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, attrs.screenBrightness, 0f)
        assertEquals(before, attrs.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        assertEquals(0, attrs.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        touch(MotionEvent.ACTION_DOWN); touch(MotionEvent.ACTION_UP)
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, a.window.attributes.screenBrightness, 0f)
        assertEquals(before, a.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Test fun heartbeatContinuesWhileIdle() {
        val thread = HandlerThread("fake-guard").apply { start() }
        var beats = 0
        val guard = Messenger(object : Handler(thread.looper) {
            override fun handleMessage(msg: Message) { if (msg.what == GuardService.MSG_HEARTBEAT) beats++ }
        })
        val hb = Heartbeat(Looper.getMainLooper())
        try {
            home(1)
            hb.start(guard.binder)
            advance(10_000)
            shadowOf(thread.looper).idle()
            val awake = beats
            assertTrue("beats while awake: $awake", awake >= 9)
            advance(60_000) // the clock shows meanwhile
            assertEquals(View.VISIBLE, clock().visibility)
            shadowOf(thread.looper).idle()
            beats = 0
            advance(10_000)
            shadowOf(thread.looper).idle()
            assertTrue("beats while idle: $beats vs $awake", Math.abs(awake - beats) <= 1 && beats >= 9)
        } finally { hb.stop(); thread.quit() }
    }

    @Test fun textShiftsEachMinute() {
        home(1)
        advance(61_000)
        val text = a.findViewById<View>(R.id.idle_text)
        val dp = app.resources.displayMetrics.density
        val seen = HashSet<Pair<Float, Float>>()
        repeat(6) {
            assertTrue(Math.abs(text.translationX) <= 24 * dp + 0.5f)
            assertTrue(Math.abs(text.translationY) <= 24 * dp + 0.5f)
            seen.add(text.translationX to text.translationY)
            advance(60_000)
        }
        assertTrue("moved: $seen", seen.size >= 3)
        // consecutive minutes never land on the same spot
        val a1 = text.translationX to text.translationY
        advance(60_000)
        assertNotEquals(a1, text.translationX to text.translationY)
    }

    @Test fun clockTextShowsTimeAndDate() {
        home(1)
        advance(61_000)
        val all = texts(clock()).map { it.text.toString() }.filter { it.isNotEmpty() }
        assertEquals(all.toString(), 2, all.size)
        assertTrue(all[0].matches(Regex("\\d{1,2}:\\d{2}( ?[AaPp][Mm])?")))
    }

    @Test fun defaultBehaviourIsV06() {
        home(0)
        assertEquals(View.GONE, clock().visibility)
        assertFalse(a.idleShowing)
    }
}
