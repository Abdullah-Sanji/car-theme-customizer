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
import app.songhome.launcher.islamic.Hijri
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.fitTextSize
import java.time.Instant
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale

/** Whether the clock shows the Hijri date, and how many days it is shifted (-1..1). */
data class HijriSetting(val show: Boolean = true, val adjust: Int = 0)

/** Time (system 12/24 h), date and (optionally) the Hijri date. Ticks on ACTION_TIME_TICK while attached. */
@SuppressLint("ViewConstructor")
class ClockCardView(
    ctx: Context,
    private val now: () -> Long = System::currentTimeMillis,
    hijri: HijriSetting = HijriSetting(),
) : CardView(ctx) {
    private var hijriSetting = hijri
    private var hijriText: String? = null

    val timeView = TextView(ctx).apply {
        typeface = Style.typeface(Typeface.create("sans-serif-light", Typeface.NORMAL))
        setTextColor(Palette.textPrimary)
        includeFontPadding = false
        maxLines = 1
        gravity = Gravity.START
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    val dateView = TextView(ctx).apply {
        typeface = Style.typeface(typeface)
        setTextColor(Palette.textSecondary)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    val hijriView = TextView(ctx).apply {
        typeface = Style.typeface(typeface)
        setTextColor(Palette.textSecondary)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private val timeMaxPx = Style.sp(ctx, 96f)
    private val dateMaxPx = Style.sp(ctx, 24f)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = update()
    }

    init {
        addView(timeView)
        addView(dateView)
        addView(hijriView)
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
        val h = Hijri.of(Instant.ofEpochMilli(now()).atZone(ZoneId.systemDefault()).toLocalDate(), hijriSetting.adjust)
            ?.let(Hijri::format)
        hijriText = h
        if (h != null && hijriView.text.toString() != h) hijriView.text = h
    }

    fun setHijri(s: HijriSetting) {
        if (s == hijriSetting) return
        hijriSetting = s
        update()
        requestLayout()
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

    private val dateMinPx = Style.sp(ctx, 16f)
    private var sideBySide = false

    override fun measureContent(w: Int, h: Int) {
        val dateSize = maxOf(dateMinPx, minOf(dateMaxPx, h * 0.14f))
        dateView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dateSize)
        dateView.measureWrap(w)
        sideBySide = false
        val showHijri = hijriSetting.show && hijriText != null && h >= context.dp(100f)
        hijriView.visibility = if (showHijri) View.VISIBLE else View.GONE
        if (showHijri) {
            hijriView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dateSize)
            hijriView.measureWrap(w)
        }
        if (h < context.dp(100f)) {
            // A 1-row card: the date goes right of the time on one line if both fit, else below at >= 16 sp.
            dateView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dateMinPx)
            dateView.measureWrap(w)
            val gap = context.dp(12f).toInt()
            val timeSize = fitTextSize(timeView.paint, timeView.text, minOf(timeMaxPx, h / 1.25f), w)
            timeView.setTextSize(TypedValue.COMPLEX_UNIT_PX, timeSize)
            timeView.measureWrap(w)
            if (timeView.measuredWidth + gap + dateView.measuredWidth <= w) {
                sideBySide = true
                return
            }
            dateView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dateMinPx)
            dateView.measureWrap(w)
        }
        // The time gets what is left, up to 96 sp, and never wider than the card.
        val hijriH = if (showHijri) hijriView.measuredHeight else 0
        val byHeight = (h - dateView.measuredHeight - hijriH) / 1.25f
        val size = fitTextSize(timeView.paint, timeView.text, minOf(timeMaxPx, byHeight), w)
        timeView.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        timeView.measureWrap(w)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val contentH = (b - t) - 2 * pad
        if (sideBySide) {
            val gap = context.dp(12f).toInt()
            val base = pad + contentH / 2
            timeView.place(pad, base - timeView.measuredHeight / 2)
            dateView.place(pad + timeView.measuredWidth + gap, base - dateView.measuredHeight / 2)
            return
        }
        val hijriH = if (hijriView.visibility == View.VISIBLE) hijriView.measuredHeight else 0
        val block = timeView.measuredHeight + dateView.measuredHeight + hijriH
        val top = pad + maxOf(0, (contentH - block) / 2)
        timeView.place(pad, top)
        dateView.place(pad, top + timeView.measuredHeight)
        if (hijriH > 0) hijriView.place(pad, top + timeView.measuredHeight + dateView.measuredHeight)
    }
}
