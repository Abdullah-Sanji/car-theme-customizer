package app.songhome.launcher.ui.cards

import app.songhome.launcher.R
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.TextView
import app.songhome.launcher.quotes.Quote
import app.songhome.launcher.quotes.Quotes
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.util.Lang
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The quote of the day from the built-in list ([set]: "all", "en" or "ar"). An English item shows its text (fit 28 down
 * to 16 sp) and a "— by" line; an Arabic item shows the Arabic line large in the system font, right-to-left and centred
 * (never a Latin-only card font), then its English meaning and the "— by" line. On a short card the header, then the
 * by-line, then the meaning are dropped before the text shrinks below its minimum. A Quran verse ([set] "quran", or one
 * picked by "all") is Arabic only, in the system font, right-to-left, fitted 30 down to 14 sp and always shown whole: when it
 * cannot fit at 14 sp on this card, the day's pick from the verses that do fit is shown instead (or, if none fits, the day's
 * Arabic proverb). Its by-line is the reference "سورة <name> <sura>:<ayah>". Changes at local midnight.
 */
@SuppressLint("ViewConstructor")
class QuoteCardView(
    ctx: Context,
    private var set: String,
    private val clock: () -> Long = System::currentTimeMillis,
) : CardView(ctx) {

    private fun label(color: Int, styled: Boolean = true) = TextView(context).apply {
        if (styled) typeface = Style.typeface(typeface)
        setTextColor(color)
        includeFontPadding = false
        ellipsize = TextUtils.TruncateAt.END
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    }

    val headerView = label(Palette.textSecondary).apply { text = ctx.getString(HEADER); maxLines = 1 }

    /** The Arabic line; always the system font. */
    val arabicView = label(Palette.textPrimary, styled = false).apply {
        typeface = Typeface.DEFAULT
        textDirection = View.TEXT_DIRECTION_RTL
        textAlignment = View.TEXT_ALIGNMENT_CENTER
        // The app has no RTL support (android:supportsRtl is off), so Android ignores the two settings above and falls back to
        // first-strong direction (right-to-left for Arabic text) and the view's gravity: centre it by gravity as well.
        gravity = Gravity.CENTER_HORIZONTAL
        // Same line breaking as TextFit's StaticLayout, so the measured height is the real one and a verse is never cut.
        breakStrategy = android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE
        hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
    }

    /** The English quote, or the English meaning of an Arabic one. */
    val textView = label(Palette.textPrimary)
    val byView = label(Palette.textSecondary).apply { maxLines = 1 }

    private var quote: Quote = Quotes.forDate(today(), set)

    /** What is on screen: [quote], or, for a verse that does not fit this card, a substitute (never a cut verse). */
    var shown: Quote = quote
        private set

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = update()
    }

    init {
        for (v in listOf(headerView, arabicView, textView, byView)) addView(v)
        bind()
    }

    private fun today(): LocalDate = Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault()).toLocalDate()

    /** The quote set changed in Settings (prefs load after the card was built). */
    fun setSet(s: String) {
        if (s == set) return
        set = s
        update()
    }

    /** Re-reads the date; rebinds only when the item changed. */
    fun update() {
        val q = Quotes.forDate(today(), set)
        if (q == quote) return
        quote = q
        shown = q
        bind()
        requestLayout()
    }

    private fun bind() {
        val ar = shown.arabic.isNotEmpty()
        arabicView.text = shown.arabic
        textView.text = shown.text
        byView.text = if (shown.isQuran) reference(context, shown) else context.getString(R.string.quote_by, shown.by)
        headerView.text = context.getString(if (shown.isQuran) R.string.quote_header_verse else HEADER)
        byView.maxLines = if (shown.isQuran) Int.MAX_VALUE else 1
        byView.ellipsize = if (shown.isQuran) null else TextUtils.TruncateAt.END
        val align = if (ar) View.TEXT_ALIGNMENT_CENTER else View.TEXT_ALIGNMENT_VIEW_START
        textView.textAlignment = align
        byView.textAlignment = align
        headerView.textAlignment = align
        val g = if (ar) Gravity.CENTER_HORIZONTAL else Gravity.START
        textView.gravity = g
        byView.gravity = g
        headerView.gravity = g
        arabicView.visibility = if (ar) View.VISIBLE else View.GONE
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

    private enum class Part { HEADER, SECOND, BY }

    /** Does [v] fit this card whole at the verse minimum size, with its reference line below (header dropped if needed)? */
    private fun verseFits(v: Quote, w: Int, h: Int): Boolean {
        val gap = context.dp(4f).toInt()
        val refH = TextFit.heightAt(reference(context, v), TextPaint(byView.paint), Style.sp(context, VERSE_REF_SP), w)
        val avail = h - refH - gap
        return TextFit.heightAt(v.arabic, TextPaint(arabicView.paint), Style.sp(context, VERSE_MIN_SP), w) <= avail
    }

    /** The verse to show on a w x h card: [quote] when it fits, else the day's pick of the verses that do, else the day's Arabic proverb. */
    private fun resolve(w: Int, h: Int): Quote {
        if (verseFits(quote, w, h)) return quote
        val fitting = Quotes.QURAN.filter { verseFits(it, w, h) }
        return if (fitting.isNotEmpty()) Quotes.pick(fitting, today()) else Quotes.forDate(today(), Prefs.QUOTES_AR)
    }

    override fun measureContent(w: Int, h: Int) {
        if (quote.isQuran) {
            val r = resolve(w, h)
            if (r != shown) { shown = r; bind() }
        }
        val ar = shown.arabic.isNotEmpty()
        val qr = shown.isQuran
        val gap = context.dp(4f).toInt()
        headerView.setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(context, 14f))
        byView.setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(context, if (shown.isQuran) VERSE_REF_SP else 16f))
        // Arabic items: the English meaning is a small fixed line; English items: the text is the main, fitted element.
        if (ar && !qr) {
            textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(context, 16f))
            textView.maxLines = 2
        }
        val main = if (ar) arabicView else textView
        val max = Style.sp(context, if (qr) VERSE_MAX_SP else if (ar) 34f else 28f)
        val min = Style.sp(context, if (qr) VERSE_MIN_SP else if (ar) 20f else 16f)
        val step = Style.sp(context, 2f)
        val configs: List<Set<Part>> = if (qr) {
            listOf(setOf(Part.HEADER, Part.BY), setOf(Part.BY))
        } else if (ar) {
            listOf(setOf(Part.HEADER, Part.SECOND, Part.BY), setOf(Part.SECOND, Part.BY), setOf(Part.SECOND), emptySet())
        } else {
            listOf(setOf(Part.HEADER, Part.BY), setOf(Part.BY), emptySet())
        }
        fun heightOf(v: TextView): Int { v.measureWrap(w); return v.measuredHeight }
        val hh = heightOf(headerView.also { it.maxLines = 1 })
        val bh = heightOf(byView)
        val sh = if (ar) heightOf(textView) else 0
        var chosen = configs.last()
        var size = min
        for (c in configs) {
            val used = (if (Part.HEADER in c) hh else 0) + (if (Part.SECOND in c) sh else 0) + (if (Part.BY in c) bh else 0) + c.size * gap
            val fit = TextFit.largestFitting(main.text, TextPaint(main.paint), w, h - used, max, min, step)
            if (fit != null) { chosen = c; size = fit; break }
        }
        val used = (if (Part.HEADER in chosen) hh else 0) + (if (Part.SECOND in chosen) sh else 0) + (if (Part.BY in chosen) bh else 0) + chosen.size * gap
        val avail = maxOf(0, h - used)
        main.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        val mainH = minOf(TextFit.heightAt(main.text, TextPaint(main.paint), size, w), avail)
        if (qr) {
            main.ellipsize = null
            main.maxLines = Int.MAX_VALUE // a verse is always whole: it was fitted above, never cut
        } else main.maxLines = maxOf(1, mainH / TextFit.lineHeight(TextPaint(main.paint), size))
        main.measureExactly(w, mainH)
        headerView.visibility = if (Part.HEADER in chosen) View.VISIBLE else View.GONE
        byView.visibility = if (Part.BY in chosen) View.VISIBLE else View.GONE
        if (ar) textView.visibility = if (Part.SECOND in chosen) View.VISIBLE else View.GONE else textView.visibility = View.VISIBLE
        if (Part.HEADER in chosen) headerView.measureWrap(w)
        if (Part.BY in chosen) byView.measureWrap(w)
        if (ar && Part.SECOND in chosen) textView.measureWrap(w)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = (r - l) - 2 * pad
        val contentH = (b - t) - 2 * pad
        val gap = context.dp(4f).toInt()
        val order = listOf(headerView, arabicView, textView, byView).filter { it.visibility == View.VISIBLE }
        val block = order.sumOf { it.measuredHeight } + gap * maxOf(0, order.size - 1)
        var y = pad + maxOf(0, (contentH - block) / 2)
        for (v in order) {
            val x = if (shown.arabic.isNotEmpty()) pad + (w - v.measuredWidth) / 2 else pad
            v.place(x, y)
            y += v.measuredHeight + gap
        }
    }

    companion object {
        val HEADER = R.string.quote_header
        private const val VERSE_MAX_SP = 30f
        private const val VERSE_MIN_SP = 14f
        private const val VERSE_REF_SP = 14f

        /** "سورة <name> <sura>:<ayah>" isolated as one right-to-left run, digits per the app's digit setting. */
        fun reference(ctx: Context, q: Quote): String =
            "\u2067" + "سورة " + q.by + " " + Lang.digits(ctx, "${q.sura}:${q.ayah}") + "\u2069"
    }
}
