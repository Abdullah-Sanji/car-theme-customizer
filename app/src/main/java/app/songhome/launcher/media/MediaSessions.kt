package app.songhome.launcher.media

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler

/** The system's active media sessions, behind an interface so [NowPlaying] can be tested with fakes. */
interface MediaSessions {
    /**
     * Starts watching the session list ([onChanged] runs on [handler]) and returns the current sessions.
     * @throws SecurityException when notification access is not granted.
     */
    fun start(handler: Handler, onChanged: (List<MediaSessionHandle>) -> Unit): List<MediaSessionHandle>

    fun stop()
}

/** One media session. Every call is a binder call into the playing app: media thread only. */
interface MediaSessionHandle {
    /** Same value for the same session across session-list updates. */
    val key: Any

    /** The playing app's package (media thread). */
    fun packageName(): String?
    fun metadata(): MediaMetadata?
    fun playbackState(): PlaybackState?
    fun register(listener: Listener, handler: Handler)
    fun unregister()
    fun play()
    fun pause()
    fun next()
    fun previous()

    interface Listener {
        fun onMetadata(metadata: MediaMetadata?)
        fun onState(state: PlaybackState?)
        fun onDestroyed()
    }
}

/** [MediaSessions] over MediaSessionManager, using our notification listener as the access token. */
class SystemMediaSessions(context: Context) : MediaSessions {
    private val ctx = context.applicationContext
    private var manager: MediaSessionManager? = null
    private var listener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    override fun start(handler: Handler, onChanged: (List<MediaSessionHandle>) -> Unit): List<MediaSessionHandle> {
        stop()
        val msm = ctx.getSystemService(MediaSessionManager::class.java) ?: return emptyList()
        val cn = ComponentName(ctx, MediaListenerService::class.java)
        val l = MediaSessionManager.OnActiveSessionsChangedListener { list ->
            onChanged((list ?: emptyList()).map(::ControllerHandle))
        }
        msm.addOnActiveSessionsChangedListener(l, cn, handler)
        manager = msm
        listener = l
        return msm.getActiveSessions(cn).map(::ControllerHandle)
    }

    override fun stop() {
        val l = listener ?: return
        try { manager?.removeOnActiveSessionsChangedListener(l) } catch (e: RuntimeException) { }
        listener = null
        manager = null
    }

    private class ControllerHandle(private val c: MediaController) : MediaSessionHandle {
        private var callback: MediaController.Callback? = null
        override val key: Any = c.sessionToken
        override fun packageName(): String? = c.packageName
        override fun metadata(): MediaMetadata? = c.metadata
        override fun playbackState(): PlaybackState? = c.playbackState
        override fun register(listener: MediaSessionHandle.Listener, handler: Handler) {
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) = listener.onMetadata(metadata)
                override fun onPlaybackStateChanged(state: PlaybackState?) = listener.onState(state)
                override fun onSessionDestroyed() = listener.onDestroyed()
            }
            c.registerCallback(cb, handler)
            callback = cb
        }
        override fun unregister() {
            callback?.let { c.unregisterCallback(it) }
            callback = null
        }
        override fun play() = c.transportControls.play()
        override fun pause() = c.transportControls.pause()
        override fun next() = c.transportControls.skipToNext()
        override fun previous() = c.transportControls.skipToPrevious()
    }
}
