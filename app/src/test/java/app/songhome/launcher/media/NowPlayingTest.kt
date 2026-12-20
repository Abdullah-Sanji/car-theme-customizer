package app.songhome.launcher.media

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** NowPlaying over fake sessions; its "media thread" is the main looper here, so idleMain() runs it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class NowPlayingTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    class FakeHandle(override val key: Any, var meta: MediaMetadata?, var state: PlaybackState?) : MediaSessionHandle {
        var metadataReads = 0
        var stateReads = 0
        var listener: MediaSessionHandle.Listener? = null
        var unregistered = 0
        val calls = ArrayList<String>()
        override fun metadata(): MediaMetadata? { metadataReads++; return meta }
        override fun playbackState(): PlaybackState? { stateReads++; return state }
        override fun register(listener: MediaSessionHandle.Listener, handler: Handler) { this.listener = listener }
        override fun unregister() { unregistered++; listener = null }
        override fun play() { calls.add("play") }
        override fun pause() { calls.add("pause") }
        override fun next() { calls.add("next") }
        override fun previous() { calls.add("previous") }
    }

    class FakeSessions(var list: List<MediaSessionHandle> = emptyList(), var denied: Boolean = false) : MediaSessions {
        var onChanged: ((List<MediaSessionHandle>) -> Unit)? = null
        var stops = 0
        override fun start(handler: Handler, onChanged: (List<MediaSessionHandle>) -> Unit): List<MediaSessionHandle> {
            if (denied) throw SecurityException("no listener access")
            this.onChanged = onChanged
            return list
        }
        override fun stop() { stops++; onChanged = null }
    }

    private fun meta(title: String?, artist: String? = null, art: Bitmap? = null) = MediaMetadata.Builder().apply {
        title?.let { putString(MediaMetadata.METADATA_KEY_TITLE, it) }
        artist?.let { putString(MediaMetadata.METADATA_KEY_ARTIST, it) }
        art?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
    }.build()

    private fun state(s: Int, pos: Long = 0) = PlaybackState.Builder().setState(s, pos, 1f).build()

    private val seen = ArrayList<NowPlayingState>()

    private fun started(sessions: FakeSessions): NowPlaying {
        val np = NowPlaying(app, sessions, Looper.getMainLooper())
        np.start { seen.add(it) }
        TestSupport.idleMain()
        return np
    }

    @Test fun playingSessionIsPreferredOverMoreRecentPaused() {
        val paused = FakeHandle("a", meta("Paused song"), state(PlaybackState.STATE_PAUSED))
        val playing = FakeHandle("b", meta("Playing song", "Artist"), state(PlaybackState.STATE_PLAYING))
        started(FakeSessions(listOf(paused, playing)))
        assertEquals(NowPlayingState.Track("Playing song", "Artist", null, true), seen.last())
    }

    @Test fun mostRecentWhenNothingPlays() {
        val a = FakeHandle("a", meta("First"), state(PlaybackState.STATE_PAUSED))
        val b = FakeHandle("b", meta("Second"), state(PlaybackState.STATE_STOPPED))
        started(FakeSessions(listOf(a, b)))
        assertEquals("First", (seen.last() as NowPlayingState.Track).title)
        assertEquals(false, (seen.last() as NowPlayingState.Track).playing)
    }

    @Test fun securityExceptionIsNoAccess() {
        started(FakeSessions(denied = true))
        assertEquals(listOf<NowPlayingState>(NowPlayingState.NoAccess), seen)
    }

    @Test fun noSessionsIsIdle() {
        started(FakeSessions())
        assertEquals(listOf<NowPlayingState>(NowPlayingState.Idle), seen)
    }

    @Test fun nullMetadataIsNothingPlaying() {
        started(FakeSessions(listOf(FakeHandle("a", null, state(PlaybackState.STATE_PLAYING)))))
        assertEquals(NowPlayingState.Track("Nothing playing", "", null, true), seen.last())
    }

    @Test fun blankTitleShowsNothingPlaying() {
        started(FakeSessions(listOf(FakeHandle("a", meta("  "), state(PlaybackState.STATE_PLAYING)))))
        assertEquals("Nothing playing", (seen.last() as NowPlayingState.Track).title)
    }

    @Test fun stateOnlyCallbacksDoNotRefetchMetadata() {
        val h = FakeHandle("a", meta("Song"), state(PlaybackState.STATE_PLAYING))
        started(FakeSessions(listOf(h)))
        assertEquals(1, h.metadataReads)
        repeat(5) { h.listener!!.onState(state(PlaybackState.STATE_PLAYING, it * 1000L)) }
        h.listener!!.onState(state(PlaybackState.STATE_PAUSED))
        TestSupport.idleMain()
        assertEquals(1, h.metadataReads)
        assertEquals(1, h.stateReads)
        assertEquals(false, (seen.last() as NowPlayingState.Track).playing)
        // New metadata comes from the callback argument, still without a read.
        h.listener!!.onMetadata(meta("Next song"))
        TestSupport.idleMain()
        assertEquals("Next song", (seen.last() as NowPlayingState.Track).title)
        assertEquals(1, h.metadataReads)
    }

    @Test fun artIsScaledOncePerMetadata() {
        val big = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888)
        val h = FakeHandle("a", meta("Song", art = big), state(PlaybackState.STATE_PLAYING))
        started(FakeSessions(listOf(h)))
        val art = (seen.last() as NowPlayingState.Track).art
        assertNotNull(art)
        assertEquals(512, art!!.width)
        h.listener!!.onState(state(PlaybackState.STATE_PAUSED))
        TestSupport.idleMain()
        assertTrue("same scaled bitmap reused", (seen.last() as NowPlayingState.Track).art === art)
    }

    @Test fun sessionListChangesKeepKnownSessionsWithoutRereading() {
        val a = FakeHandle("a", meta("A"), state(PlaybackState.STATE_PAUSED))
        val sessions = FakeSessions(listOf(a))
        started(sessions)
        val b = FakeHandle("b", meta("B"), state(PlaybackState.STATE_PLAYING))
        sessions.onChanged!!(listOf(b, a))
        TestSupport.idleMain()
        assertEquals("B", (seen.last() as NowPlayingState.Track).title)
        assertEquals(1, a.metadataReads)
        sessions.onChanged!!(listOf(a))
        TestSupport.idleMain()
        assertEquals(1, b.unregistered)
        assertEquals("A", (seen.last() as NowPlayingState.Track).title)
    }

    @Test fun nothingDeliveredAfterStop() {
        val h = FakeHandle("a", meta("Song"), state(PlaybackState.STATE_PLAYING))
        val np = NowPlaying(app, FakeSessions(listOf(h)), Looper.getMainLooper())
        np.start { seen.add(it) }
        np.stop() // before the media thread ran: the connect is dropped, nothing published
        TestSupport.idleMain()
        assertTrue(seen.isEmpty())
    }

    @Test fun nothingDeliveredForPublishesQueuedBeforeStop() {
        val h = FakeHandle("a", meta("Song"), state(PlaybackState.STATE_PLAYING))
        val np = started(FakeSessions(listOf(h)))
        seen.clear()
        h.listener!!.onMetadata(meta("Other")) // queues a main-thread delivery
        np.stop()
        TestSupport.idleMain()
        assertTrue(seen.isEmpty())
    }

    @Test fun disconnectUnregistersEverything() {
        val a = FakeHandle("a", meta("A"), state(PlaybackState.STATE_PLAYING))
        val b = FakeHandle("b", meta("B"), state(PlaybackState.STATE_PAUSED))
        val sessions = FakeSessions(listOf(a, b))
        val np = started(sessions)
        np.stop()
        TestSupport.idleMain()
        assertEquals(1, a.unregistered)
        assertEquals(1, b.unregistered)
        assertNull(a.listener)
        assertTrue(sessions.stops >= 1)
        assertNull(sessions.onChanged)
    }

    @Test fun transportGoesToTheChosenSession() {
        val paused = FakeHandle("a", meta("A"), state(PlaybackState.STATE_PAUSED))
        val playing = FakeHandle("b", meta("B"), state(PlaybackState.STATE_PLAYING))
        val np = started(FakeSessions(listOf(paused, playing)))
        np.playPause()
        np.next()
        np.previous()
        TestSupport.idleMain()
        assertEquals(listOf("pause", "next", "previous"), playing.calls)
        assertTrue(paused.calls.isEmpty())
    }

    @Test fun restartAfterAccessGrantedReconnects() {
        val sessions = FakeSessions(denied = true)
        val np = started(sessions)
        np.stop()
        sessions.denied = false
        sessions.list = listOf(FakeHandle("a", meta("Song"), state(PlaybackState.STATE_PLAYING)))
        np.start { seen.add(it) }
        TestSupport.idleMain()
        assertEquals("Song", (seen.last() as NowPlayingState.Track).title)
    }
}
