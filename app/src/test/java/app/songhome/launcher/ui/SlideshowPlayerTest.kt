package app.songhome.launcher.ui

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Background
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class SlideshowPlayerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var activity: Activity
    private lateinit var main: ImageView
    private lateinit var next: ImageView
    private val events = ArrayList<String>()

    /** An ImageView that records what the player does to it, in order, across both views. */
    private inner class Rec(private val tag: String) : ImageView(app) {
        override fun setVisibility(visibility: Int) { events.add("$tag:vis${if (visibility == View.VISIBLE) "VISIBLE" else "GONE"}"); super.setVisibility(visibility) }
        override fun setImageBitmap(bm: Bitmap?) { events.add("$tag:bitmap${bm?.width}"); super.setImageBitmap(bm) }
        override fun setAlpha(alpha: Float) { events.add("$tag:alpha$alpha"); super.setAlpha(alpha) }
    }
    private lateinit var dir: File
    private var now = 0L
    private val decoded = ArrayList<String>()
    private val bitmaps = HashMap<String, Bitmap?>()
    private lateinit var player: SlideshowPlayer
    private val five = 5 * 60_000L

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        // Robolectric may run animations instantly; this test needs the fade to take its time.
        android.animation.ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(null, 1f)
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        main = Rec("main")
        next = Rec("next").apply { visibility = View.GONE }
        root.addView(main)
        root.addView(next)
        activity.setContentView(root)
        dir = tmp.newFolder("slideshow")
        for (i in 0..2) {
            val name = "slide-%02d.jpg".format(i)
            File(dir, name).writeText("x")
            bitmaps[name] = Bitmap.createBitmap(4 + i, 4, Bitmap.Config.ARGB_8888)
        }
        player = SlideshowPlayer(main, next, { now }, { path, _, _ ->
            val name = File(path).name
            decoded.add(name)
            bitmaps[name]
        })
    }

    @After fun tearDown() {
        player.stop()
        TestSupport.reset()
    }

    private fun shown(v: ImageView) = (v.drawable as? BitmapDrawable)?.bitmap
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun showsIndexForNow() {
        now = five // index 1 of 3
        player.start(dir, 5)
        assertNull("decode is off main: nothing yet", shown(main))
        idle()
        assertSame(bitmaps["slide-01.jpg"], shown(main))
        assertEquals(View.VISIBLE, main.visibility)
        assertEquals(View.GONE, next.visibility)
        assertEquals(listOf("slide-01.jpg"), decoded)
    }

    @Test fun changesAtBoundaryWithCrossfade() {
        now = five
        player.start(dir, 5)
        idle()
        events.clear()
        now = 2 * five + 10 // the timer fires a moment after the boundary
        idleFor(five + 2000) // the boundary, then the fade
        // slide-02 is 6 px wide: it fades in on `next` from 0, then main takes it over and `next` goes away.
        assertEquals(listOf("next:bitmap6", "next:alpha0.0", "next:visVISIBLE", "main:bitmap6", "next:visGONE"),
            events.filter { it in setOf("next:bitmap6", "next:alpha0.0", "next:visVISIBLE", "main:bitmap6", "next:visGONE") })
        assertSame(bitmaps["slide-02.jpg"], shown(main))
        assertEquals(View.GONE, next.visibility)
        // and it keeps going: the next boundary shows slide-00 (index 3 % 3)
        now = 3 * five + 10
        idleFor(five)
        assertSame(bitmaps["slide-00.jpg"], shown(main))
    }

    @Test fun stopCancelsTimerAndPendingDecode() {
        now = five
        player.start(dir, 5)
        player.stop() // the decode result is still queued
        idle()
        assertNull("a decode finishing after stop is ignored", shown(main))
        now = 2 * five + 10
        val before = decoded.size
        idleFor(60 * 60_000L)
        assertEquals("no timer fires after stop", before, decoded.size)
        assertNull(shown(main))
        assertEquals(View.GONE, next.visibility)
    }

    @Test fun stopWhileAChangeIsDecodingIgnoresIt() {
        now = five
        player.start(dir, 5)
        idle()
        // From here a decode waits in a queue, as on a slow stick.
        val queue = java.util.ArrayDeque<Runnable>()
        Background.executor = java.util.concurrent.Executor { queue.addLast(it) }
        now = 2 * five + 10
        idleFor(five)
        assertEquals("the change asked for its decode", 1, queue.size)
        player.stop()
        while (queue.isNotEmpty()) { val r = queue.removeFirst(); Thread { r.run() }.apply { start(); join() } }
        idleFor(2000)
        assertSame("main keeps what it had", bitmaps["slide-01.jpg"], shown(main))
        assertEquals(View.GONE, next.visibility)
        assertNull(shown(next))
    }

    @Test fun nullDecodeKeepsCurrent() {
        now = five
        player.start(dir, 5)
        idle()
        bitmaps["slide-02.jpg"] = null
        now = 2 * five + 10
        idleFor(five)
        idle()
        idleFor(2000)
        assertSame(bitmaps["slide-01.jpg"], shown(main))
        assertEquals(View.GONE, next.visibility)
    }

    @Test fun fewerThanTwoSlidesShowsNothing() {
        File(dir, "slide-02.jpg").delete()
        File(dir, "slide-01.jpg").delete()
        player.start(dir, 5)
        idle()
        assertNull(shown(main))
        assertTrue(decoded.isEmpty())
    }
}
