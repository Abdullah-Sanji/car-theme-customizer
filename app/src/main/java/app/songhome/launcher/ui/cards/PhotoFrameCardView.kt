package app.songhome.launcher.ui.cards

import app.songhome.launcher.R
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.StartupState
import app.songhome.launcher.settings.Slideshow
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import java.io.File

/**
 * A photo frame: the pictures of [frameDir] (`slide-NN.jpg`) take turns, one per [seconds], picked from the wall
 * clock ([index]) so every frame of the same folder agrees and a restart continues where it would have been. A change
 * cross-fades over [FADE_MS]. At most two bitmaps are held (the one shown and the one fading in). The picture list
 * and every decode run off the main thread, and nothing runs (no timer, no decode) while the card is detached,
 * not visible, its window hidden, or the startup state is not NORMAL (safe mode shows a note instead).
 */
@SuppressLint("ViewConstructor")
class PhotoFrameCardView(
    ctx: Context,
    private val frameDir: File?,
    private val seconds: Int,
    startupState: StartupState,
    private val clock: () -> Long,
) : CardView(ctx) {
    private val handler = Handler(Looper.getMainLooper())
    private var state = startupState
    private var windowShown = true
    private var slides: List<File>? = null // null until listed
    private var listing = false
    private var shown = -1
    private var pending = -1 // index being decoded or fading in
    private var generation = 0
    private var current: Bitmap? = null
    private var incoming: Bitmap? = null

    val mainImage = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    val nextImage = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.INVISIBLE }
    val hint = TextView(ctx).apply {
        typeface = Style.typeface(typeface)
        setTextColor(Palette.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(ctx, 20f))
        gravity = Gravity.CENTER
        visibility = View.GONE
    }

    init {
        addView(mainImage)
        addView(nextImage)
        addView(hint)
        clipToOutline = true
    }

    fun shownIndex(): Int = shown

    fun bitmapsHeld(): Int = (if (current != null) 1 else 0) + (if (incoming != null) 1 else 0)

    /** Tests: a tick or fade callback is waiting. */
    internal fun pendingForTest(): Boolean = handler.hasCallbacks(tick) || handler.hasCallbacks(finishFade) || handler.hasCallbacks(fadeStep)

    fun setState(s: StartupState) {
        if (s == state) return
        state = s
        evaluate()
    }

    private fun active() = isAttachedToWindow && windowShown && isShown && state == StartupState.NORMAL

    // ---- running -------------------------------------------------------------------------------

    private val tick = Runnable { showCurrent() }

    private var fadeStart = 0L

    /** Raises the incoming picture's alpha every [STEP_MS] (the handler, not an animator, times the whole fade). */
    private val fadeStep = object : Runnable {
        override fun run() {
            val a = ((android.os.SystemClock.uptimeMillis() - fadeStart).toFloat() / FADE_MS).coerceIn(0f, 1f)
            nextImage.alpha = a
            if (a < 1f) handler.postDelayed(this, STEP_MS)
        }
    }

    private val finishFade = Runnable {
        handler.removeCallbacks(fadeStep)
        val inc = incoming ?: return@Runnable
        val old = current
        mainImage.setImageBitmap(inc)
        nextImage.visibility = View.INVISIBLE
        nextImage.setImageBitmap(null)
        current = inc
        incoming = null
        shown = pending
        old?.recycle()
        scheduleNext()
    }

    /** Re-reads the situation: shows the right text, or starts (or stops) the picture rotation. */
    private fun evaluate() {
        handler.removeCallbacks(tick)
        when {
            frameDir == null -> showHint(EMPTY)
            state == StartupState.SAFE_MODE -> { stopWork(); showHint(PAUSED) }
            state == StartupState.PENDING -> { stopWork(); showHint(null) }
            !active() -> stopWork()
            else -> {
                showHint(if (slides?.isEmpty() == true) EMPTY else null)
                val list = slides
                if (list == null) list() else if (list.isNotEmpty()) showCurrent()
            }
        }
    }

    /** Drops timers and anything in flight; keeps the picture on screen. */
    private fun stopWork() {
        generation++
        handler.removeCallbacks(tick)
        handler.removeCallbacks(finishFade)
        handler.removeCallbacks(fadeStep)
        incoming?.let { nextImage.setImageBitmap(null); nextImage.visibility = View.INVISIBLE; it.recycle() }
        incoming = null
        pending = -1
        listing = false
    }

    private fun showHint(@androidx.annotation.StringRes text: Int?) {
        hint.text = if (text == null) "" else context.getString(text)
        hint.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    private fun list() {
        val dir = frameDir ?: return
        if (listing) return
        listing = true
        val gen = generation
        Background.run(onError = { if (gen == generation) { listing = false; slides = emptyList(); evaluate() } }) {
            val found = Slideshow.slides(dir)
            Background.post {
                if (gen != generation) return@post
                listing = false
                slides = found
                evaluate()
            }
        }
    }

    /** Shows the picture the clock asks for now (if it is not shown already) and arms the next change. */
    private fun showCurrent() {
        val list = slides ?: return
        if (list.isEmpty() || !active()) return
        val idx = index(clock(), seconds, list.size)
        if (idx == shown && current != null) return scheduleNext()
        if (idx == pending) return
        pending = idx
        val gen = generation
        val w = width.takeIf { it > 0 } ?: DEFAULT_PX
        val h = height.takeIf { it > 0 } ?: DEFAULT_PX
        val file = list[idx]
        Background.run(onError = { if (gen == generation) failed(idx) }) {
            val bmp = decode(file, w, h)
            Background.post { arrived(gen, idx, bmp) }
        }
    }

    private fun failed(idx: Int) {
        pending = -1
        // Skip a picture that cannot be read: show nothing new until the next boundary.
        scheduleNext()
    }

    private fun arrived(gen: Int, idx: Int, bmp: Bitmap?) {
        if (gen != generation || idx != pending) { bmp?.recycle(); return }
        if (bmp == null) return failed(idx)
        showHint(null)
        val old = current
        if (old == null) {
            current = bmp
            mainImage.setImageBitmap(bmp)
            shown = idx
            pending = -1
            scheduleNext()
        } else {
            incoming = bmp
            nextImage.setImageBitmap(bmp)
            nextImage.alpha = 0f
            nextImage.visibility = View.VISIBLE
            fadeStart = android.os.SystemClock.uptimeMillis()
            handler.post(fadeStep)
            handler.postDelayed(finishFade, FADE_MS)
        }
    }

    private fun scheduleNext() {
        handler.removeCallbacks(tick)
        val list = slides ?: return
        if (list.size < 2 || !active()) return
        val period = seconds.coerceAtLeast(1) * 1000L
        handler.postDelayed(tick, period - clock() % period)
    }

    // ---- lifecycle -----------------------------------------------------------------------------

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        evaluate()
    }

    override fun onDetachedFromWindow() {
        stopWork()
        // Nothing shows a detached card: let go of the picture.
        mainImage.setImageBitmap(null)
        current?.recycle()
        current = null
        shown = -1
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow) evaluate() // also when an ancestor (pager page, idle clock) is hidden
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        windowShown = visibility == View.VISIBLE
        if (isAttachedToWindow) evaluate()
    }

    // ---- layout --------------------------------------------------------------------------------

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        mainImage.measureExactly(w, h)
        nextImage.measureExactly(w, h)
        hint.measureExactly(maxOf(0, w - 48), h)
    }

    override fun measureContent(w: Int, h: Int) {}

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        mainImage.layout(0, 0, r - l, b - t)
        nextImage.layout(0, 0, r - l, b - t)
        hint.layout(24, 0, 24 + hint.measuredWidth, b - t)
    }

    companion object {
        val EMPTY = R.string.photos_empty
        val PAUSED = R.string.photos_paused
        const val FADE_MS = 800L
        private const val STEP_MS = 40L
        private const val DEFAULT_PX = 1280

        /** Tests: replaces the decode (file, target size). */
        @Volatile internal var decodeSeam: ((File, Int) -> Bitmap?)? = null

        internal fun resetForTest() { decodeSeam = null }

        /** The picture to show at [nowMs]: the pictures take turns, one per [seconds]. */
        fun index(nowMs: Long, seconds: Int, count: Int): Int =
            if (count <= 0) 0 else ((nowMs / (seconds.coerceAtLeast(1) * 1000L)) % count).toInt()

        /** Off main only. Down-sampled so it is no bigger than about twice the view; null if unreadable. */
        private fun decode(f: File, w: Int, h: Int): Bitmap? {
            decodeSeam?.let { return it(f, maxOf(w, h)) }
            return try {
                val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, b)
                if (b.outWidth <= 0 || b.outHeight <= 0 || b.outWidth.toLong() * b.outHeight > MAX_PIXELS) return null
                var sample = 1
                while (b.outWidth / (sample * 2) >= w && b.outHeight / (sample * 2) >= h) sample *= 2
                BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
            } catch (t: Throwable) { // includes OutOfMemoryError
                null
            }
        }

        private const val MAX_PIXELS = 4_000_000L
    }
}
