package app.songhome.launcher.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper

/** What the music card shows. */
sealed class NowPlayingState {
    /** Notification access not granted: Android hides other apps' media sessions. */
    object NoAccess : NowPlayingState()

    /** Access granted, no media session. */
    object Idle : NowPlayingState()

    data class Track(val title: String, val artist: String, val art: Bitmap?, val playing: Boolean) : NowPlayingState()
}

/** The music card's view of media playback; tests feed states through a fake. */
interface MediaSource {
    /** [listener] is called on the UI thread with every new state until [stop]. */
    fun start(listener: (NowPlayingState) -> Unit)
    fun stop()
    fun playPause()
    fun next()
    fun previous()
}

/**
 * [MediaSource] over the system's active media sessions. Every MediaSessionManager / MediaController call
 * runs on one shared background thread: a controller call is a binder call into the playing app (often a
 * BYD app), which must never be able to stall the UI thread.
 */
class NowPlaying(context: Context) : MediaSource {
    private val ctx = context.applicationContext
    private val handler = Handler(mediaLooper())
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var generation = 0
    @Volatile private var listener: ((NowPlayingState) -> Unit)? = null

    // Media thread only:
    private var manager: MediaSessionManager? = null
    private val controllers = ArrayList<MediaController>()
    private var current: MediaController? = null
    private var currentPlaying = false
    private var last: NowPlayingState? = null
    private var artKey: String? = null
    private var artScaled: Bitmap? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        onSessions(list ?: emptyList())
    }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = recompute()
        override fun onMetadataChanged(metadata: MediaMetadata?) = recompute()
        override fun onSessionDestroyed() = recompute()
    }

    override fun start(listener: (NowPlayingState) -> Unit) {
        val g = ++generation
        this.listener = listener
        handler.post { if (g == generation) connect() }
    }

    override fun stop() {
        generation++
        listener = null
        handler.post { disconnect() }
    }

    override fun playPause() = transport { c ->
        if (currentPlaying) c.transportControls.pause() else c.transportControls.play()
    }

    override fun next() = transport { it.transportControls.skipToNext() }

    override fun previous() = transport { it.transportControls.skipToPrevious() }

    private fun transport(action: (MediaController) -> Unit) {
        handler.post {
            val c = current ?: return@post
            try { action(c) } catch (e: RuntimeException) { /* the media app went away */ }
        }
    }

    private fun connect() {
        disconnect()
        val msm = ctx.getSystemService(MediaSessionManager::class.java) ?: return publish(NowPlayingState.Idle)
        val cn = ComponentName(ctx, MediaListenerService::class.java)
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, cn, handler)
            manager = msm
            onSessions(msm.getActiveSessions(cn))
        } catch (e: SecurityException) {
            publish(NowPlayingState.NoAccess)
        } catch (e: RuntimeException) {
            publish(NowPlayingState.Idle)
        }
    }

    private fun disconnect() {
        try { manager?.removeOnActiveSessionsChangedListener(sessionsListener) } catch (e: RuntimeException) { }
        manager = null
        controllers.forEach { safeUnregister(it) }
        controllers.clear()
        current = null
        last = null
    }

    private fun onSessions(list: List<MediaController>) {
        controllers.forEach { safeUnregister(it) }
        controllers.clear()
        for (c in list) {
            try {
                c.registerCallback(callback, handler)
                controllers.add(c)
            } catch (e: RuntimeException) { }
        }
        recompute()
    }

    private fun recompute() {
        if (manager == null) return // stopped
        val states = controllers.map { c -> c to (try { c.playbackState?.state } catch (e: RuntimeException) { null }) }
        val pick = states.firstOrNull { it.second == PlaybackState.STATE_PLAYING } ?: states.firstOrNull()
        if (pick == null) {
            current = null
            currentPlaying = false
            return publish(NowPlayingState.Idle)
        }
        val (c, state) = pick
        current = c
        currentPlaying = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
        val meta = try { c.metadata } catch (e: RuntimeException) { null }
        val title = meta?.text(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "Unknown title"
        val artist = meta?.text(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: meta?.text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        publish(NowPlayingState.Track(title, artist, art(meta, title, artist), currentPlaying))
    }

    /** Scaled to at most [MAX_ART_PX], reused while the track stays the same. */
    private fun art(meta: MediaMetadata?, title: String, artist: String): Bitmap? {
        val src = meta?.let {
            it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: it.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: it.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        } ?: return null.also { artKey = null; artScaled = null }
        val key = "$title\u0000$artist\u0000${src.width}x${src.height}"
        if (key == artKey) artScaled?.let { return it }
        artKey = key
        artScaled = scaleArt(src)
        return artScaled
    }

    private fun publish(state: NowPlayingState) {
        if (state == last) return
        last = state
        val g = generation
        main.post { if (g == generation) listener?.invoke(state) }
    }

    private fun safeUnregister(c: MediaController) {
        try { c.unregisterCallback(callback) } catch (e: RuntimeException) { }
    }

    private fun MediaMetadata.text(key: String): String? = getText(key)?.toString()?.takeIf { it.isNotBlank() }

    companion object {
        const val MAX_ART_PX = 512

        @Volatile private var thread: HandlerThread? = null

        private fun mediaLooper(): Looper = synchronized(this) {
            (thread ?: HandlerThread("songhome-media").apply { start() }.also { thread = it }).looper
        }

        /** Never upscales; keeps aspect ratio. Off the UI thread. */
        fun scaleArt(src: Bitmap, max: Int = MAX_ART_PX): Bitmap {
            val longest = maxOf(src.width, src.height)
            if (longest <= max) return src
            val f = max.toFloat() / longest
            return Bitmap.createScaledBitmap(src, maxOf(1, Math.round(src.width * f)), maxOf(1, Math.round(src.height * f)), true)
        }

        /** Test seam for the music card. */
        @Volatile
        var factory: (Context) -> MediaSource = { NowPlaying(it) }
    }
}
