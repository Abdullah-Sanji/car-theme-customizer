package app.songhome.launcher.ui.cards

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.NumberPicker
import android.widget.TextView
import app.songhome.launcher.R
import app.songhome.launcher.timer.TimerBeep
import app.songhome.launcher.timer.TimerState
import app.songhome.launcher.timer.Timers
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.fitTextSize
import app.songhome.launcher.ui.ripple
import app.songhome.launcher.ui.roundRect
import app.songhome.launcher.util.Lang

/**
 * A countdown timer. Idle: 15 / 30 / 60 min and Custom. Running: the time left (rounded up to whole seconds) with "+5 min"
 * and "Stop". Done: "Done" / "Tap to clear". The end time lives in [Timers] (prefs), so it survives a rotation or a restart.
 *
 * The one-second ticker runs only while the card is attached and visible (and its window not hidden) and a timer is running. A timer that
 * ends under the ticker while Home is in front ([isForeground]) flashes the card for 30 s (accent at 60 %, 500 ms), beeps once
 * if [beepOn] and calls [onDone]. Anything that ended while the card was not ticking is just shown as Done: no flash, no
 * sound. No alarm, service or notification is ever involved.
 */
@SuppressLint("ViewConstructor")
class TimerCardView(
    ctx: Context,
    private val cardId: String,
    private val timers: Timers,
    private val clock: () -> Long,
    private val isForeground: () -> Boolean,
    private val beepOn: () -> Boolean,
    private val onDone: () -> Unit,
) : CardView(ctx) {
    private val handler = Handler(Looper.getMainLooper())
    private var shown: TimerState = TimerState.Idle
    private var flash = false
    private var flashSteps = 0
    private var dialog: AlertDialog? = null
    private var tickArmed = false

    private val flashView = View(ctx).apply {
        background = roundRect((Palette.accent and 0x00FFFFFF) or FLASH_ALPHA, Style.cornerPx(ctx))
        visibility = View.INVISIBLE
        isClickable = false
    }

    private fun button(label: String, onClick: () -> Unit) = TextView(context).apply {
        text = label
        typeface = Style.typeface(Typeface.DEFAULT_BOLD)
        gravity = Gravity.CENTER
        maxLines = 1
        setTextColor(Palette.textPrimary)
        background = ripple(context.dp(16f), roundRect(Palette.placeholder, context.dp(16f)))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private val presets = listOf(15, 30, 60).map { m -> button(Lang.digits(context, context.getString(R.string.dur_min, m))) { startMinutes(m) } }
    private val custom = button(context.getString(R.string.timer_custom)) { showCustom() }
    private val chips = presets + custom
    private val plus = button(Lang.digits(context, context.getString(R.string.timer_plus_min, 5))) { timers.addFive(cardId, clock()); evaluate(live = false) }
    private val stop = button(context.getString(R.string.timer_stop)) { timers.clear(cardId); stopFlash(); evaluate(live = false) }

    private val timeView = TextView(ctx).apply {
        typeface = Style.typeface(Typeface.DEFAULT_BOLD)
        gravity = Gravity.CENTER
        maxLines = 1
        includeFontPadding = false
        setTextColor(Palette.textPrimary)
        textDirection = View.TEXT_DIRECTION_LTR
    }
    private val hint = TextView(ctx).apply {
        text = context.getString(R.string.timer_tap_clear)
        typeface = Style.typeface(typeface)
        gravity = Gravity.CENTER
        maxLines = 1
        setTextColor(Palette.textSecondary)
    }

    private val tick = Runnable { evaluate(live = true) }
    private val flasher = Runnable { flashStep() }

    init {
        addView(flashView)
        for (v in chips) addView(v)
        addView(timeView)
        addView(plus)
        addView(stop)
        addView(hint)
        evaluate(live = false)
    }

    fun stateForTest(): TimerState = shown

    /** The card is flashing for a timer that just ended. */
    fun flashing(): Boolean = flash

    fun customDialogOrNull(): AlertDialog? = dialog

    /** The one-second ticker is scheduled (tests). */
    fun tickerArmedForTest(): Boolean = tickArmed

    /** Prefs finished loading, or the timer was changed from outside: show what is stored now (never flashes or beeps). */
    fun refresh() = evaluate(live = false)

    private fun startMinutes(m: Int) {
        timers.start(cardId, m, clock())
        evaluate(live = false)
    }

    private fun showCustom() {
        if (dialog != null) return
        val picker = NumberPicker(context).apply {
            minValue = Timers.MIN_MINUTES
            maxValue = Timers.MAX_MINUTES
            value = 15
            wrapSelectorWheel = false
        }
        val body = android.widget.FrameLayout(context).apply {
            setPadding(context.dpi(24), context.dpi(16), context.dpi(24), 0)
            addView(picker, android.widget.FrameLayout.LayoutParams(context.dpi(160), android.view.ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        }
        val d = try {
            AlertDialog.Builder(context, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(context.getString(R.string.timer_dialog_title))
                .setView(body)
                .setPositiveButton(context.getString(R.string.timer_dialog_start)) { _, _ ->
                    picker.clearFocus() // commits a typed value
                    startMinutes(picker.value)
                }
                .setNegativeButton(context.getString(R.string.btn_cancel), null)
                .create()
        } catch (e: RuntimeException) {
            return
        }
        d.setOnShowListener {
            for (which in intArrayOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE)) {
                d.getButton(which)?.apply {
                    isAllCaps = false
                    minHeight = context.dpi(64)
                    minWidth = context.dpi(120)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                }
            }
        }
        d.setOnDismissListener { if (dialog === d) dialog = null }
        dialog = d
        try { d.show() } catch (e: RuntimeException) { dialog = null }
    }

    /** False from the moment the window reports it is hidden (Home stopped) until it reports visible again. */
    private var windowShown = true

    private fun active() = isAttachedToWindow && visibility == View.VISIBLE && windowShown

    /**
     * Reads the stored state, shows it and schedules the next tick. [live] is true only from the ticker: a running timer
     * seen ending then is a real end in front of the driver.
     */
    private fun evaluate(live: Boolean) {
        handler.removeCallbacks(tick)
        tickArmed = false
        val s = timers.state(cardId, clock())
        val ended = live && shown is TimerState.Running && s is TimerState.Done
        shown = s
        render(s)
        if (ended && isForeground()) {
            startFlash()
            if (beepOn()) TimerBeep.play()
            onDone()
        }
        if (s !is TimerState.Done && flash) stopFlash()
        if (s is TimerState.Running && active()) {
            handler.postDelayed(tick, minOf(TICK_MS, maxOf(1L, s.remainingMs)))
            tickArmed = true
        }
    }

    private fun render(s: TimerState) {
        val idle = s is TimerState.Idle
        for (c in chips) c.visibility = if (idle) View.VISIBLE else View.GONE
        timeView.visibility = if (idle) View.GONE else View.VISIBLE
        plus.visibility = if (s is TimerState.Running) View.VISIBLE else View.GONE
        stop.visibility = plus.visibility
        hint.visibility = if (s is TimerState.Done) View.VISIBLE else View.GONE
        timeView.text = when (s) {
            is TimerState.Running -> Lang.digits(context, format(s.remainingMs))
            TimerState.Done -> context.getString(R.string.timer_done)
            TimerState.Idle -> ""
        }
        setOnClickListener(if (s is TimerState.Done) View.OnClickListener { timers.clear(cardId); stopFlash(); evaluate(live = false) } else null)
        isClickable = s is TimerState.Done
        requestLayout()
    }

    // ---- flash --------------------------------------------------------------------------------

    private fun startFlash() {
        flash = true
        flashSteps = 0
        flashView.visibility = View.VISIBLE
        handler.removeCallbacks(flasher)
        handler.postDelayed(flasher, FLASH_MS)
    }

    private fun flashStep() {
        if (!flash) return
        flashSteps++
        if (flashSteps >= FLASH_STEPS) { stopFlash(); return }
        flashView.visibility = if (flashSteps % 2 == 0) View.VISIBLE else View.INVISIBLE
        handler.postDelayed(flasher, FLASH_MS)
    }

    private fun stopFlash() {
        flash = false
        handler.removeCallbacks(flasher)
        flashView.visibility = View.INVISIBLE
    }

    // ---- lifecycle ----------------------------------------------------------------------------

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        evaluate(live = false)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(tick)
        tickArmed = false
        stopFlash()
        dialog?.let { try { it.dismiss() } catch (e: RuntimeException) { } }
        dialog = null
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (changedView === this) pauseOrResume()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        windowShown = visibility == View.VISIBLE
        pauseOrResume()
    }

    private fun pauseOrResume() {
        if (active()) evaluate(live = false)
        else {
            handler.removeCallbacks(tick)
            tickArmed = false
            if (flash) stopFlash()
        }
    }

    // ---- layout -------------------------------------------------------------------------------

    override fun measureContent(w: Int, h: Int) {
        flashView.measureExactly(w + 2 * pad, h + 2 * pad)
        val gap = context.dpi(8)
        when (shown) {
            TimerState.Idle -> {
                val cw = (w - gap) / 2
                val ch = (h - gap) / 2
                val longest = custom.text
                val size = minOf(fitTextSize(custom.paint, longest, Style.sp(context, 22f), cw - context.dpi(12)), ch * 0.4f)
                for (c in chips) {
                    c.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
                    c.measureExactly(cw, ch)
                }
            }
            else -> {
                val btnH = (h * 0.34f).toInt().coerceIn(minOf(context.dpi(48), h / 2), context.dpi(72))
                val running = shown is TimerState.Running
                val timeH = if (running) h - btnH - gap else (h * 0.62f).toInt()
                val tsize = minOf(Style.sp(context, 64f), timeH / 1.2f)
                timeView.setTextSize(TypedValue.COMPLEX_UNIT_PX, fitTextSize(timeView.paint, timeView.text.ifEmpty { "0:00" }, tsize, w))
                timeView.measureExactly(w, timeH)
                if (running) {
                    val bw = (w - gap) / 2
                    val bsize = minOf(Style.sp(context, 20f), btnH * 0.4f)
                    for (b in listOf(plus, stop)) { b.setTextSize(TypedValue.COMPLEX_UNIT_PX, bsize); b.measureExactly(bw, btnH) }
                } else {
                    val hh = h - timeH
                    hint.setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(Style.sp(context, 20f), hh / 1.3f))
                    hint.measureExactly(w, hh)
                }
            }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        flashView.layout(0, 0, r - l, b - t)
        val gap = context.dpi(8)
        when (shown) {
            TimerState.Idle -> {
                val cw = chips[0].measuredWidth
                val ch = chips[0].measuredHeight
                chips[0].place(pad, pad)
                chips[1].place(pad + cw + gap, pad)
                chips[2].place(pad, pad + ch + gap)
                chips[3].place(pad + cw + gap, pad + ch + gap)
            }
            else -> {
                timeView.place(pad, pad)
                if (shown is TimerState.Running) {
                    val y = pad + timeView.measuredHeight + gap
                    plus.place(pad, y)
                    stop.place(pad + plus.measuredWidth + gap, y)
                } else {
                    hint.place(pad, pad + timeView.measuredHeight)
                }
            }
        }
    }

    companion object {
        private const val TICK_MS = 1_000L
        private const val FLASH_MS = 500L
        private const val FLASH_STEPS = 60 // 30 s
        private const val FLASH_ALPHA = 0x99 shl 24 // 60 %

        /** m:ss, or h:mm:ss from an hour up; the time left is rounded up to a whole second. */
        fun format(remainingMs: Long): String {
            val total = (maxOf(0L, remainingMs) + 999) / 1000
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return if (h > 0) "%d:%02d:%02d".format(java.util.Locale.ROOT, h, m, s) else "%d:%02d".format(java.util.Locale.ROOT, m, s)
        }
    }
}
