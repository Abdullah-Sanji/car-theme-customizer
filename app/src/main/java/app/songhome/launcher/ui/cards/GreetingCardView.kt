package app.songhome.launcher.ui.cards

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.TypedValue
import androidx.annotation.StringRes
import app.songhome.launcher.R
import app.songhome.launcher.util.Lang
import android.view.View
import android.widget.TextView
import app.songhome.launcher.islamic.PrayerTimes
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.fitTextSize
import java.util.Calendar
import java.util.Date

/**
 * "Good morning, <name>" by the local time of day, with an optional second line: the date or the next prayer
 * ([line] is a `Prefs.LINE_*` value). The second line is hidden on a card whose content is under 100 dp tall.
 * Updates on the minute tick while attached.
 */
@SuppressLint("ViewConstructor")
class GreetingCardView(
    ctx: Context,
    private var name: String,
    private var line: String,
    private val clock: () -> Long = System::currentTimeMillis,
) : CardView(ctx) {

    private fun label(color: Int) = TextView(context).apply {
        typeface = Style.typeface(typeface)
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    }

    val titleView = label(Palette.textPrimary)
    val lineView = label(Palette.textSecondary)
    private var showLine = true

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = update()
    }

    init {
        addView(titleView)
        addView(lineView)
        update()
    }

    /** The name or second line changed in Settings (prefs load after the card was built). */
    fun configure(name: String, line: String) {
        this.name = name
        this.line = line
        update()
    }

    /** The visible lines, top to bottom. */
    fun lines(): List<String> = listOf(titleView, lineView).filter { it.visibility == View.VISIBLE }.map { it.text.toString() }

    fun update() {
        val now = clock()
        val n = name.trim()
        val hello = context.getString(greeting(hourOf(now)))
        titleView.text = if (n.isEmpty()) hello else hello + context.getString(R.string.greet_name_suffix, n)
        val text = when (line) {
            Prefs.LINE_NONE -> null
            Prefs.LINE_PRAYER -> {
                val (p, at) = PrayerTimes.next(now)
                Lang.digits(context, context.getString(R.string.greet_next_prayer, context.getString(p.label), DateFormat.getTimeFormat(context).format(Date(at))))
            }
            else -> longDate(now)
        }
        lineView.text = text ?: ""
        applyVisibility(text != null)
        requestLayout()
    }

    /** The long date: the system format, or (Arabic) the app locale's "d MMMM y" with the chosen digits. */
    private fun longDate(ms: Long): String {
        val loc = Lang.locale(context)
        if (loc.language != "ar") return DateFormat.getLongDateFormat(context).format(Date(ms))
        val pattern = DateFormat.getBestDateTimePattern(loc, "yMMMMd")
        val zdt = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
        return Lang.digits(context, java.time.format.DateTimeFormatter.ofPattern(pattern, loc).format(zdt))
    }

    private var hasLine = true

    private fun applyVisibility(has: Boolean) {
        hasLine = has
        lineView.visibility = if (has && showLine) View.VISIBLE else View.GONE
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
        val show = h >= context.dp(100f)
        if (show != showLine) { showLine = show; applyVisibility(hasLine) }
        val showing = lineView.visibility == View.VISIBLE
        val lineSize = Style.sp(context, 20f)
        if (showing) {
            lineView.setTextSize(TypedValue.COMPLEX_UNIT_PX, fitTextSize(lineView.paint, lineView.text, lineSize, w))
            lineView.measureWrap(w)
        }
        val room = if (showing) h - lineView.measuredHeight - context.dp(6f).toInt() else h
        val size = minOf(Style.sp(context, 40f), room / 1.25f).coerceAtLeast(Style.sp(context, 18f))
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_PX, fitTextSize(titleView.paint, titleView.text, size, w))
        titleView.measureWrap(w)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val contentH = (b - t) - 2 * pad
        val showing = lineView.visibility == View.VISIBLE
        val gap = if (showing) context.dp(6f).toInt() else 0
        val block = titleView.measuredHeight + (if (showing) gap + lineView.measuredHeight else 0)
        var y = pad + maxOf(0, (contentH - block) / 2)
        titleView.place(pad, y)
        y += titleView.measuredHeight + gap
        if (showing) lineView.place(pad, y)
    }

    companion object {
        /** 05:00–11:59 morning, 12:00–16:59 afternoon, otherwise evening. */
        @StringRes fun greeting(hour: Int): Int = when (hour) {
            in 5..11 -> R.string.greet_morning
            in 12..16 -> R.string.greet_afternoon
            else -> R.string.greet_evening
        }

        private fun hourOf(ms: Long): Int = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.HOUR_OF_DAY)
    }
}
