package app.songhome.launcher.ui.cards

import android.app.Activity
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.StartupState
import app.songhome.launcher.TestSupport
import app.songhome.launcher.ui.Style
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
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoFrameCardViewTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var activity: Activity
    private var now = 0L
    private val decoded = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val decodeThreads = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
    private val made = ArrayList<Bitmap>()

    @Before fun setUp() {
        Style.resetForTest()
        TestSupport.syncBackground()
        activity = TestSupport.setUp(Activity::class.java).get()
        PhotoFrameCardView.decodeSeam = { f, _ ->
            decoded.add(f.name)
            decodeThreads.add(android.os.Looper.getMainLooper().thread === Thread.currentThread())
            Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).also { made.add(it) }
        }
    }

    @After fun tearDown() { PhotoFrameCardView.resetForTest(); TestSupport.reset() }

    private fun frame(n: Int): File {
        val d = File(tmp.root, "abcd1234").apply { mkdirs() }
        repeat(n) { File(d, "slide-%02d.jpg".format(it)).writeText("x") }
        return d
    }

    private fun card(dir: File?, seconds: Int = 60, state: StartupState = StartupState.NORMAL): PhotoFrameCardView {
        val v = PhotoFrameCardView(activity, dir, seconds, state) { now }
        activity.setContentView(FrameLayout(activity).apply { addView(v, 400, 400) })
        TestSupport.idleMain()
        return v
    }

    private fun texts(v: View): List<String> =
        if (v is TextView && v.visibility == View.VISIBLE) listOf(v.text.toString())
        else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    private fun idleFor(ms: Long) = shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun emptyShowsHint() {
        val v = card(null)
        assertEquals("No photos yet. Long-press, then Edit photos.", v.hint.text.toString())
        assertEquals(View.VISIBLE, v.hint.visibility)
        assertTrue(decoded.isEmpty())
    }

    @Test fun safeModePausedNoDecode() {
        val v = card(frame(3), state = StartupState.SAFE_MODE)
        idleFor(200_000)
        assertTrue(decoded.isEmpty())
        assertEquals(listOf("Photos are paused in safe mode"), texts(v))
        v.setState(StartupState.NORMAL)
        TestSupport.idleMain()
        assertEquals(1, decoded.size)
    }

    @Test fun indexFromClock() {
        assertEquals(0, PhotoFrameCardView.index(0, 60, 3))
        assertEquals(1, PhotoFrameCardView.index(60_000, 60, 3))
        assertEquals(0, PhotoFrameCardView.index(180_000, 60, 3))
        assertEquals(2, PhotoFrameCardView.index(179_999, 60, 3))
    }

    @Test fun showsClockIndexAtStart() {
        now = 60_000
        val v = card(frame(3))
        assertEquals(1, v.shownIndex())
        assertEquals(listOf("slide-01.jpg"), decoded.toList())
        assertEquals(1, v.bitmapsHeld())
    }

    /** Decode on the calling (main) thread so the posts come from the looper's own thread and time is exact. */
    private fun inlineBackground() { Background.executor = java.util.concurrent.Executor { it.run() } }

    @Test fun crossfadeAtBoundary() {
        inlineBackground()
        assertEquals(800L, PhotoFrameCardView.FADE_MS)
        now = 0
        val v = card(frame(3))
        assertEquals(0, v.shownIndex())
        now = 60_000
        idleFor(60_000)
        idleFor(1)
        assertEquals(View.VISIBLE, v.nextImage.visibility)
        assertEquals(0, v.shownIndex())
        assertEquals(2, v.bitmapsHeld())
        idleFor(798)
        assertEquals(View.VISIBLE, v.nextImage.visibility)
        idleFor(2)
        assertEquals(1, v.shownIndex())
        assertEquals(View.INVISIBLE, v.nextImage.visibility)
        assertEquals(1, v.bitmapsHeld())
    }

    @Test fun atMostTwoBitmaps() {
        inlineBackground()
        val v = card(frame(5), seconds = 10)
        var peak = v.bitmapsHeld()
        repeat(12) {
            now += 10_000
            idleFor(10_000)
            peak = maxOf(peak, v.bitmapsHeld())
            repeat(20) { idleFor(50); peak = maxOf(peak, v.bitmapsHeld()) }
        }
        assertTrue("peak $peak", peak <= 2)
        assertTrue(decoded.size > 5)
    }

    @Test fun stopsWhenNotShown() {
        inlineBackground()
        val v = card(frame(3))
        assertTrue(v.pendingForTest())
        v.visibility = View.INVISIBLE
        assertFalse(v.pendingForTest())
        val before = decoded.size
        now += 600_000
        idleFor(600_000)
        assertEquals(before, decoded.size)
        v.visibility = View.VISIBLE
        idleFor(1000)
        assertTrue(v.pendingForTest())
        assertEquals(PhotoFrameCardView.index(now, 60, 3), v.shownIndex())
    }

    @Test fun stopsWhenAnAncestorIsHidden() {
        inlineBackground()
        val v = card(frame(3))
        assertTrue(v.pendingForTest())
        val parent = v.parent as View
        parent.visibility = View.INVISIBLE // off-screen pager page / idle clock covering Home
        assertFalse(v.pendingForTest())
        val before = decoded.size
        now += 600_000
        idleFor(600_000)
        assertEquals(before, decoded.size)
        parent.visibility = View.VISIBLE
        idleFor(1000)
        assertTrue(v.pendingForTest())
    }

    @Test fun decodeOffMain() {
        card(frame(3))
        assertTrue(decodeThreads.isNotEmpty())
        assertTrue(decodeThreads.none { it })
    }
}
