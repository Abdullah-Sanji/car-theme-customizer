package app.songhome.launcher.media

import app.songhome.launcher.R
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.ui.dp

/** What the music card shows. */
sealed class NowPlayingState {
    /** Notification access not granted: Android hides other apps' media sessions. */
    object NoAccess : NowPlayingState()

    /** Access granted, no media session. */
    object Idle : NowPlayingState()

    data class Track(
        val title: String,
        val artist: String,
        val art: Bitmap?,
        val playing: Boolean,
        val source: SourceApp? = null,
        val positionMs: Long = -1,
        val durationMs: Long = 0,
        val positionAt: Long = 0,
        val speed: Float = 1f,
    ) : NowPlayingState()
}

/** The app that owns a media session; [component] is its launcher activity (null if it has none). */
data class SourceApp(val pkg: String, val label: String, val component: String?, val icon: Bitmap?)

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
 * [MediaSource] over the active media sessions. Every session call runs on one shared background thread
 * (a controller call is a binder call into the playing app, often a BYD app, which must never be able to
 * stall the UI thread). Metadata and playback state are read once per session and then taken from the
 * callbacks, so position updates cause no further binder calls or art work.
 */
class NowPlaying(
    context: Context,
    private val sessions: MediaSessions = SystemMediaSessions(context),
    looper: Looper = mediaLooper(),
    private val apps: (String) -> SourceApp? = { pkg -> catalogSource(context, pkg) },
) : MediaSource {
    private val handler = Handler(looper)
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var generation = 0
    @Volatile private var listener: ((NowPlayingState) -> Unit)? = null

    // Media thread only:
    private var connected = false
    private val tracked = ArrayList<Tracked>()
    private var current: Tracked? = null
    private var last: NowPlayingState? = null
    private var artSource: MediaMetadata? = null
    private var artScaled: Bitmap? = null
    private val sourceCache = HashMap<String, SourceApp?>()

    /** One session with its last known metadata and state. */
    private inner class Tracked(val handle: MediaSessionHandle) : MediaSessionHandle.Listener {
        var metadata: MediaMetadata? = null
        var state: PlaybackState? = null
        var destroyed = false

        val playing: Boolean
            get() = state?.state == PlaybackState.STATE_PLAYING || state?.state == PlaybackState.STATE_BUFFERING

        override fun onMetadata(metadata: MediaMetadata?) { this.metadata = metadata; recompute() }
        override fun onState(state: PlaybackState?) { this.state = state; recompute() }
        override fun onDestroyed() { destroyed = true; recompute() }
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

    override fun playPause() = transport { t -> if (t.playing) t.handle.pause() else t.handle.play() }

    override fun next() = transport { it.handle.next() }

    override fun previous() = transport { it.handle.previous() }

    private fun transport(action: (Tracked) -> Unit) {
        handler.post {
            val t = current ?: return@post
            try { action(t) } catch (e: RuntimeException) { /* the media app went away */ }
        }
    }

    private fun connect() {
        disconnect()
        try {
            val list = sessions.start(handler) { if (connected) onSessions(it) }
            connected = true
            onSessions(list)
        } catch (e: SecurityException) {
            publish(NowPlayingState.NoAccess)
        } catch (e: RuntimeException) {
            publish(NowPlayingState.Idle)
        }
    }

    private fun disconnect() {
        connected = false
        try { sessions.stop() } catch (e: RuntimeException) { }
        tracked.forEach { safeUnregister(it.handle) }
        tracked.clear()
        current = null
        last = null
        artSource = null
        artScaled = null
        sourceCache.clear()
    }

    private fun onSessions(list: List<MediaSessionHandle>) {
        val old = tracked.associateBy { it.handle.key }
        val next = ArrayList<Tracked>()
        for (h in list) {
            val keep = old[h.key]
            if (keep != null && !keep.destroyed) {
                next.add(keep)
                continue
            }
            val t = Tracked(h)
            try {
                t.metadata = h.metadata()
                t.state = h.playbackState()
                h.register(t, handler)
                next.add(t)
            } catch (e: RuntimeException) {
                safeUnregister(h)
            }
        }
        val kept = next.toSet()
        tracked.filter { it !in kept }.forEach { safeUnregister(it.handle) }
        tracked.clear()
        tracked.addAll(next)
        recompute()
    }

    private fun recompute() {
        if (!connected) return
        val live = tracked.filter { !it.destroyed }
        val pick = live.firstOrNull { it.state?.state == PlaybackState.STATE_PLAYING } ?: live.firstOrNull()
        current = pick
        if (pick == null) return publish(NowPlayingState.Idle)
        val meta = pick.metadata
        val title = meta?.text(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            ?: meta?.text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.takeIf { it.isNotBlank() } ?: ""
        val artist = meta?.text(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: meta?.text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 } ?: 0L
        val st = pick.state
        publish(
            NowPlayingState.Track(
                title, artist, art(meta), pick.playing, sourceOf(pick),
                positionMs = st?.position ?: -1, durationMs = duration,
                positionAt = st?.lastPositionUpdateTime ?: 0, speed = st?.playbackSpeed ?: 1f,
            ),
        )
    }

    /** Resolved once per package on the media thread (package manager work). */
    private fun sourceOf(t: Tracked): SourceApp? {
        val pkg = try { t.handle.packageName() } catch (e: RuntimeException) { null } ?: return null
        if (sourceCache.containsKey(pkg)) return sourceCache[pkg]
        val app = try { apps(pkg) } catch (e: RuntimeException) { null }
        sourceCache[pkg] = app
        return app
    }

    /** Scaled to at most [MAX_ART_PX]; recomputed only when the metadata object changes. */
    private fun art(meta: MediaMetadata?): Bitmap? {
        if (meta == null) return null
        if (meta === artSource) return artScaled
        val src = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        artSource = meta
        artScaled = src?.let { scaleArt(it) }
        return artScaled
    }

    private fun publish(state: NowPlayingState) {
        if (state == last) return
        last = state
        val g = generation
        main.post { if (g == generation) listener?.invoke(state) }
    }

    private fun safeUnregister(h: MediaSessionHandle) {
        try { h.unregister() } catch (e: RuntimeException) { }
    }

    private fun MediaMetadata.text(key: String): String? = getText(key)?.toString()?.takeIf { it.isNotBlank() }

    companion object {
        const val MAX_ART_PX = 512
        /** Shown by the music card when a session has no title (the state carries a blank title). */
        val NO_TITLE = R.string.music_nothing_playing

        @Volatile private var thread: HandlerThread? = null

        private fun mediaLooper(): Looper = synchronized(this) {
            (thread ?: HandlerThread("songhome-media").apply { start() }.also { thread = it }).looper
        }

        private fun catalogSource(context: Context, pkg: String): SourceApp = try {
            val catalog = AppCatalog.get(context)
            val component = catalog.launchComponent(pkg)
            if (component == null) {
                SourceApp(pkg, pkg, null, null)
            } else {
                SourceApp(pkg, catalog.label(component), component, catalog.iconBlocking(component, context.dp(48f).toInt()))
            }
        } catch (e: RuntimeException) {
            SourceApp(pkg, pkg, null, null)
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
