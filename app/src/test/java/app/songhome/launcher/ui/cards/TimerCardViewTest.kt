package app.songhome.launcher.ui.cards

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.NumberPicker
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.timer.TimerBeep
import app.songhome.launcher.timer.TimerState
import app.songhome.launcher.timer.Timers
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class TimerCardViewTest {
    private lateinit var activity: Activity
    private lateinit var prefs: Prefs
    private lateinit var timers: Timers
    private var now = 1_000_000_000L
    private var foreground = true
    private var beepOn = true
    private var beeps = 0
    private var dones = 0
    private val savedExecutor = TimerBeep.executor

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    @Before fun setUp() {
        TestSupport.reset()
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit() }
        prefs = io { Prefs.load(app) }
        timers = Timers { prefs }
        activity = TestSupport.setUp(Activity::class.java).get()
        TimerBeep.executor = Executor { it.run() }
        TimerBeep.player = { beeps++ }
    }

    @After fun tearDown() {
        TimerBeep.executor = savedExecutor
        TimerBeep.resetForTest()
        TestSupport.reset()
    }

    private fun attached(w: Int = 400, h: Int = 400): TimerCardView {
        val v = TimerCardView(activity, "t1", timers, { now }, { foreground }, { beepOn }) { dones++ }
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
        TestSupport.idleMain()
        return v
    }

    private fun texts(v: View): List<TextView> =
        if (v is TextView && v.visibility == View.VISIBLE) listOf(v)
        else if (v is ViewGroup && v.visibility == View.VISIBLE) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    private fun shown(v: View) = texts(v).map { it.text.toString() }
    private fun tv(v: View, label: String) = texts(v).first { it.text.toString() == label }

    private fun advance(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(1_000L, left)
            now += step
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step))
            left -= step
        }
    }

    @Test fun idleShowsPresets() {
        val v = attached()
        assertEquals(setOf("15 min", "30 min", "60 min", "Custom"), shown(v).toSet())
        assertEquals(TimerState.Idle, v.stateForTest())
    }

    @Test fun chipsAreBigTargets() {
        val v = attached()
        for (c in texts(v)) {
            assertTrue("${c.text} width ${c.width}", c.width >= activity.resources.displayMetrics.density * 48)
            assertTrue("${c.text} height ${c.height}", c.height >= activity.resources.displayMetrics.density * 48)
        }
    }

    @Test fun presetStarts() {
        val v = attached()
        tv(v, "30 min").performClick()
        assertEquals(TimerState.Running(30 * 60_000L), v.stateForTest())
        assertTrue(shown(v).contains("30:00"))
        assertTrue(shown(v).containsAll(listOf("+5 min", "Stop")))
        assertFalse(shown(v).contains("15 min"))
    }

    @Test fun formatOverAnHour() {
        val v = attached()
        tv(v, "60 min").performClick()
        assertTrue(shown(v).contains("1:00:00"))
        tv(v, "+5 min").performClick()
        assertTrue(shown(v).toString(), shown(v).contains("1:05:00"))
    }

    @Test fun roundsUpSeconds() {
        val v = attached()
        tv(v, "15 min").performClick()
        advance(15 * 60_000L - 59_001L)
        assertTrue(shown(v).toString(), shown(v).contains("1:00"))
    }

    @Test fun countsDownEachSecond() {
        val v = attached()
        tv(v, "15 min").performClick()
        advance(3_000)
        assertTrue(shown(v).contains("14:57"))
    }

    @Test fun customDialogStartsMinutes() {
        val v = attached()
        tv(v, "Custom").performClick()
        val d = v.customDialogOrNull()!!
        assertTrue(d.isShowing)
        val picker = findPicker(d.window!!.decorView)!!
        assertEquals(1, picker.minValue)
        assertEquals(180, picker.maxValue)
        picker.value = 45
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick()
        TestSupport.idleMain()
        assertNull(v.customDialogOrNull())
        assertEquals(TimerState.Running(45 * 60_000L), v.stateForTest())
        assertTrue(shown(v).contains("45:00"))
    }

    @Test fun customDialogCancelStartsNothing() {
        val v = attached()
        tv(v, "Custom").performClick()
        v.customDialogOrNull()!!.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick()
        assertEquals(TimerState.Idle, v.stateForTest())
    }

    @Test fun customDialogDismissedOnDetach() {
        val v = attached()
        tv(v, "Custom").performClick()
        val d = v.customDialogOrNull()!!
        (v.parent as ViewGroup).removeView(v)
        assertFalse(d.isShowing)
    }

    private fun findPicker(v: View): NumberPicker? =
        if (v is NumberPicker) v else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { findPicker(v.getChildAt(it)) } else null

    @Test fun liveEndFlashesAndBeepsOnce() {
        val v = attached()
        tv(v, "15 min").performClick()
        advance(15 * 60_000L - 1_000)
        assertFalse(v.flashing())
        advance(1_000)
        assertEquals(TimerState.Done, v.stateForTest())
        assertTrue(v.flashing())
        assertEquals(1, beeps)
        assertEquals(1, dones)
        assertTrue(shown(v).containsAll(listOf("Done", "Tap to clear")))
        advance(10_000)
        assertEquals(1, beeps)
        assertTrue(v.flashing())
        advance(21_000)
        assertFalse(v.flashing())
        assertEquals(1, beeps)
        assertEquals(1, dones)
        assertEquals(TimerState.Done, v.stateForTest())
    }

    @Test fun noBeepWhenNotForeground() {
        val v = attached()
        tv(v, "15 min").performClick()
        advance(15 * 60_000L - 2_000)
        foreground = false
        advance(3_000)
        assertEquals(TimerState.Done, v.stateForTest())
        assertFalse(v.flashing())
        assertEquals(0, beeps)
        assertEquals(0, dones)
        assertTrue(shown(v).contains("Done"))
    }

    @Test fun beepOffSetting() {
        beepOn = false
        val v = attached()
        tv(v, "15 min").performClick()
        advance(15 * 60_000L)
        assertTrue(v.flashing())
        assertEquals(0, beeps)
    }

    @Test fun endWhileAwayShowsDoneWithoutBeep() {
        timers.start("t1", 15, now)
        now += 20 * 60_000L
        val v = attached()
        assertEquals(TimerState.Done, v.stateForTest())
        assertTrue(shown(v).containsAll(listOf("Done", "Tap to clear")))
        assertFalse(v.flashing())
        advance(5_000)
        assertEquals(0, beeps)
        assertEquals(0, dones)
    }

    @Test fun tapClearsDone() {
        timers.start("t1", 15, now)
        now += 20 * 60_000L
        val v = attached()
        v.performClick()
        assertEquals(TimerState.Idle, v.stateForTest())
        assertTrue(shown(v).contains("15 min"))
    }

    @Test fun stopClears() {
        val v = attached()
        tv(v, "15 min").performClick()
        tv(v, "Stop").performClick()
        assertEquals(TimerState.Idle, v.stateForTest())
        assertEquals(TimerState.Idle, timers.state("t1", now))
        assertTrue(shown(v).contains("30 min"))
    }

    @Test fun runningTimerSurvivesANewView() {
        val v = attached()
        tv(v, "15 min").performClick()
        advance(60_000)
        val again = attached()
        assertEquals(TimerState.Running(14 * 60_000L), again.stateForTest())
        assertTrue(shown(again).contains("14:00"))
    }

    @Test fun tickerOnlyWhileShownAndRunning() {
        val v = attached()
        assertFalse("idle: no ticker", v.tickerArmedForTest())
        tv(v, "15 min").performClick()
        assertTrue(v.tickerArmedForTest())
        v.visibility = View.INVISIBLE
        TestSupport.idleMain()
        assertFalse(v.tickerArmedForTest())
        v.visibility = View.VISIBLE
        TestSupport.idleMain()
        assertTrue(v.tickerArmedForTest())
        (v.parent as ViewGroup).removeView(v)
        assertFalse(v.tickerArmedForTest())
    }

    @Test fun tickerStopsAfterDoneAndFlash() {
        val v = attached()
        tv(v, "15 min").performClick()
        advance(15 * 60_000L)
        advance(31_000)
        assertFalse(v.tickerArmedForTest())
        assertFalse(v.flashing())
    }
}
