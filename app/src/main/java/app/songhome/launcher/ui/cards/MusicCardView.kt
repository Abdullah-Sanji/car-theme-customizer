package app.songhome.launcher.ui.cards

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Outline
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
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple

/** Album art, title, artist and previous / play-pause / next for the active media session. */
@SuppressLint("ViewConstructor")
class MusicCardView(
    ctx: Context,
    private val source: MediaSource = NowPlaying.factory(ctx),
) : CardView(ctx) {

    val art = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, ctx.dp(16f))
        }
        clipToOutline = true
    }
    val title = text(28f, Palette.textPrimary).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    val artist = text(20f, Palette.textSecondary)
    val hint = text(20f, Palette.textSecondary).apply {
        text = NO_ACCESS
        maxLines = 3
    }
    val previous = button(R.drawable.ic_previous, "Previous") { source.previous() }
    val playPause = button(R.drawable.ic_play, "Play") { source.playPause() }
    val next = button(R.drawable.ic_next, "Next") { source.next() }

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
        listOf(art, title, artist, hint, previous, playPause, next).forEach { addView(it) }
        playPause.background = ripple(-1f, playDisc)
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

    private fun updateRunning(detaching: Boolean = false, windowVisibility: Int = getWindowVisibility()) {
        val want = !detaching && isAttachedToWindow && windowVisibility == View.VISIBLE
        if (want == running) return
        running = want
        if (want) source.start(::render) else source.stop()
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
        title.text = track?.title ?: IDLE
        artist.text = track?.artist ?: ""
        artistWanted = !noAccess && artist.text.isNotEmpty()
        artist.visibility = if (artistWanted) View.VISIBLE else View.GONE
        val playing = track?.playing == true
        playPause.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        playPause.contentDescription = if (playing) "Pause" else "Play"
        listOf(previous, playPause, next).forEach {
            it.isEnabled = track != null
            it.alpha = if (track != null) 1f else 0.4f
        }
        isClickable = noAccess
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
        var bx = pad
        for (bt in listOf(previous, playPause, next)) {
            bt.place(bx, y)
            bx += btnW
        }
    }

    override fun measureContent(w: Int, h: Int) {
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
        for (bt in listOf(previous, playPause, next)) {
            bt.place(bx, y)
            bx += btn
        }
    }

    private fun text(sp: Float, color: Int) = TextView(context).apply {
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun button(icon: Int, desc: String, action: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        contentDescription = desc
        scaleType = ImageView.ScaleType.FIT_CENTER
        background = ripple(-1f)
        setPadding(0, 0, 0, 0)
        setOnClickListener { action() }
    }

    companion object {
        const val NO_ACCESS = "Enable music access in Song Home Settings"
        const val IDLE = "Nothing playing"
    }
}
