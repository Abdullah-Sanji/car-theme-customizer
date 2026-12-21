package app.songhome.launcher.ui.cards

import app.songhome.launcher.util.Lang
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Outline
import android.os.SystemClock
import android.graphics.Typeface
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import app.songhome.launcher.R
import app.songhome.launcher.SettingsActivity
import app.songhome.launcher.apps.AppLauncher
import app.songhome.launcher.media.MediaSource
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.media.NowPlayingState
import app.songhome.launcher.settings.Valet
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.forceLtr
import app.songhome.launcher.ui.ltrText
import app.songhome.launcher.ui.userText
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple
import kotlin.math.ceil

/** Album art, title, artist and previous / play-pause / next for the active media session. */
@SuppressLint("ViewConstructor")
class MusicCardView(
    ctx: Context,
    private val source: MediaSource = NowPlaying.factory(ctx),
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : CardView(ctx) {

    val art = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, ctx.dp(16f))
        }
        clipToOutline = true
    }
    val title = text(28f, Palette.textPrimary).apply { typeface = Style.typeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); userText() }
    val artist = text(20f, Palette.textSecondary).apply { userText() }
    val hint = text(20f, Palette.textSecondary).apply {
        text = ctx.getString(NO_ACCESS)
        maxLines = 3
    }
    val previous = button(R.drawable.ic_previous, ctx.getString(R.string.music_previous)) { source.previous() }
    val playPause = button(R.drawable.ic_play, ctx.getString(R.string.music_play)) { source.playPause() }
    val next = button(R.drawable.ic_next, ctx.getString(R.string.music_next)) { source.next() }

    val sourceIcon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; visibility = View.GONE }
    val sourceLabel = text(16f, Palette.textSecondary).apply { visibility = View.GONE }
    val progress = ProgressBarView(ctx).apply { visibility = View.GONE; forceLtr() }
    val times = text(16f, Palette.textSecondary).apply { visibility = View.GONE; ltrText() }

    /** True when the card is big enough (outer 560 x 220 dp) for the rich layout. */
    var rich = false
        private set

    var state: NowPlayingState = NowPlayingState.Idle
        private set

    private val target = dpi(72)
    private val minTarget = dpi(64)
    private val gap = dpi(20)
    private val playDisc = ShapeDrawable(OvalShape())

    // Layout: art on the left (square, up to the content height), then a column of title, artist and the
    // transport row. A narrow card gives the buttons priority over the art.
    private var artSize = 0
    private var artistWanted = false
    private var artPlaceholder = true
    private var btn = 0
    private var colX = 0

    init {
        listOf(art, title, artist, hint, previous, playPause, next, sourceIcon, sourceLabel, progress, times).forEach { addView(it) }
        playPause.background = ripple(-1f, playDisc)
        art.setOnClickListener { openSource() }
        sourceIcon.setOnClickListener { openSource() }
        sourceLabel.setOnClickListener { openSource() }
        setOnClickListener {
            if (state == NowPlayingState.NoAccess) {
                AppLauncher.start(context, Intent(context, SettingsActivity::class.java))
            }
        }
        render(NowPlayingState.Idle)
    }

    /** True while [source] is started: attached and the window visible (paused while another app is on top). */
    var running = false
        private set

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateRunning()
    }

    override fun onDetachedFromWindow() {
        updateRunning(detaching = true)
        super.onDetachedFromWindow()
    }

    // Becoming visible again restarts the source, so access granted meanwhile (NoAccess) is picked up.
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateRunning(windowVisibility = visibility)
    }

    // A card on a hidden home page (INVISIBLE) stops its source and ticker.
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        updateRunning()
    }

    private fun updateRunning(detaching: Boolean = false, windowVisibility: Int = getWindowVisibility()) {
        val want = !detaching && isAttachedToWindow && windowVisibility == View.VISIBLE && isShown
        if (want == running) return
        running = want
        if (want) source.start(::render) else source.stop()
        updateTicker()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!tickerWanted()) return
            updateProgress()
            postDelayed(this, TICK_MS)
        }
    }

    private fun tickerWanted(): Boolean {
        val t = state as? NowPlayingState.Track ?: return false
        return running && rich && t.playing && t.durationMs > 0 && t.positionMs >= 0
    }

    private fun updateTicker() {
        removeCallbacks(tick)
        if (tickerWanted()) {
            updateProgress()
            postDelayed(tick, TICK_MS)
        }
    }

    /** Position now, extrapolated from the session's last update; -1 when unknown. */
    fun positionNow(t: NowPlayingState.Track): Long {
        if (t.positionMs < 0) return -1
        val moved = if (t.playing) ((clock() - t.positionAt) * t.speed).toLong() else 0L
        return (t.positionMs + moved).coerceIn(0L, maxOf(0L, t.durationMs))
    }

    /** Only the bar and the time text change here: no layout pass. */
    private fun updateProgress() {
        val t = state as? NowPlayingState.Track ?: return
        if (t.durationMs <= 0 || t.positionMs < 0) return
        val pos = positionNow(t)
        progress.fraction = pos.toFloat() / t.durationMs
        val text = Lang.digits(context, formatTime(pos) + " / " + formatTime(t.durationMs))
        if (times.text.toString() != text) times.text = text
    }

    private fun openSource() {
        val c = (state as? NowPlayingState.Track)?.source?.component ?: return
        if (Valet.hidesComponent(context, c)) return // valet mode: the player's app is hidden
        AppLauncher.launch(context, c)
    }

    fun render(s: NowPlayingState) {
        state = s
        val accent = Palette.accent
        playDisc.paint.color = accent
        previous.imageTintList = ColorStateList.valueOf(accent)
        next.imageTintList = ColorStateList.valueOf(accent)
        playPause.imageTintList = ColorStateList.valueOf(Palette.background)
        val track = s as? NowPlayingState.Track
        if (track?.art != null) {
            art.setImageBitmap(track.art)
            art.background = null
            art.scaleType = ImageView.ScaleType.CENTER_CROP
            art.imageTintList = null
            artPlaceholder = false
        } else {
            art.setImageResource(R.drawable.ic_music_note)
            art.setBackgroundColor(Palette.placeholder)
            art.scaleType = ImageView.ScaleType.FIT_CENTER
            art.imageTintList = ColorStateList.valueOf(Palette.textSecondary)
            artPlaceholder = true
        }
        val noAccess = s == NowPlayingState.NoAccess
        hint.visibility = if (noAccess) View.VISIBLE else View.GONE
        listOf(title, previous, playPause, next).forEach { it.visibility = if (noAccess) View.GONE else View.VISIBLE }
        title.text = track?.title?.takeIf { it.isNotBlank() } ?: context.getString(IDLE)
        artist.text = track?.artist ?: ""
        artistWanted = !noAccess && artist.text.isNotEmpty()
        artist.visibility = if (artistWanted) View.VISIBLE else View.GONE
        val playing = track?.playing == true
        playPause.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        playPause.contentDescription = context.getString(if (playing) R.string.music_pause else R.string.music_play)
        listOf(previous, playPause, next).forEach {
            it.isEnabled = track != null
            it.alpha = if (track != null) 1f else 0.4f
        }
        isClickable = noAccess
        val src = track?.source
        sourceLabel.text = src?.label ?: ""
        if (src?.icon != null) sourceIcon.setImageBitmap(src.icon) else sourceIcon.setImageDrawable(null)
        val clickable = src?.component != null
        art.isClickable = clickable
        sourceIcon.isClickable = clickable
        sourceLabel.isClickable = clickable
        updateProgress()
        updateTicker()
        requestLayout()
    }

    /** Narrow cards (under 560 dp wide, e.g. 2 landscape columns) stack everything vertically. */
    private var compact = false
    private var btnW = 0

    private fun measureCompact(w: Int, h: Int) {
        btn = target
        btnW = w / 3
        val space = dpi(8)
        val noAccess = hint.visibility == View.VISIBLE
        art.visibility = View.GONE
        artSize = 0
        if (noAccess) {
            hint.measureWrap(w) // full width, up to 3 lines
            return
        }
        // Controls: a full-width row, each button a third of the width, never under 64 dp tall.
        btn = maxOf(minTarget, minOf(target, h / 3))
        title.measureWrap(w)
        artist.visibility = if (artistWanted) View.VISIBLE else View.GONE
        artist.measureWrap(w)
        var textH = title.measuredHeight + (if (artist.visibility == View.VISIBLE) artist.measuredHeight else 0)
        if (artist.visibility == View.VISIBLE && textH + space + btn > h) {
            artist.visibility = View.GONE
            textH = title.measuredHeight
        }
        // Small art (<= 96 dp) only when the card is tall enough (>= 260 dp) and room is left.
        val room = h - textH - btn - 2 * space
        val tall = (h + 2 * pad) >= dpi(260)
        artSize = minOf(dpi(96), room)
        if (!tall || artSize < dpi(48)) artSize = 0
        art.visibility = if (artSize > 0) View.VISIBLE else View.GONE
        val artPad = if (artPlaceholder) artSize / 3 else 0
        art.setPadding(artPad, artPad, artPad, artPad)
        art.measureExactly(artSize, artSize)
        val sidePad = maxOf(0, (btnW - dpi(40)) / 2)
        val vPad = maxOf(0, (btn - dpi(40)) / 2)
        previous.setPadding(sidePad, vPad, sidePad, vPad)
        next.setPadding(sidePad, vPad, sidePad, vPad)
        val midH = maxOf(0, (btnW - dpi(30)) / 2)
        val midV = maxOf(0, (btn - dpi(30)) / 2)
        playPause.setPadding(midH, midV, midH, midV)
        listOf(previous, playPause, next).forEach { it.measureExactly(btnW, btn) }
        val disc = minOf(btn, dpi(64), btnW)
        val ix = (btnW - disc) / 2
        val iy = (btn - disc) / 2
        playDisc.setBounds(ix, iy, ix + disc, iy + disc)
    }

    private fun layoutCompact(contentH: Int) {
        if (hint.visibility == View.VISIBLE) {
            hint.place(pad, pad + maxOf(0, (contentH - hint.measuredHeight) / 2))
            return
        }
        val space = dpi(8)
        val textH = title.measuredHeight + (if (artist.visibility == View.VISIBLE) artist.measuredHeight else 0)
        val block = (if (artSize > 0) artSize + space else 0) + textH + space + btn
        var y = pad + maxOf(0, (contentH - block) / 2)
        if (artSize > 0) {
            art.place(pad + (width - 2 * pad - artSize) / 2, y)
            y += artSize + space
        }
        title.place(pad, y)
        y += title.measuredHeight
        if (artist.visibility == View.VISIBLE) {
            artist.place(pad, y)
            y += artist.measuredHeight
        }
        y += space
        placeRow(listOf(previous, playPause, next), pad, y) // media buttons keep their order in every language
    }

    // ---- rich layout: big art, source row, title, artist, progress + times, 80 dp buttons ----
    private var showSource = false
    private var showArtist = false
    private var showProgress = false
    private var showTimes = false
    private var richArt = 0

    private fun measureRich(w: Int, h: Int) {
        val space = dpi(8)
        val noAccess = hint.visibility == View.VISIBLE
        compact = false
        richArt = minOf(h, (w * 0.40f).toInt())
        colX = richArt + dpi(20)
        val col = maxOf(0, w - colX)
        val artPad = if (artPlaceholder) richArt / 3 else 0
        art.visibility = View.VISIBLE
        art.setPadding(artPad, artPad, artPad, artPad)
        art.measureExactly(richArt, richArt)
        listOf(sourceIcon, sourceLabel, progress, times).forEach { it.visibility = View.GONE }
        if (noAccess) {
            hint.measureWrap(col)
            return
        }
        val track = state as? NowPlayingState.Track
        btn = dpi(80)
        title.measureWrap(col)
        artist.measureWrap(col)
        showSource = track?.source != null
        showArtist = artistWanted
        showProgress = track != null && track.durationMs > 0 && track.positionMs >= 0
        showTimes = showProgress
        val barH = ProgressBarView.heightPx(context)
        val rowH = dpi(24)
        // Fixed size (widest text for this duration), so the per-second text change needs no layout pass.
        val widest = timesTemplate(track)
        times.measureWrap(col)
        val timesW = minOf(col, if (widest != null) ceil(times.paint.measureText(widest)).toInt() + 2 else times.measuredWidth)
        val timesH = times.measuredHeight
        val lp = times.layoutParams
        if (lp == null || lp.width != timesW || lp.height != timesH) {
            times.layoutParams = LayoutParams(timesW, timesH)
        }
        times.measureExactly(timesW, timesH)
        sourceLabel.measureWrap(maxOf(0, col - rowH - space))
        fun total(): Int {
            var t = title.measuredHeight + btn + space
            if (showSource) t += rowH + space
            if (showArtist) t += artist.measuredHeight
            if (showProgress) t += space + barH
            if (showTimes) t += times.measuredHeight
            if (showProgress) t += space
            return t
        }
        // Drop order when short: source row, times, artist. The buttons stay.
        if (total() > h) showSource = false
        if (total() > h) showTimes = false
        if (total() > h) showArtist = false
        if (total() > h) btn = maxOf(minTarget, btn - (total() - h))
        sourceIcon.visibility = if (showSource) View.VISIBLE else View.GONE
        sourceLabel.visibility = if (showSource) View.VISIBLE else View.GONE
        progress.visibility = if (showProgress) View.VISIBLE else View.GONE
        times.visibility = if (showTimes) View.VISIBLE else View.GONE
        artist.visibility = if (showArtist) View.VISIBLE else View.GONE
        sourceIcon.measureExactly(rowH, rowH)
        progress.measureExactly(col, barH)
        val side = maxOf(0, (btn - dpi(40)) / 2)
        previous.setPadding(side, side, side, side)
        next.setPadding(side, side, side, side)
        val mid = maxOf(0, (btn - dpi(30)) / 2)
        playPause.setPadding(mid, mid, mid, mid)
        listOf(previous, playPause, next).forEach { it.measureExactly(btn, btn) }
        val disc = minOf(btn, dpi(64))
        val inset = (btn - disc) / 2
        playDisc.setBounds(inset, inset, inset + disc, inset + disc)
    }

    /** Widest "m:ss / m:ss" for this track (digits are all 0, the widest glyphs), or null without a duration. */
    private fun timesTemplate(t: NowPlayingState.Track?): String? {
        if (t == null || t.durationMs <= 0) return null
        val d = formatTime(t.durationMs).replace(Regex("[0-9]"), "0")
        return Lang.digits(context, "$d / $d")
    }

    private fun layoutRich(contentH: Int) {
        art.place(pad, pad + (contentH - richArt) / 2)
        val x = pad + colX
        if (hint.visibility == View.VISIBLE) {
            hint.place(x, pad + (contentH - hint.measuredHeight) / 2)
            return
        }
        val space = dpi(8)
        val rowH = dpi(24)
        var block = title.measuredHeight + btn + space
        if (showSource) block += rowH + space
        if (showArtist) block += artist.measuredHeight
        if (showProgress) block += space + progress.measuredHeight + (if (showTimes) times.measuredHeight else 0) + space
        var y = pad + maxOf(0, (contentH - block) / 2)
        if (showSource) {
            sourceIcon.place(x, y)
            sourceLabel.place(x + rowH + space, y + (rowH - sourceLabel.measuredHeight) / 2)
            y += rowH + space
        }
        title.place(x, y)
        y += title.measuredHeight
        if (showArtist) {
            artist.place(x, y)
            y += artist.measuredHeight
        }
        if (showProgress) {
            y += space
            progress.place(x, y)
            y += progress.measuredHeight
            if (showTimes) {
                times.place(x, y)
                y += times.measuredHeight
            }
            y += space
        }
        y += space
        val iconInset = (btn - dpi(40)) / 2
        placeRow(listOf(previous, playPause, next), maxOf(x - minOf(iconInset, gap), pad), y)
    }

    override fun measureContent(w: Int, h: Int) {
        val wasRich = rich
        rich = (w + 2 * pad) >= dpi(560) && (h + 2 * pad) >= dpi(220)
        if (rich) {
            measureRich(w, h)
            updateProgress()
            if (!wasRich) updateTicker()
            return
        }
        listOf(sourceIcon, sourceLabel, progress, times).forEach { it.visibility = View.GONE }
        if (wasRich) updateTicker()
        compact = (w + 2 * pad) < dpi(560)
        if (compact) { measureCompact(w, h); return }
        btn = target
        var col = w - gap - minOf(h, (w * 0.38f).toInt())
        if (col < 3 * btn) btn = maxOf(minTarget, col / 3)
        artSize = minOf(h, w - gap - 3 * btn).coerceAtMost((w * 0.38f).toInt())
        if (artSize < dpi(48)) artSize = 0
        art.visibility = if (artSize > 0) View.VISIBLE else View.GONE
        colX = if (artSize > 0) artSize + gap else 0
        col = w - colX
        // The placeholder note fills the middle third of the tile; real art fills it all.
        val artPad = if (artPlaceholder) artSize / 3 else 0
        art.setPadding(artPad, artPad, artPad, artPad)
        art.measureExactly(artSize, artSize)
        title.measureWrap(col)
        artist.visibility = if (artistWanted) View.VISIBLE else View.GONE
        artist.measureWrap(col)
        hint.measureWrap(col)
        val side = maxOf(0, (btn - dpi(40)) / 2)
        previous.setPadding(side, side, side, side)
        next.setPadding(side, side, side, side)
        val mid = maxOf(0, (btn - dpi(30)) / 2)
        playPause.setPadding(mid, mid, mid, mid)
        listOf(previous, playPause, next).forEach { it.measureExactly(btn, btn) }
        val disc = minOf(btn, dpi(64))
        val inset = (btn - disc) / 2
        playDisc.setBounds(inset, inset, inset + disc, inset + disc)
        // Drop the artist line if the column is too short for everything.
        if (artist.visibility != View.GONE && title.measuredHeight + artist.measuredHeight + btn > h) {
            artist.visibility = View.GONE
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val contentH = (b - t) - 2 * pad
        if (rich) { layoutRich(contentH); return }
        if (compact) { layoutCompact(contentH); return }
        val artTop = pad + (contentH - artSize) / 2
        art.place(pad, artTop)
        val x = pad + colX
        if (hint.visibility == View.VISIBLE) {
            hint.place(x, pad + (contentH - hint.measuredHeight) / 2)
            return
        }
        val textH = title.measuredHeight + (if (artist.visibility == View.VISIBLE) artist.measuredHeight else 0)
        val space = dpi(8)
        val block = textH + space + btn
        var y = pad + maxOf(0, (contentH - block) / 2)
        title.place(x, y)
        y += title.measuredHeight
        if (artist.visibility == View.VISIBLE) {
            artist.place(x, y)
            y += artist.measuredHeight
        }
        y += space
        // Align the first icon's visual edge with the text: the touch target extends left into the gap.
        val iconInset = (btn - dpi(40)) / 2
        var bx = maxOf(pad + colX - minOf(iconInset, gap), pad)
        if (artSize == 0) bx = pad
        placeRow(listOf(previous, playPause, next), bx, y)
    }

    private fun text(sp: Float, color: Int) = TextView(context).apply {
        typeface = Style.typeface(typeface)
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(context, sp))
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun button(icon: Int, desc: String, action: () -> Unit) = ImageButton(context).apply {
        forceLtr() // previous / play / next never swap places
        setImageResource(icon)
        contentDescription = desc
        scaleType = ImageView.ScaleType.FIT_CENTER
        background = ripple(-1f)
        setPadding(0, 0, 0, 0)
        setOnClickListener { action() }
    }

    companion object {
        private const val TICK_MS = 1000L

        /** m:ss, or h:mm:ss from one hour. */
        fun formatTime(ms: Long): String {
            val total = maxOf(0L, ms) / 1000
            val h = total / 3600
            val m = (total % 3600) / 60
            val sec = total % 60
            return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, sec)
            else String.format(java.util.Locale.US, "%d:%02d", m, sec)
        }

        val NO_ACCESS = R.string.music_enable_access
        val IDLE = R.string.music_nothing_playing
    }
}
