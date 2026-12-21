package app.songhome.launcher.ui.cards

import app.songhome.launcher.ui.IconSize
import app.songhome.launcher.ui.TextSize
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.Font
import android.app.Activity
import android.graphics.Bitmap
import android.view.View
import android.widget.FrameLayout
import app.songhome.launcher.FakeMediaSource
import app.songhome.launcher.SettingsActivity
import app.songhome.launcher.TestSupport
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.media.NowPlayingState
import app.songhome.launcher.media.SourceApp
import android.os.Looper
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class MusicCardViewTest {
    private lateinit var activity: Activity
    private val source = FakeMediaSource()
    private lateinit var card: MusicCardView

    @Before fun setUp() {
        activity = TestSupport.setUp(Activity::class.java).get()
        card = MusicCardView(activity, source)
        // Default landscape music card: 3x2 cells = 687 x 420 px.
        activity.setContentView(FrameLayout(activity).apply { addView(card, 687, 420) })
        TestSupport.idleMain()
        // Robolectric never reports the window as visible (stays GONE); do what the system does on show.
        assertEquals(0, source.started)
        activity.window.decorView.dispatchWindowVisibilityChanged(View.VISIBLE)
    }

    @After fun tearDown() = TestSupport.reset()

    @Test fun trackWithoutTitleShowsNothingPlayingWithControlsEnabled() {
        source.emit(NowPlayingState.Track("Nothing playing", "", null, false))
        assertEquals("Nothing playing", card.title.text.toString())
        assertTrue(card.playPause.isEnabled)
        assertEquals(1f, card.playPause.alpha, 0f)
    }

    @Test fun blankTitleShowsNothingPlayingFromResources() {
        source.emit(NowPlayingState.Track("", "", null, false))
        assertEquals(activity.getString(MusicCardView.IDLE), card.title.text.toString())
        assertEquals("Nothing playing", card.title.text.toString())
    }

    @Test fun idleShowsNothingPlaying() {
        source.emit(NowPlayingState.Idle)
        assertEquals("Nothing playing", card.title.text.toString())
    }

    @Test fun startsAndStopsWithTheWindow() {
        assertEquals(1, source.started)
        (card.parent as FrameLayout).removeView(card)
        assertEquals(1, source.stopped)
    }

    @Test fun pausesWhileWindowHiddenAndResumesWhenVisible() {
        assertTrue(card.running)
        card.dispatchWindowVisibilityChanged(View.GONE)
        assertEquals(1, source.stopped)
        assertFalse(card.running)
        card.dispatchWindowVisibilityChanged(View.VISIBLE)
        assertEquals(2, source.started)
        card.dispatchWindowVisibilityChanged(View.VISIBLE) // no double start
        assertEquals(2, source.started)
    }

    @Test fun leavesNoAccessWhenVisibleAgainAfterAccessGranted() {
        source.emit(NowPlayingState.NoAccess)
        assertEquals(View.VISIBLE, card.hint.visibility)
        // The user opens Settings (Home hidden), grants access, comes back.
        card.dispatchWindowVisibilityChanged(View.GONE)
        card.dispatchWindowVisibilityChanged(View.VISIBLE)
        assertEquals(2, source.started)
        source.emit(NowPlayingState.Track("Song", "Artist", null, playing = true))
        assertEquals(View.GONE, card.hint.visibility)
        assertEquals("Song", card.title.text.toString())
    }

    @Test fun noAccessShowsHint() {
        source.emit(NowPlayingState.NoAccess)
        TestSupport.idleMain()
        assertEquals(View.VISIBLE, card.hint.visibility)
        assertEquals("Enable music access in Song Home Settings", card.hint.text.toString())
        assertEquals(View.GONE, card.playPause.visibility)
        assertEquals(View.GONE, card.title.visibility)
        card.performClick()
        assertEquals(SettingsActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
    }

    @Test fun playingStateShowsTitleAndArtist() {
        val art = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        source.emit(NowPlayingState.Track("Ya Rayah", "Rachid Taha", art, playing = true))
        TestSupport.idleMain()
        assertEquals("Ya Rayah", card.title.text.toString())
        assertEquals("Rachid Taha", card.artist.text.toString())
        assertEquals(View.VISIBLE, card.artist.visibility)
        assertEquals(View.GONE, card.hint.visibility)
        assertEquals("Pause", card.playPause.contentDescription)
        assertTrue(card.playPause.isEnabled)
    }

    @Test fun pausedStateOffersPlay() {
        source.emit(NowPlayingState.Track("A", "B", null, playing = false))
        assertEquals("Play", card.playPause.contentDescription)
    }

    @Test fun idleShowsNothingPlayingWithDisabledButtons() {
        source.emit(NowPlayingState.Idle)
        assertEquals("Nothing playing", card.title.text.toString())
        assertEquals(View.GONE, card.artist.visibility)
        assertFalse(card.playPause.isEnabled)
    }

    @Test fun buttonsCallTheTransport() {
        source.emit(NowPlayingState.Track("A", "B", null, playing = true))
        card.playPause.performClick()
        card.next.performClick()
        card.previous.performClick()
        assertEquals(listOf("playPause", "next", "previous"), source.calls)
    }

    @Test fun touchTargetsAreAtLeast64dpAndInsideTheCard() {
        source.emit(NowPlayingState.Track("A long title that will not fit in the card at all", "B", null, playing = true))
        TestSupport.idleMain()
        val min = (64 * activity.resources.displayMetrics.density).toInt()
        for (b in listOf(card.previous, card.playPause, card.next)) {
            assertTrue("${b.contentDescription} ${b.width}", b.width >= min && b.height >= min)
            assertTrue(b.left >= 0 && b.right <= card.width && b.top >= 0 && b.bottom <= card.height)
        }
        assertTrue(card.title.right <= card.width)
        assertTrue("art is square", card.art.width == card.art.height && card.art.width > 0)
    }

    @Test fun largeArtIsScaledTo512() {
        val big = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        val scaled = NowPlaying.scaleArt(big)
        assertEquals(512, scaled.width)
        assertEquals(341, scaled.height)
        val small = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        assertSame(small, NowPlaying.scaleArt(small))
    }

    private fun cardOfSize(w: Int, h: Int, state: NowPlayingState): MusicCardView {
        val c = MusicCardView(activity, FakeMediaSource())
        activity.setContentView(FrameLayout(activity).apply { addView(c, w, h) })
        TestSupport.idleMain()
        c.render(state)
        c.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        c.layout(0, 0, w, h)
        return c
    }

    @Test fun narrowMusicCardUsesCompactLayoutWithFullWidthControls() {
        // 2x2 landscape Frame cell on the 1920x1080 car screen is about 450 x 330 px.
        val c = cardOfSize(450, 330, NowPlayingState.Track("A fairly long song title indeed", "Some Artist", null, playing = true))
        val min = (64 * activity.resources.displayMetrics.density).toInt()
        for (b in listOf(c.previous, c.playPause, c.next)) {
            assertEquals(View.VISIBLE, b.visibility)
            assertTrue("${b.contentDescription} ${b.width}x${b.height}", b.width >= min && b.height >= min)
            assertTrue(b.left >= 0 && b.right <= c.width && b.top >= 0 && b.bottom <= c.height)
        }
        assertTrue(c.previous.right <= c.playPause.left && c.playPause.right <= c.next.left)
        assertTrue("controls span the card", c.next.right - c.previous.left > c.width * 0.8)
        assertTrue(c.title.bottom <= c.previous.top)
        assertTrue(c.title.right <= c.width)
        assertTrue(c.art.visibility == View.GONE || c.art.width <= (96 * activity.resources.displayMetrics.density).toInt())
        val hinted = cardOfSize(450, 330, NowPlayingState.NoAccess)
        assertEquals(View.GONE, hinted.art.visibility)
        assertTrue(hinted.hint.visibility == View.VISIBLE && hinted.hint.maxLines == 3 && hinted.hint.left <= 40)
        assertTrue(hinted.hint.right <= 450)
    }

    @Test fun wideMusicCardKeepsNormalLayout() {
        val c = cardOfSize(1000, 420, NowPlayingState.Track("Title", "Artist", null, playing = true))
        assertEquals(View.VISIBLE, c.art.visibility)
        assertTrue(c.art.right <= c.title.left)
        assertTrue(c.previous.width == c.previous.height)
    }

    // ---- rich layout (v0.4) ----
    private val density get() = activity.resources.displayMetrics.density
    private fun dpx(v: Int) = (v * density).toInt()
    private val src = SourceApp("com.music", "Music Player", "com.music/com.music.Main", null)

    private fun track(
        playing: Boolean = true, duration: Long = 225000, position: Long = 83000, source: SourceApp? = src,
        positionAt: Long = 0, artist: String = "Artist",
    ) = NowPlayingState.Track("Title", artist, null, playing, source, position, duration, positionAt, 1f)

    private var now = 0L

    private fun richCard(w: Int, h: Int, state: NowPlayingState, visible: Boolean = false): MusicCardView {
        val c = MusicCardView(activity, FakeMediaSource()) { now }
        activity.setContentView(FrameLayout(activity).apply { addView(c, w, h) })
        TestSupport.idleMain()
        if (visible) activity.window.decorView.dispatchWindowVisibilityChanged(View.VISIBLE)
        c.render(state)
        c.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        c.layout(0, 0, w, h)
        return c
    }

    @Test fun richLayoutOnBigCard() {
        val w = 1100; val h = 540
        val c = richCard(w, h, track())
        assertTrue(c.rich)
        for (v in listOf(c.sourceLabel, c.sourceIcon, c.progress, c.times)) assertEquals(View.VISIBLE, v.visibility)
        assertEquals("Music Player", c.sourceLabel.text.toString())
        assertEquals("1:23 / 3:45", c.times.text.toString())
        for (b in listOf(c.previous, c.playPause, c.next)) assertEquals(dpx(80), b.width)
        assertTrue(c.art.width <= 0.4f * w)
        assertEquals(c.art.width, c.art.height)
        for (v in listOf(c.art, c.sourceIcon, c.sourceLabel, c.title, c.artist, c.progress, c.times, c.previous, c.playPause, c.next)) {
            assertTrue("$v ${v.left},${v.top},${v.right},${v.bottom}", v.left >= 0 && v.top >= 0 && v.right <= w && v.bottom <= h)
        }
        assertTrue(c.sourceLabel.bottom <= c.title.top && c.title.bottom <= c.artist.top && c.artist.bottom <= c.progress.top)
        assertTrue(c.progress.bottom <= c.times.top && c.times.bottom <= c.previous.top)
        assertEquals(dpx(6), c.progress.height)
    }

    @Test fun smallCardsKeepV031Look() {
        for ((w, h) in listOf(450 to 330, 1500 to 270)) { // 2x2 and 5x1 landscape (1500x270 px is 1000x180 dp)
            val c = richCard(w, h, track())
            assertFalse("$w x $h", c.rich)
            for (v in listOf(c.sourceLabel, c.sourceIcon, c.progress, c.times)) assertEquals(View.GONE, v.visibility)
            val min = dpx(64)
            for (b in listOf(c.previous, c.playPause, c.next)) assertTrue(b.width >= min && b.height >= min)
        }
    }

    @Test fun noDurationHidesProgress() {
        val c = richCard(1100, 540, track(duration = 0))
        assertTrue(c.rich)
        assertEquals(View.GONE, c.progress.visibility)
        assertEquals(View.GONE, c.times.visibility)
        assertEquals(View.VISIBLE, c.sourceLabel.visibility)
    }

    @Test fun unknownPositionHidesProgressAndTimes() {
        val c = richCard(1100, 540, track(position = -1), visible = true)
        assertTrue(c.rich)
        assertEquals(View.GONE, c.progress.visibility)
        assertEquals(View.GONE, c.times.visibility)
        assertEquals(View.VISIBLE, c.sourceLabel.visibility)
    }

    @Test fun timeTickDoesNotRequestLayout() {
        now = 100_000
        val c = richCard(1100, 540, track(position = 10_000, positionAt = 100_000), visible = true)
        assertFalse(c.isLayoutRequested)
        now += 5000
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertEquals("0:15 / 3:45", c.times.text.toString())
        assertFalse("tick must not relayout", c.isLayoutRequested)
        assertFalse(c.times.isLayoutRequested)
    }

    @Test fun noSourceHidesSourceRow() {
        val c = richCard(1100, 540, track(source = null))
        assertEquals(View.GONE, c.sourceLabel.visibility)
        assertEquals(View.GONE, c.sourceIcon.visibility)
    }

    @Test fun shortColumnDropsSourceThenTimesThenArtist() {
        val full = richCard(1100, 540, track())
        assertTrue(full.sourceLabel.visibility == View.VISIBLE && full.times.visibility == View.VISIBLE && full.artist.visibility == View.VISIBLE)
        var sawSourceGone = false
        var h = 540
        while (h >= dpx(220)) {
            val c = richCard(1100, h, track())
            assertTrue("h=$h rich", c.rich)
            assertEquals("h=$h buttons", View.VISIBLE, c.playPause.visibility)
            assertTrue("h=$h buttons ${c.playPause.height}", c.playPause.height >= dpx(64) && c.playPause.bottom <= h)
            if (c.sourceLabel.visibility == View.VISIBLE) assertEquals("h=$h source implies times", View.VISIBLE, c.times.visibility)
            if (c.times.visibility == View.VISIBLE) assertEquals("h=$h times implies artist", View.VISIBLE, c.artist.visibility)
            if (c.sourceLabel.visibility == View.GONE) sawSourceGone = true
            h -= 6
        }
        assertTrue(sawSourceGone)
        val shortest = richCard(1100, dpx(220), track())
        assertEquals(View.GONE, shortest.sourceLabel.visibility)
        assertEquals(View.VISIBLE, shortest.title.visibility)
    }

    @Test fun progressMovesWhilePlaying() {
        now = 100_000
        val c = richCard(1100, 540, track(position = 10_000, positionAt = 100_000), visible = true)
        assertEquals("0:10 / 3:45", c.times.text.toString())
        now += 5000
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertEquals("0:15 / 3:45", c.times.text.toString())
        assertEquals(15_000f / 225_000f, c.progress.fraction, 0.001f)
    }

    @Test fun pausedTrackDoesNotTick() {
        now = 100_000
        val c = richCard(1100, 540, track(playing = false, position = 10_000, positionAt = 100_000), visible = true)
        now += 5000
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS)
        assertEquals("0:10 / 3:45", c.times.text.toString())
    }

    @Test fun tickerStopsWhenNotRunning() {
        now = 100_000
        val c = richCard(1100, 540, track(position = 10_000, positionAt = 100_000), visible = true)
        c.dispatchWindowVisibilityChanged(View.GONE)
        now += 5000
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS)
        assertEquals("0:10 / 3:45", c.times.text.toString())
        c.dispatchWindowVisibilityChanged(View.VISIBLE)
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertEquals("0:15 / 3:45", c.times.text.toString())
    }

    @Test fun positionNowClampsAndExtrapolates() {
        val c = richCard(1100, 540, track())
        now = 1000
        assertEquals(-1L, c.positionNow(track(position = -1)))
        assertEquals(4000L, c.positionNow(track(position = 3000, positionAt = 500).copy(speed = 2f)))
        assertEquals(225000L, c.positionNow(track(position = 224_000, positionAt = 0)))
        assertEquals(224_000L, c.positionNow(track(playing = false, position = 224_000, positionAt = 0)))
    }

    @Test fun formatTime() {
        assertEquals("0:00", MusicCardView.formatTime(0))
        assertEquals("1:23", MusicCardView.formatTime(83000))
        assertEquals("1:02:05", MusicCardView.formatTime(3_725_000))
    }

    @Test fun tapArtOpensSourceApp() {
        val c = richCard(1100, 540, track())
        c.art.performClick()
        assertEquals("com.music", shadowOf(activity).nextStartedActivity.component?.packageName)
        c.sourceLabel.performClick()
        assertEquals("com.music/com.music.Main", shadowOf(activity).nextStartedActivity.component?.flattenToString())
    }

    @Test fun tapArtWithoutSourceDoesNothing() {
        val c = richCard(1100, 540, track(source = null))
        c.art.performClick()
        assertEquals(null, shadowOf(activity).nextStartedActivity)
    }

    private fun sized(w: Int, h: Int, state: NowPlayingState? = null): MusicCardView {
        val src = FakeMediaSource()
        val v = MusicCardView(activity, src)
        activity.setContentView(FrameLayout(activity).apply { addView(v, w, h) })
        TestSupport.idleMain()
        activity.window.decorView.dispatchWindowVisibilityChanged(View.VISIBLE)
        if (state != null) { src.emit(state); TestSupport.idleMain() }
        return v
    }

    private val playing = NowPlayingState.Track(
        "A fairly long song title for the test", "An artist with a long name", null, true, null, 30_000, 200_000, 0, 1f,
    )

    @Test fun fontAppliesToCardText() {
        Style.font = Font.SERIF
        val v = sized(687, 420, playing)
        val ts = StyleCheck.visibleTexts(v)
        assertTrue(ts.size >= 2)
        for (t in ts) assertEquals("serif", StyleCheck.family(t.typeface))
    }

    @Test fun defaultFontKeepsMediumTitle() {
        assertEquals("sans-serif-medium", StyleCheck.family(card.title.typeface))
    }

    @Test fun extraLargeTextStaysInsideCard() {
        Style.textSize = TextSize.XLARGE
        for ((w, h) in listOf(210 to 200, 240 to 200)) {
            StyleCheck.assertChildrenInside(sized(w, h))
            StyleCheck.assertChildrenInside(sized(w, h, playing))
        }
        for ((w, h) in listOf(687 to 420, 924 to 198, 1200 to 420)) StyleCheck.assertChildrenInside(sized(w, h, playing))
    }
}
