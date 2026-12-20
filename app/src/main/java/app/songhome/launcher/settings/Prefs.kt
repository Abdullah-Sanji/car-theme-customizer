package app.songhome.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import app.songhome.launcher.Background
import app.songhome.launcher.ui.Palette
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thin wrapper over `songhome_prefs`. SharedPreferences' first load is a disk read, so the file is
 * loaded once off the main thread at app start ([ensureLoading]) and the wrapper is cached; main-thread
 * code uses [get], which returns null until then (use [whenLoaded] to wait). Writes use apply(), except the in-flight flag (see [videoAttemptInFlight]).
 */
class Prefs private constructor(private val sp: SharedPreferences, private val flagSp: SharedPreferences) {

    private val flagLock = Any()

    @Volatile
    private var inFlight: Boolean = flagSp.getBoolean(KEY_VIDEO_IN_FLIGHT, false)

    @Volatile
    private var onScreen: Boolean = flagSp.getBoolean(KEY_VIDEO_ON_SCREEN, false)

    @Volatile
    private var onScreenSince: Long = flagSp.getLong(KEY_VIDEO_ON_SCREEN_SINCE, 0L)

    /** The stored wallpaper file; change it only with [setWallpaper]. */
    val wallpaperPath: String?
        get() = sp.getString(KEY_WALLPAPER, null)

    /** True when [wallpaperPath] is the stored video ([VideoFiles.STORED_NAME]) rather than a photo. */
    val wallpaperIsVideo: Boolean
        get() = sp.getBoolean(KEY_WALLPAPER_IS_VIDEO, false)

    /** Consecutive failed video playback attempts for the stored video (Task 5 counts them). */
    var videoFailures: Int
        get() = sp.getInt(KEY_VIDEO_FAILURES, 0)
        set(v) { if (v != videoFailures) sp.edit().putInt(KEY_VIDEO_FAILURES, v).apply() }

    /** Video playback given up on until a new wallpaper is picked. */
    var videoDisabled: Boolean
        get() = sp.getBoolean(KEY_VIDEO_DISABLED, false)
        set(v) { if (v != videoDisabled) sp.edit().putBoolean(KEY_VIDEO_DISABLED, v).apply() }

    /**
     * Set before a playback attempt, cleared on success or a handled failure. Lives in its own tiny file
     * ([FLAG_NAME]) written with commit() on a background thread, so no pending apply() exists for Android's
     * activity-stop flush to run on the main thread. The new value is visible at once; writes of an unchanged
     * value are skipped. Callable from any thread.
     */
    var videoAttemptInFlight: Boolean
        get() = inFlight
        set(v) {
            // Compare, set and enqueue are one step, so queued writes always end with the latest value.
            // The lock is never held across IO: the commit runs on the flag thread.
            synchronized(flagLock) {
                if (v == inFlight) return
                inFlight = v
                flagExecutor.execute { flagSp.edit().putBoolean(KEY_VIDEO_IN_FLIGHT, v).commit() }
            }
        }

    /**
     * Set when the video has shown its first frame, cleared at every clean end of playback. Still set at the
     * next process start means the process died while the video was on screen. Same file, caching, lock and
     * commit-on-flag-thread rules as [videoAttemptInFlight].
     */
    var videoOnScreen: Boolean
        get() = onScreen
        set(v) {
            synchronized(flagLock) {
                if (v == onScreen) return
                onScreen = v
                // Mark and time land in one commit; clearing removes both.
                val since = if (v) System.currentTimeMillis() else 0L
                onScreenSince = since
                flagExecutor.execute {
                    flagSp.edit().apply {
                        putBoolean(KEY_VIDEO_ON_SCREEN, v)
                        if (v) putLong(KEY_VIDEO_ON_SCREEN_SINCE, since) else remove(KEY_VIDEO_ON_SCREEN_SINCE)
                    }.commit()
                }
            }
        }

    /**
     * Wall-clock time ([System.currentTimeMillis], the clock of SafetyEvent.atMillis) at which [videoOnScreen]
     * was set; 0 when there is no mark or the mark came from a v0.3-dev file that stored no time.
     */
    val videoOnScreenSince: Long
        get() = onScreenSince

    /** Process deaths while the video was on screen; at the limit the video is disabled. Only [setWallpaper] resets it. */
    var videoDeaths: Int
        get() = sp.getInt(KEY_VIDEO_DEATHS, 0)
        set(v) { if (v != videoDeaths) sp.edit().putInt(KEY_VIDEO_DEATHS, v).apply() }

    /**
     * A new wallpaper pick (photo, video, or default when [path] is null): stores path and kind in one
     * write and resets the video failure state.
     */
    fun setWallpaper(path: String?, isVideo: Boolean) {
        sp.edit().apply {
            if (path == null) remove(KEY_WALLPAPER) else putString(KEY_WALLPAPER, path)
            putBoolean(KEY_WALLPAPER_IS_VIDEO, path != null && isVideo)
            putInt(KEY_VIDEO_FAILURES, 0)
            putInt(KEY_VIDEO_DEATHS, 0)
            putBoolean(KEY_VIDEO_DISABLED, false)
        }.apply()
        videoAttemptInFlight = false
        videoOnScreen = false
        changed()
    }

    /**
     * "Smoother video": draw the video wallpaper with a SurfaceView instead of a TextureView. Read by Home
     * when it starts; not a look change ([version] is not bumped), so a playing video is not interrupted.
     */
    var smootherVideo: Boolean
        get() = sp.getBoolean(KEY_SMOOTHER_VIDEO, false)
        set(v) { if (v != smootherVideo) sp.edit().putBoolean(KEY_SMOOTHER_VIDEO, v).apply() }

    var accent: Int
        get() = sp.getInt(KEY_ACCENT, DEFAULT_ACCENT)
        set(v) {
            sp.edit().putInt(KEY_ACCENT, v).apply()
            Palette.accent = v
            changed()
        }

    /** Percent of card/dock see-through, 0..90 (default 25); coerced on read and write. */
    var cardTransparency: Int
        get() = sp.getInt(KEY_TRANSPARENCY, DEFAULT_TRANSPARENCY).coerceIn(0, MAX_TRANSPARENCY)
        set(v) {
            val c = v.coerceIn(0, MAX_TRANSPARENCY)
            sp.edit().putInt(KEY_TRANSPARENCY, c).apply()
            Palette.cardAlpha = Palette.alphaForTransparency(c)
            changed()
        }

    /** Show the Hijri date under the clock's date (default on). */
    var showHijri: Boolean
        get() = sp.getBoolean(KEY_SHOW_HIJRI, true)
        set(v) {
            if (v == showHijri) return
            sp.edit().putBoolean(KEY_SHOW_HIJRI, v).apply()
            changed()
        }

    /** Days added to the calculated Hijri date, -1..1 (default 0); clamped on read and write. */
    var hijriAdjust: Int
        get() = sp.getInt(KEY_HIJRI_ADJUST, 0).coerceIn(-1, 1)
        set(v) {
            val c = v.coerceIn(-1, 1)
            if (c == hijriAdjust) return
            sp.edit().putInt(KEY_HIJRI_ADJUST, c).apply()
            changed()
        }

    var firstRunDone: Boolean
        get() = sp.getBoolean(KEY_FIRST_RUN_DONE, false)
        set(v) { sp.edit().putBoolean(KEY_FIRST_RUN_DONE, v).apply() }

    companion object {
        const val NAME = "songhome_prefs"
        const val FLAG_NAME = "songhome_video_flag"
        private const val KEY_WALLPAPER = "wallpaperPath"
        private const val KEY_WALLPAPER_IS_VIDEO = "wallpaperIsVideo"
        private const val KEY_VIDEO_FAILURES = "videoFailures"
        private const val KEY_VIDEO_DISABLED = "videoDisabled"
        private const val KEY_VIDEO_IN_FLIGHT = "videoAttemptInFlight"
        private const val KEY_VIDEO_ON_SCREEN = "videoOnScreen"
        private const val KEY_VIDEO_ON_SCREEN_SINCE = "videoOnScreenSince"
        private const val KEY_VIDEO_DEATHS = "videoDeaths"
        private const val KEY_SMOOTHER_VIDEO = "smootherVideo"
        private const val KEY_ACCENT = "accent"
        private const val KEY_TRANSPARENCY = "cardTransparency"
        const val DEFAULT_TRANSPARENCY = 25
        const val MAX_TRANSPARENCY = 90
        private const val KEY_SHOW_HIJRI = "showHijri"
        private const val KEY_HIJRI_ADJUST = "hijriAdjust"
        private const val KEY_FIRST_RUN_DONE = "firstRunDone"
        val DEFAULT_ACCENT: Int = 0xFF3D8BFF.toInt()

        class AccentPreset(val name: String, val color: Int)

        val ACCENTS = listOf(
            AccentPreset("Blue", 0xFF3D8BFF.toInt()),
            AccentPreset("Teal", 0xFF1FC7B6.toInt()),
            AccentPreset("Amber", 0xFFFFB020.toInt()),
            AccentPreset("Red", 0xFFFF5A5F.toInt()),
            AccentPreset("White", 0xFFF2F2F2.toInt()),
        )

        private val lock = Any()
        private var cached: Prefs? = null
        private var generation = 0
        private val waiting = ArrayList<() -> Unit>()
        private val started = AtomicBoolean(false)

        /** Bumped by every wallpaper/accent change; the home screen compares it in onResume. */
        @Volatile
        var version: Int = 0
            private set

        private fun changed() { synchronized(lock) { version++ } }

        private val flagThread: Executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "songhome-flag").apply { isDaemon = true }
        }

        /** Where the in-flight flag is committed (serial, so writes stay in order). Test seam; see [resetForTest]. */
        @Volatile
        internal var flagExecutor: Executor = flagThread

        /** The loaded prefs, or null while the first load is still running. Safe on the main thread. */
        fun get(ctx: Context): Prefs? = synchronized(lock) { cached }

        /** Starts the one off-main load (idempotent). */
        fun ensureLoading(ctx: Context) {
            if (!started.compareAndSet(false, true)) return
            val app = ctx.applicationContext
            val gen = synchronized(lock) { generation }
            Background.run(onError = { started.set(false) }) { publish(gen, read(app)) }
        }

        /**
         * Calls [callback] on the main thread once the prefs are loaded (posted, never inline). Main thread
         * only. Starts the load if needed.
         */
        fun whenLoaded(ctx: Context, callback: () -> Unit) {
            val now = synchronized(lock) {
                if (cached == null) { waiting.add(callback); false } else true
            }
            if (now) Background.post(callback) else ensureLoading(ctx)
        }

        /** Blocking: reads the file. Off the main thread only. Sets [Palette.accent]. */
        fun load(ctx: Context): Prefs {
            val gen = synchronized(lock) { generation }
            return publish(gen, read(ctx.applicationContext))
        }

        private fun read(ctx: Context): Prefs {
            val sp = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)
            sp.all // blocks until the file is loaded
            val flagSp = ctx.getSharedPreferences(FLAG_NAME, Context.MODE_PRIVATE)
            flagSp.all
            // Migration (v0.2.0 kept the flag in the main file): read it once, move it, remove the old key.
            if (sp.contains(KEY_VIDEO_IN_FLIGHT)) {
                if (sp.getBoolean(KEY_VIDEO_IN_FLIGHT, false)) flagSp.edit().putBoolean(KEY_VIDEO_IN_FLIGHT, true).commit()
                sp.edit().remove(KEY_VIDEO_IN_FLIGHT).commit()
            }
            return Prefs(sp, flagSp)
        }

        private fun publish(gen: Int, p: Prefs): Prefs {
            val toRun: List<() -> Unit>
            synchronized(lock) {
                if (gen != generation) return p // a reset happened while we were reading
                cached = p
                Palette.accent = p.accent
                Palette.cardAlpha = Palette.alphaForTransparency(p.cardTransparency)
                toRun = ArrayList(waiting)
                waiting.clear()
            }
            toRun.forEach { Background.post(it) }
            return p
        }

        internal fun resetForTest() {
            synchronized(lock) {
                generation++
                cached = null
                waiting.clear()
            }
            started.set(false)
            flagExecutor = flagThread
            version = 0
            Palette.accent = DEFAULT_ACCENT
            Palette.cardAlpha = Palette.alphaForTransparency(DEFAULT_TRANSPARENCY)
        }
    }
}
