package app.songhome.launcher.ui.cards

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.widget.TextView
import app.songhome.launcher.R
import app.songhome.launcher.islamic.Cities
import app.songhome.launcher.islamic.City
import app.songhome.launcher.islamic.DayTimes
import app.songhome.launcher.islamic.Method
import app.songhome.launcher.islamic.Methods
import app.songhome.launcher.islamic.Prayer
import app.songhome.launcher.islamic.PrayerTimes
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.fitTextSize
import app.songhome.launcher.util.Lang
import java.util.Date
import kotlin.math.ceil

/**
 * Offline prayer times for [city] (calculated, no network). A tall card lists all six times with the next one in
 * the accent colour; a short one shows only the next prayer and a countdown, a 1-row card a single line.
 * Updates on the minute tick while attached.
 */
@SuppressLint("ViewConstructor")
class PrayerCardView(
    ctx: Context,
    private val now: () -> Long = System::currentTimeMillis,
    private val city: City = Cities.AMMAN,
    private val method: Method = Methods.JORDAN,
) : CardView(ctx) {

    private fun label(color: Int = Palette.textSecondary) = TextView(context).apply {
        typeface = Style.typeface(typeface)
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
    }

    val header = label().apply { text = context.getString(R.string.prayer_header_calculated) }
    val nextView = label(Palette.textPrimary)
    val countdown = label()
    val rows: List<Pair<TextView, TextView>> = Prayer.values().map { label() to label(Palette.textPrimary) }

    private var cachedDay: DayTimes? = null
    private var nextPrayer: Prayer = Prayer.FAJR
    private var nextAt = 0L
    private var compact = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = update()
    }

    init {
        addView(header)
        addView(nextView)
        addView(countdown)
        for ((n, t) in rows) { addView(n); addView(t) }
        rows.forEachIndexed { i, (n, _) -> n.text = context.getString(Prayer.values()[i].label) }
        update()
    }

    private fun timeText(ms: Long): String = Lang.digits(context, DateFormat.getTimeFormat(context).format(Date(ms)))

    fun update() {
        val nowMs = now()
        val date = PrayerTimes.cityDate(nowMs, city)
        val day = cachedDay?.takeIf { it.date == date } ?: PrayerTimes.forDate(date, city, method).also { cachedDay = it }
        val (p, at) = PrayerTimes.next(nowMs, city, method)
        nextPrayer = p
        nextAt = at
        val cd = countdownText(context, nowMs, at)
        nextView.text = if (compact) "${context.getString(p.label)} ${timeText(at)} · $cd" else "${context.getString(p.label)} ${timeText(at)}"
        countdown.text = cd
        Prayer.values().forEachIndexed { i, pr ->
            val (n, t) = rows[i]
            // After Isha the highlighted Fajr is tomorrow's: show the same time as the "next" line.
            val shown = if (pr == p && PrayerTimes.cityDate(at, city) != date) at else day.times[pr]
            t.text = shown?.let(::timeText) ?: "--:--"
            val next = pr == p
            n.setTextColor(if (next) Palette.accent else Palette.textSecondary)
            t.setTextColor(if (next) Palette.accent else Palette.textPrimary)
        }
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

    private var showRows = false

    override fun measureContent(w: Int, h: Int) {
        val wasCompact = compact
        compact = h < context.dp(100f)
        if (compact != wasCompact) update()
        if (compact) {
            header.visibility = View.GONE
            countdown.visibility = View.GONE
            setRowsVisible(false)
            val size = fitTextSize(nextView.paint, nextView.text, minOf(Style.sp(context, 40f), h / 1.25f), w)
            nextView.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            nextView.measureWrap(w)
            return
        }
        header.visibility = View.VISIBLE
        countdown.visibility = View.VISIBLE
        val gap = context.dp(8f).toInt()
        // Rows only when header + next + countdown + six rows all fit at >= 16 sp.
        val r = minOf(Style.sp(context, 22f), (h - gap) / 12.35f)
        showRows = r >= Style.sp(context, 16f)
        setRowsVisible(showRows)
        if (showRows) {
            for (v in listOf(header, countdown)) v.setTextSize(TypedValue.COMPLEX_UNIT_PX, r)
            nextView.setTextSize(TypedValue.COMPLEX_UNIT_PX, fitTextSize(nextView.paint, nextView.text, r * 1.5f, w))
            for ((n, t) in rows) {
                n.setTextSize(TypedValue.COMPLEX_UNIT_PX, r)
                t.setTextSize(TypedValue.COMPLEX_UNIT_PX, r)
                n.measureWrap(w / 2)
                t.measureWrap(w / 2)
            }
        } else {
            header.setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(context, 16f))
            countdown.setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(context, 18f))
            header.measureWrap(w)
            countdown.measureWrap(w)
            val left = h - header.measuredHeight - countdown.measuredHeight
            val size = minOf(Style.sp(context, 40f), left / 1.25f).coerceAtLeast(Style.sp(context, 20f))
            nextView.setTextSize(TypedValue.COMPLEX_UNIT_PX, fitTextSize(nextView.paint, nextView.text, size, w))
        }
        header.measureWrap(w)
        nextView.measureWrap(w)
        countdown.measureWrap(w)
    }

    private fun setRowsVisible(on: Boolean) {
        for ((n, t) in rows) {
            n.visibility = if (on) View.VISIBLE else View.GONE
            t.visibility = if (on) View.VISIBLE else View.GONE
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = (r - l) - 2 * pad
        val contentH = (b - t) - 2 * pad
        if (compact) {
            nextView.place(pad, pad + maxOf(0, (contentH - nextView.measuredHeight) / 2))
            return
        }
        val gap = context.dp(8f).toInt()
        var block = header.measuredHeight + nextView.measuredHeight + countdown.measuredHeight
        if (showRows) block += gap + rows.sumOf { it.first.measuredHeight }
        var y = pad + maxOf(0, (contentH - block) / 2)
        header.place(pad, y); y += header.measuredHeight
        nextView.place(pad, y); y += nextView.measuredHeight
        countdown.place(pad, y); y += countdown.measuredHeight
        if (showRows) {
            y += gap
            for ((n, tv) in rows) {
                n.place(pad, y)
                tv.place(pad + w - tv.measuredWidth, y)
                y += n.measuredHeight
            }
        }
    }

    companion object {
        /** "in 1 h 05 min" from 60 minutes up, else "in 7 min"; rounded up, at least 1 minute. */
        fun countdownText(ctx: Context, nowMs: Long, atMs: Long): String {
            val mins = maxOf(1, ceil((atMs - nowMs) / 60000.0).toInt())
            return Lang.digits(
                ctx,
                if (mins >= 60) ctx.getString(R.string.prayer_in_hm, mins / 60, mins % 60) else ctx.getString(R.string.prayer_in_m, mins)
            )
        }
    }
}
