package app.songhome.launcher.ui.cards

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.TextView
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.fitTextSize
import app.songhome.launcher.ui.sp
import java.util.Calendar
import java.util.Locale

/** Time (system 12/24 h) and date. Ticks on ACTION_TIME_TICK while attached. */
@SuppressLint("ViewConstructor")
class ClockCardView(ctx: Context, private val now: () -> Long = System::currentTimeMillis) : CardView(ctx) {

    val timeView = TextView(ctx).apply {
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        setTextColor(Palette.textPrimary)
        includeFontPadding = false
        maxLines = 1
        gravity = Gravity.START
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    val dateView = TextView(ctx).apply {
        setTextColor(Palette.textSecondary)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private val timeMaxPx = ctx.sp(96f)
    private val dateMaxPx = ctx.sp(24f)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = update()
    }

    init {
        addView(timeView)
        addView(dateView)
        update()
    }

    fun update() {
        val cal = Calendar.getInstance().apply { timeInMillis = now() }
        val t = if (DateFormat.is24HourFormat(context)) {
            SpannableString(DateFormat.format("HH:mm", cal).toString())
        } else {
            val main = DateFormat.format("h:mm", cal).toString()
            val ampm = DateFormat.format("a", cal).toString()
            SpannableString("$main $ampm").apply {
                setSpan(RelativeSizeSpan(0.3f), main.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        if (timeView.text.toString() != t.toString()) timeView.text = t
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM")
        val d = DateFormat.format(pattern, cal).toString()
        if (dateView.text.toString() != d) dateView.text = d
    }

    // Export flags don't exist on API 29; these are protected system broadcasts.
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        update()
    }

    override fun onDetachedFromWindow() {
        try { context.unregisterReceiver(receiver) } catch (e: IllegalArgumentException) { }
        super.onDetachedFromWindow()
    }

    override fun measureContent(w: Int, h: Int) {
        val dateSize = minOf(dateMaxPx, h * 0.14f)
        dateView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dateSize)
        dateView.measureWrap(w)
        // The time gets what is left, up to 96 sp, and never wider than the card.
        val byHeight = (h - dateView.measuredHeight) / 1.25f
        val size = fitTextSize(timeView.paint, timeView.text, minOf(timeMaxPx, byHeight), w)
        timeView.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        timeView.measureWrap(w)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val contentH = (b - t) - 2 * pad
        val block = timeView.measuredHeight + dateView.measuredHeight
        val top = pad + maxOf(0, (contentH - block) / 2)
        timeView.place(pad, top)
        dateView.place(pad, top + timeView.measuredHeight)
    }
}
