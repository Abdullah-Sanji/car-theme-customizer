package app.songhome.launcher.ui.cards

import android.app.Activity
import android.graphics.Bitmap
import android.view.View
import android.widget.FrameLayout
import app.songhome.launcher.FakeMediaSource
import app.songhome.launcher.SettingsActivity
import app.songhome.launcher.TestSupport
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.media.NowPlayingState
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
}
