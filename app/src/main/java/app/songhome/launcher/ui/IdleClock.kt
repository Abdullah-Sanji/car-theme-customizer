package app.songhome.launcher.ui

import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import app.songhome.launcher.util.Lang
import java.util.Date

/**
 * The idle clock: an opaque black overlay with a dim clock, shown inside Home after [minutes] without a touch. UI only: it
 * touches no brightness, no system setting, no window flag, and it is never drawn over another app (it lives in Home's own
 * window). It arms only while [canArm] (Home resumed, focused, not editing, no popup), shows [hideUnder] as INVISIBLE meanwhile,
 * and any touch or key removes it and is swallowed ([consume]): the touch that wakes it does nothing else. The time and the
 * text position (a different spot each minute, within 24 dp, against burn-in) change on the minute.
 *
 * [clock] is a monotonic millisecond clock for the idle time; [wall] is the time of day shown.
 */
class IdleClock(
    private val root: View,
    private val hideUnder: List<View>,
    private val minutes: () -> Int,
    private val canArm: () -> Boolean,
    private val clock: () -> Long,
) {
    var wall: () -> Long = System::currentTimeMillis

    private val handler = Handler(Looper.getMainLooper())
    private var armed = false
    private var last = 0L
    private var waking = false
    private var saved: List<Int> = emptyList()

    var showing = false
        private set

    private val check = Runnable { onCheck() }
    private val minuteTick = Runnable { updateText(); scheduleMinute() }

    private val text: View? get() = root.findViewById(app.songhome.launcher.R.id.idle_text)

    /** A touch or key just happened somewhere in Home: the idle time starts again. */
    fun poke() {
        last = clock()
        if (!armed && !showing) arm()
    }

    /** Starts counting idle time, if the clock is on and Home is in a state to show it. */
    fun arm() {
        if (showing) return
        if (minutes() <= 0 || !canArm()) { disarm(); return }
        if (armed) return
        armed = true
        last = clock()
        handler.removeCallbacks(check)
        handler.postDelayed(check, minutes() * 60_000L)
    }

    /** Stops counting and takes the clock away at once (Home paused, lost focus, entered edit mode…). */
    fun disarm() {
        armed = false
        handler.removeCallbacks(check)
        hide()
    }

    /** Takes the clock away (a touch, HOME, a timer ending) and starts counting again. */
    fun wake() {
        if (!showing) return
        hide()
        armed = false
        arm()
    }

    /** True while the clock is up and for the rest of the gesture that woke it: Home must not see those events. */
    fun consume(ev: MotionEvent): Boolean {
        val end = ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL
        if (showing) {
            waking = !end
            wake()
            return true
        }
        if (waking) {
            if (end) waking = false
            return true
        }
        return false
    }

    private fun onCheck() {
        if (!armed || showing) return
        val limit = minutes() * 60_000L
        if (limit <= 0) { disarm(); return }
        if (!canArm()) { // a popup or edit mode in the way: count again from now
            last = clock()
            handler.postDelayed(check, limit)
            return
        }
        val left = last + limit - clock()
        if (left > 0) handler.postDelayed(check, left) else show()
    }

    private fun show() {
        showing = true
        armed = false
        saved = hideUnder.map { it.visibility }
        for (v in hideUnder) v.visibility = View.INVISIBLE
        updateText()
        root.animate().cancel()
        root.alpha = 0f
        root.visibility = View.VISIBLE
        root.animate().alpha(1f).setDuration(FADE_MS).start()
        scheduleMinute()
    }

    private fun hide() {
        if (!showing) return
        showing = false
        handler.removeCallbacks(minuteTick)
        root.animate().cancel()
        root.alpha = 1f
        root.visibility = View.GONE
        hideUnder.forEachIndexed { i, v -> v.visibility = saved.getOrElse(i) { View.VISIBLE } }
    }

    private fun scheduleMinute() {
        handler.removeCallbacks(minuteTick)
        val w = wall()
        handler.postDelayed(minuteTick, MINUTE_MS - Math.floorMod(w, MINUTE_MS) + 50)
    }

    private fun updateText() {
        val ctx = root.context
        val now = wall()
        val at = Date(now)
        root.findViewById<TextView>(app.songhome.launcher.R.id.idle_time)?.apply {
            ltrText() // 12:05, never 05:12, in every language
            text = Lang.digits(ctx, DateFormat.getTimeFormat(ctx).format(at))
        }
        root.findViewById<TextView>(app.songhome.launcher.R.id.idle_date)?.text = Lang.digits(ctx, DateFormat.getLongDateFormat(ctx).format(at))
        val (dx, dy) = SHIFTS[Math.floorMod(now / MINUTE_MS, SHIFTS.size.toLong()).toInt()]
        text?.let { it.translationX = ctx.dp(dx.toFloat()); it.translationY = ctx.dp(dy.toFloat()) }
    }

    companion object {
        const val FADE_MS = 1_000L
        private const val MINUTE_MS = 60_000L

        /** Where the text sits in each minute, in dp from the centre; never more than 24 either way. */
        private val SHIFTS = listOf(
            0 to 0, 24 to -24, -24 to -12, 12 to 24, -24 to 24, 24 to 12, -12 to -24, 24 to 24, -24 to 0, 0 to -24,
        )
    }
}
