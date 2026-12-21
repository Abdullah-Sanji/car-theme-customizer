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
import app.songhome.launcher.look.ClockZones
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.forceLtr
import app.songhome.launcher.ui.ltrText
import app.songhome.launcher.ui.fitTextSize
import app.songhome.launcher.util.Lang
import java.time.Instant
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale

/** Whether the clock shows the Hijri date, and how many days it is shifted (-1..1). */
data class HijriSetting(val show: Boolean = true, val adjust: Int = 0)

/** Which clock face a clock card draws; [key] is what the card stores (unknown keys mean digital). */
enum class ClockFace(val key: String) {
    DIGITAL(""), ANALOG("analog"), FLIP("flip");

    companion object {
        fun of(key: String): ClockFace = values().firstOrNull { it.key == key } ?: DIGITAL
    }
}

/** Time (system 12/24 h), date and (optionally) the Hijri date. Ticks on ACTION_TIME_TICK while attached. */
@SuppressLint("ViewConstructor")
class ClockCardView(
    ctx: Context,
    private val now: () -> Long = System::currentTimeMillis,
    hijri: HijriSetting = HijriSetting(),
    private val face: ClockFace = ClockFace.DIGITAL,
    zone2: String = "",
) : CardView(ctx) {
    private val zone = ClockZones.find(zone2)
    private var hijriSetting = hijri
    private var hijriText: String? = null

    val timeView = TextView(ctx).apply {
        typeface = Style.typeface(Typeface.create("sans-serif-light", Typeface.NORMAL))
        setTextColor(Palette.textPrimary)
        includeFontPadding = false
        maxLines = 1
        gravity = Gravity.START
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        ltrText() // 12:05 reads the same in every language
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

    /** The second time zone line (date size, secondary colour). */
    val zoneView = TextView(ctx).apply {
        typeface = Style.typeface(typeface)
        setTextColor(Palette.textSecondary)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        visibility = View.GONE
    }
    val dial = AnalogDialView(ctx).apply { visibility = View.GONE; forceLtr() }
    val flip = FlipClockView(ctx).apply { visibility = View.GONE; forceLtr() }

    private val timeMaxPx = Style.sp(ctx, 96f)
    private val dateMaxPx = Style.sp(ctx, 24f)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = update()
    }

    init {
        addView(timeView)
        addView(dateView)
        addView(hijriView)
        addView(zoneView)
        when (face) {
            ClockFace.ANALOG -> { addView(dial); dial.visibility = View.VISIBLE; timeView.visibility = View.GONE }
            ClockFace.FLIP -> { addView(flip); flip.visibility = View.VISIBLE; timeView.visibility = View.GONE }
            ClockFace.DIGITAL -> {}
        }
        update()
    }

    private var loc: Locale = Locale.getDefault()

    /** Formats [pattern] for the app locale (weekday/month/AM-PM names), with Arabic-Indic digits only if chosen. */
    private fun fmt(zdt: java.time.ZonedDateTime, pattern: String): String =
        Lang.digits(context, java.time.format.DateTimeFormatter.ofPattern(pattern, loc).format(zdt))

    fun update() {
        loc = Lang.locale(context)
        val zdt = Instant.ofEpochMilli(now()).atZone(ZoneId.systemDefault())
        val cal = Calendar.getInstance().apply { timeInMillis = now() }
        val is24 = DateFormat.is24HourFormat(context)
        val t = if (is24) {
            SpannableString(fmt(zdt, "HH:mm"))
        } else {
            val main = fmt(zdt, "h:mm")
            val ampm = fmt(zdt, "a")
            SpannableString("$main $ampm").apply {
                setSpan(RelativeSizeSpan(0.3f), main.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        if (timeView.text.toString() != t.toString()) timeView.text = t
        when (face) {
            ClockFace.ANALOG -> {
                dial.setTime(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
                dial.contentDescription = t.toString()
            }
            ClockFace.FLIP -> {
                val m = fmt(zdt, "mm")
                if (is24) flip.setTime(fmt(zdt, "HH"), m, null, true)
                else flip.setTime(fmt(zdt, "h"), m, fmt(zdt, "a"), true)
                flip.contentDescription = t.toString()
            }
            ClockFace.DIGITAL -> {}
        }
        zone?.let {
            val z = ClockZones.line(context, it, now(), is24)
            if (zoneView.text.toString() != z) zoneView.text = z
        }
        val pattern = DateFormat.getBestDateTimePattern(loc, "EEEEdMMMM")
        val d = fmt(zdt, pattern)
        if (dateView.text.toString() != d) dateView.text = d
        val h = Hijri.of(Instant.ofEpochMilli(now()).atZone(ZoneId.systemDefault()).toLocalDate(), hijriSetting.adjust)
            ?.let { Hijri.format(context, it) }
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

    private fun dateSizeFor(h: Int) = if (h < context.dp(100f)) dateMinPx else maxOf(dateMinPx, minOf(dateMaxPx, h * 0.14f))

    private fun showLine(v: TextView, on: Boolean, size: Float, w: Int) {
        v.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            v.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            v.measureWrap(w)
        }
    }

    private fun hijriOk(h: Int) = hijriSetting.show && hijriText != null && h >= context.dp(100f)
    private fun zoneOk(h: Int) = zone != null && h >= context.dp(100f)

    override fun measureContent(w: Int, h: Int) {
        sideBySide = false
        when (face) {
            ClockFace.DIGITAL -> measureDigital(w, h)
            ClockFace.FLIP -> measureFlip(w, h)
            ClockFace.ANALOG -> measureAnalog(w, h)
        }
    }

    private fun measureAnalog(w: Int, h: Int) {
        var dateSize = dateSizeFor(h)
        val gap = context.dp(12f).toInt()
        val wide = w >= h * 1.3f
        val minDial = context.dp(64f).toInt()
        val maxDial = minOf(h, (w * 0.4f).toInt())
        val textW = if (wide) maxOf(0, w - maxDial - gap) else w
        if (wide) {
            // Shrink the lines (never below 16 sp) so the longest one fits beside the dial.
            for (v in listOf(dateView, hijriView, zoneView)) {
                if (v.text.isNotEmpty()) dateSize = minOf(dateSize, fitTextSize(v.paint, v.text, dateSize, textW))
            }
            dateSize = maxOf(dateMinPx, dateSize)
        }
        // Drop order when short: the zone line, then Hijri.
        val options = listOf(hijriOk(h) to zoneOk(h), hijriOk(h) to false, false to false).distinct()
        var dialSize = 0
        for ((i, o) in options.withIndex()) {
            showLine(dateView, true, dateSize, textW)
            showLine(hijriView, o.first, dateSize, textW)
            showLine(zoneView, o.second, dateSize, textW)
            val textH = dateView.measuredHeight + (if (o.first) hijriView.measuredHeight else 0) + (if (o.second) zoneView.measuredHeight else 0)
            dialSize = if (wide) maxDial else minOf(w, h - textH)
            val fits = if (wide) textH <= h else dialSize >= minDial
            if (fits || i == options.lastIndex) break
        }
        dial.measureExactly(maxOf(0, dialSize), maxOf(0, dialSize))
    }

    private fun measureFlip(w: Int, h: Int) {
        val dateSize = dateSizeFor(h)
        showLine(dateView, true, dateSize, w)
        val gap = context.dp(12f).toInt()
        if (h < context.dp(100f)) {
            showLine(hijriView, false, dateSize, w)
            showLine(zoneView, false, dateSize, w)
            val fw = minOf(w, flip.preferredWidth(h))
            if (fw + gap + dateView.measuredWidth <= w) {
                sideBySide = true
                flip.measureExactly(fw, h)
                return
            }
            val fh = maxOf(0, h - dateView.measuredHeight)
            flip.measureExactly(minOf(w, flip.preferredWidth(fh)), fh)
            return
        }
        val hijriOn = hijriOk(h)
        showLine(hijriView, hijriOn, dateSize, w)
        val base = dateView.measuredHeight + (if (hijriOn) hijriView.measuredHeight else 0)
        showLine(zoneView, zoneOk(h), dateSize, w)
        if (zoneView.visibility == View.VISIBLE && h - base - zoneView.measuredHeight < context.dp(72f)) showLine(zoneView, false, dateSize, w)
        val zoneH = if (zoneView.visibility == View.VISIBLE) zoneView.measuredHeight else 0
        val fh = maxOf(0, h - base - zoneH)
        flip.measureExactly(minOf(w, flip.preferredWidth(fh)), fh)
    }

    private fun measureDigital(w: Int, h: Int) {
        val dateSize = maxOf(dateMinPx, minOf(dateMaxPx, h * 0.14f))
        dateView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dateSize)
        dateView.measureWrap(w)
        val showHijri = hijriOk(h)
        hijriView.visibility = if (showHijri) View.VISIBLE else View.GONE
        if (showHijri) {
            hijriView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dateSize)
            hijriView.measureWrap(w)
        }
        // The zone line needs the time to keep at least 48 sp; otherwise it is dropped first (Hijri stays).
        val hijriH0 = if (showHijri) hijriView.measuredHeight else 0
        showLine(zoneView, zoneOk(h), dateSize, w)
        if (zoneView.visibility == View.VISIBLE &&
            (h - dateView.measuredHeight - hijriH0 - zoneView.measuredHeight) / 1.25f < Style.sp(context, 48f)
        ) showLine(zoneView, false, dateSize, w)
        val zoneH = if (zoneView.visibility == View.VISIBLE) zoneView.measuredHeight else 0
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
        val byHeight = (h - dateView.measuredHeight - hijriH0 - zoneH) / 1.25f
        val size = fitTextSize(timeView.paint, timeView.text, minOf(timeMaxPx, byHeight), w)
        timeView.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        timeView.measureWrap(w)
    }

    private fun lineH(v: View) = if (v.visibility == View.VISIBLE) v.measuredHeight else 0

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val contentH = (b - t) - 2 * pad
        val contentW = (r - l) - 2 * pad
        if (face == ClockFace.ANALOG) return layoutAnalog(contentW, contentH)
        val tb: View = if (face == ClockFace.FLIP) flip else timeView
        if (sideBySide) {
            val gap = context.dp(12f).toInt()
            val base = pad + contentH / 2
            tb.place(pad, base - tb.measuredHeight / 2)
            dateView.place(pad + tb.measuredWidth + gap, base - dateView.measuredHeight / 2)
            return
        }
        val block = tb.measuredHeight + dateView.measuredHeight + lineH(hijriView) + lineH(zoneView)
        var y = pad + maxOf(0, (contentH - block) / 2)
        tb.place(pad, y); y += tb.measuredHeight
        dateView.place(pad, y); y += dateView.measuredHeight
        if (lineH(hijriView) > 0) { hijriView.place(pad, y); y += hijriView.measuredHeight }
        if (lineH(zoneView) > 0) zoneView.place(pad, y)
    }

    private fun layoutAnalog(contentW: Int, contentH: Int) {
        val textH = dateView.measuredHeight + lineH(hijriView) + lineH(zoneView)
        if (contentW >= contentH * 1.3f) {
            val gap = context.dp(12f).toInt()
            val dialSize = dial.measuredWidth
            dial.place(pad, pad + (contentH - dialSize) / 2)
            var y = pad + maxOf(0, (contentH - textH) / 2)
            val x = pad + dialSize + gap
            dateView.place(x, y); y += dateView.measuredHeight
            if (lineH(hijriView) > 0) { hijriView.place(x, y); y += hijriView.measuredHeight }
            if (lineH(zoneView) > 0) zoneView.place(x, y)
        } else {
            val block = dial.measuredHeight + textH
            var y = pad + maxOf(0, (contentH - block) / 2)
            dial.place(pad + (contentW - dial.measuredWidth) / 2, y); y += dial.measuredHeight
            dateView.place(pad, y); y += dateView.measuredHeight
            if (lineH(hijriView) > 0) { hijriView.place(pad, y); y += hijriView.measuredHeight }
            if (lineH(zoneView) > 0) zoneView.place(pad, y)
        }
    }
}
