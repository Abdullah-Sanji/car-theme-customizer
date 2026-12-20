package app.songhome.launcher.ui

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import app.songhome.launcher.Background
import app.songhome.launcher.settings.Slideshow
import app.songhome.launcher.settings.WallpaperFiles
import java.io.File

/**
 * Shows the stored slides one after another on [main], crossfading through [next] (stacked above it). Which slide
 * is up is a function of the clock (see [Slideshow.index]), so nothing is written anywhere to remember the place.
 * Listing and decoding run on [Background]; results come back on main and are ignored if [stop] (or a newer
 * [start]) happened meanwhile. Between changes the only thing pending is one `postDelayed` to the next boundary;
 * [stop] removes it and cancels a fade in progress. Main thread only.
 */
class SlideshowPlayer(
    private val main: ImageView,
    private val next: ImageView,
    private val clock: () -> Long = System::currentTimeMillis,
    private val decoder: (String, Int, Int) -> Bitmap? = WallpaperFiles.Companion::decode,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var token = 0
    private var dir: File? = null
    private var minutes = 5
    private var shown = -1
    private var running = false

    private val tick = Runnable { change() }

    fun start(dir: File, minutes: Int) {
        stop()
        running = true
        this.dir = dir
        this.minutes = minutes
        shown = -1
        val t = token
        val now = clock()
        decodeFor(dir, minutes, now) { index, bmp ->
            if (t != token || bmp == null) return@decodeFor
            shown = index
            main.setImageBitmap(bmp)
            main.visibility = View.VISIBLE
        }
        schedule(now)
    }

    fun stop() {
        running = false
        token++
        handler.removeCallbacks(tick)
        next.animate().cancel()
        next.visibility = View.GONE
        next.setImageDrawable(null)
    }

    private fun schedule(now: Long) {
        val period = minutes * 60_000L
        handler.postDelayed(tick, period - now % period)
    }

    private fun change() {
        if (!running) return
        val d = dir ?: return
        val t = token
        val now = clock()
        schedule(now)
        decodeFor(d, minutes, now) { index, bmp ->
            if (t != token || bmp == null || index == shown) return@decodeFor
            shown = index
            next.setImageBitmap(bmp)
            next.alpha = 0f
            next.visibility = View.VISIBLE
            next.animate().alpha(1f).setDuration(FADE_MS).withEndAction {
                if (t != token) return@withEndAction
                main.setImageBitmap(bmp)
                main.visibility = View.VISIBLE
                next.visibility = View.GONE
                next.setImageDrawable(null)
            }
        }
    }

    /** Lists, picks and decodes the slide for [now] off main; [done] runs on main with its index and bitmap (null: unusable). */
    private fun decodeFor(dir: File, minutes: Int, now: Long, done: (Int, Bitmap?) -> Unit) {
        val dm = main.resources.displayMetrics
        Background.run(onError = { }) {
            val slides = Slideshow.slides(dir)
            if (slides.size < 2) return@run
            val index = Slideshow.index(now, minutes, slides.size)
            val bmp = decoder(slides[index].path, dm.widthPixels, dm.heightPixels)
            Background.post { done(index, bmp) }
        }
    }

    companion object {
        const val FADE_MS = 1200L
    }
}
