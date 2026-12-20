package app.songhome.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import app.songhome.launcher.Background
import app.songhome.launcher.ui.Palette
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thin wrapper over `songhome_prefs`. SharedPreferences' first load is a disk read, so the file is
 * loaded once off the main thread at app start ([ensureLoading]) and the wrapper is cached; main-thread
 * code uses [get], which returns null until then (use [whenLoaded] to wait). Writes use apply().
 */
class Prefs private constructor(private val sp: SharedPreferences) {

    var wallpaperPath: String?
        get() = sp.getString(KEY_WALLPAPER, null)
        set(v) {
            sp.edit().apply { if (v == null) remove(KEY_WALLPAPER) else putString(KEY_WALLPAPER, v) }.apply()
            changed()
        }

    /** True when [wallpaperPath] is the stored video ([VideoFiles.STORED_NAME]) rather than a photo. */
    val wallpaperIsVideo: Boolean
        get() = sp.getBoolean(KEY_WALLPAPER_IS_VIDEO, false)

    /** Consecutive failed video playback attempts for the stored video (Task 5 counts them). */
    var videoFailures: Int
        get() = sp.getInt(KEY_VIDEO_FAILURES, 0)
        set(v) { sp.edit().putInt(KEY_VIDEO_FAILURES, v).apply() }

    /** Video playback given up on until a new wallpaper is picked. */
    var videoDisabled: Boolean
        get() = sp.getBoolean(KEY_VIDEO_DISABLED, false)
        set(v) { sp.edit().putBoolean(KEY_VIDEO_DISABLED, v).apply() }

    /** Set before a playback attempt, cleared on success or a handled failure. */
    var videoAttemptInFlight: Boolean
        get() = sp.getBoolean(KEY_VIDEO_IN_FLIGHT, false)
        set(v) { sp.edit().putBoolean(KEY_VIDEO_IN_FLIGHT, v).apply() }

    /**
     * A new wallpaper pick (photo, video, or default when [path] is null): stores path and kind in one
     * write and resets the video failure state.
     */
    fun setWallpaper(path: String?, isVideo: Boolean) {
        sp.edit().apply {
            if (path == null) remove(KEY_WALLPAPER) else putString(KEY_WALLPAPER, path)
            putBoolean(KEY_WALLPAPER_IS_VIDEO, path != null && isVideo)
            putInt(KEY_VIDEO_FAILURES, 0)
            putBoolean(KEY_VIDEO_DISABLED, false)
            putBoolean(KEY_VIDEO_IN_FLIGHT, false)
        }.apply()
        changed()
    }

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

    var firstRunDone: Boolean
        get() = sp.getBoolean(KEY_FIRST_RUN_DONE, false)
        set(v) { sp.edit().putBoolean(KEY_FIRST_RUN_DONE, v).apply() }

    companion object {
        const val NAME = "songhome_prefs"
        private const val KEY_WALLPAPER = "wallpaperPath"
        private const val KEY_WALLPAPER_IS_VIDEO = "wallpaperIsVideo"
        private const val KEY_VIDEO_FAILURES = "videoFailures"
        private const val KEY_VIDEO_DISABLED = "videoDisabled"
        private const val KEY_VIDEO_IN_FLIGHT = "videoAttemptInFlight"
        private const val KEY_ACCENT = "accent"
        private const val KEY_TRANSPARENCY = "cardTransparency"
        const val DEFAULT_TRANSPARENCY = 25
        const val MAX_TRANSPARENCY = 90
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

        private fun changed() { version++ }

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
            return Prefs(sp)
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
            version = 0
            Palette.accent = DEFAULT_ACCENT
            Palette.cardAlpha = Palette.alphaForTransparency(DEFAULT_TRANSPARENCY)
        }
    }
}
