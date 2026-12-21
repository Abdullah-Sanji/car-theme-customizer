package app.songhome.launcher.settings

import android.content.Context
import android.content.SharedPreferences
import app.songhome.launcher.Background
import app.songhome.launcher.look.DayNight
import app.songhome.launcher.ui.Corner
import app.songhome.launcher.ui.Font
import app.songhome.launcher.ui.IconShape
import app.songhome.launcher.ui.IconSize
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.TextSize
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thin wrapper over `songhome_prefs`. SharedPreferences' first load is a disk read, so the file is
 * loaded once off the main thread at app start ([ensureLoading]) and the wrapper is cached; main-thread
 * code uses [get], which returns null until then (use [whenLoaded] to wait). Writes use apply(), except the in-flight flag (see [videoAttemptInFlight]).
 */
class Prefs private constructor(
    private val sp: SharedPreferences,
    private val flagSp: SharedPreferences,
    private val ownPackage: String = "app.songhome.launcher",
) {

    private val flagLock = Any()

    @Volatile
    private var inFlight: Boolean = flagSp.safeBoolean(KEY_VIDEO_IN_FLIGHT, false)

    @Volatile
    private var onScreen: Boolean = flagSp.safeBoolean(KEY_VIDEO_ON_SCREEN, false)

    @Volatile
    private var onScreenSince: Long = flagSp.safeLong(KEY_VIDEO_ON_SCREEN_SINCE, 0L)

    /** The stored wallpaper file; change it only with [setWallpaper]. */
    val wallpaperPath: String?
        get() = sp.safeString(KEY_WALLPAPER, null)

    /** True when [wallpaperPath] is the stored video ([VideoFiles.STORED_NAME]) rather than a photo. */
    val wallpaperIsVideo: Boolean
        get() = sp.safeBoolean(KEY_WALLPAPER_IS_VIDEO, false)

    /** Consecutive failed video playback attempts for the stored video (Task 5 counts them). */
    var videoFailures: Int
        get() = sp.safeInt(KEY_VIDEO_FAILURES, 0)
        set(v) { if (v != videoFailures) sp.edit().putInt(KEY_VIDEO_FAILURES, v).apply() }

    /** Video playback given up on until a new wallpaper is picked. */
    var videoDisabled: Boolean
        get() = sp.safeBoolean(KEY_VIDEO_DISABLED, false)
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
        get() = sp.safeInt(KEY_VIDEO_DEATHS, 0)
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
            remove(KEY_WALLPAPER_MODE)
        }.apply()
        videoAttemptInFlight = false
        videoOnScreen = false
        changed()
    }

    /**
     * An animated (or other non-file) background: [mode] such as "scene:stars". Clears the stored picture or video
     * and its failure state in one edit.
     */
    fun setWallpaperMode(mode: String) {
        sp.edit().apply {
            remove(KEY_WALLPAPER)
            putBoolean(KEY_WALLPAPER_IS_VIDEO, false)
            putInt(KEY_VIDEO_FAILURES, 0)
            putInt(KEY_VIDEO_DEATHS, 0)
            putBoolean(KEY_VIDEO_DISABLED, false)
            putString(KEY_WALLPAPER_MODE, mode)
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
        get() = sp.safeBoolean(KEY_SMOOTHER_VIDEO, false)
        set(v) { if (v != smootherVideo) sp.edit().putBoolean(KEY_SMOOTHER_VIDEO, v).apply() }

    var accent: Int
        get() = sp.safeInt(KEY_ACCENT, DEFAULT_ACCENT)
        set(v) {
            sp.edit().putInt(KEY_ACCENT, v).apply()
            Palette.accent = effectiveAccent(System.currentTimeMillis())
            changed()
        }

    /** The accent in use at [nowMs]: [accent], or the night accent when "change look at sunset" is on and it is night. */
    fun effectiveAccent(nowMs: Long): Int {
        val night = nightAccent
        return if (dayNight && night != 0 && DayNight.phase(nowMs) == DayNight.Phase.NIGHT) night else accent
    }

    // ---- style (v0.5): every key missing or unknown reads as the v0.4 look ----

    var cardCorner: Corner
        get() = Corner.of(sp.safeString(KEY_CARD_CORNER, null))
        set(v) = putStyle { putString(KEY_CARD_CORNER, v.key) }

    var cardGlow: Boolean
        get() = sp.safeBoolean(KEY_CARD_GLOW, false)
        set(v) = putStyle { putBoolean(KEY_CARD_GLOW, v) }

    var cardShadow: Boolean
        get() = sp.safeBoolean(KEY_CARD_SHADOW, false)
        set(v) = putStyle { putBoolean(KEY_CARD_SHADOW, v) }

    var cardFont: Font
        get() = Font.of(sp.safeString(KEY_CARD_FONT, null))
        set(v) = putStyle { putString(KEY_CARD_FONT, v.key) }

    var cardTextSize: TextSize
        get() = TextSize.of(sp.safeString(KEY_CARD_TEXT_SIZE, null))
        set(v) = putStyle { putString(KEY_CARD_TEXT_SIZE, v.key) }

    var iconSize: IconSize
        get() = IconSize.of(sp.safeString(KEY_ICON_SIZE, null))
        set(v) = putStyle { putString(KEY_ICON_SIZE, v.key) }

    var iconShape: IconShape
        get() = IconShape.of(sp.safeString(KEY_ICON_SHAPE, null))
        set(v) = putStyle { putString(KEY_ICON_SHAPE, v.key) }

    /** Show app names under icons on shortcuts cards (default on). */
    var iconLabels: Boolean
        get() = sp.safeBoolean(KEY_ICON_LABELS, true)
        set(v) = putStyle { putBoolean(KEY_ICON_LABELS, v) }

    /** Package of the chosen icon pack, "" for none. */
    var iconPack: String
        get() = sp.safeString(KEY_ICON_PACK, "") ?: ""
        set(v) = putStyle { putString(KEY_ICON_PACK, v) }

    /** ""|"scene:gradient"|"scene:stars"|"scene:aurora"|"slideshow"; written by the wallpaper helpers of later tasks. */
    val wallpaperMode: String
        get() = sp.safeString(KEY_WALLPAPER_MODE, "") ?: ""

    /** Minutes between slideshow pictures: 1, 5, 15 or 60 (anything else reads as 5). */
    var slideshowMinutes: Int
        get() = sp.safeInt(KEY_SLIDESHOW_MINUTES, 5).takeIf { it in SLIDESHOW_MINUTES } ?: 5
        set(v) = putStyle { putInt(KEY_SLIDESHOW_MINUTES, if (v in SLIDESHOW_MINUTES) v else 5) }

    var dayNight: Boolean
        get() = sp.safeBoolean(KEY_DAY_NIGHT, false)
        set(v) = putStyle { putBoolean(KEY_DAY_NIGHT, v) }

    /** The picture shown at night; change it only with [setNightWallpaper]. */
    val nightWallpaperPath: String?
        get() = sp.safeString(KEY_NIGHT_WALLPAPER, null)

    /** Records (or, with null, forgets) the night picture file; Home rebuilds when it resumes. */
    fun setNightWallpaper(path: String?) {
        sp.edit().apply { if (path == null) remove(KEY_NIGHT_WALLPAPER) else putString(KEY_NIGHT_WALLPAPER, path) }.apply()
        changed()
    }

    /** Accent colour at night; 0 = same as day. */
    var nightAccent: Int
        get() = sp.safeInt(KEY_NIGHT_ACCENT, 0)
        set(v) = putStyle { putInt(KEY_NIGHT_ACCENT, v) }

    /**
     * Back to the original look in one write: card, text and icon style, day/night. Wallpaper, wallpaper mode,
     * night picture, accent and card transparency are kept.
     */
    fun resetStyle() {
        putStyle {
            for (k in STYLE_KEYS) remove(k)
        }
    }

    private inline fun putStyle(block: SharedPreferences.Editor.() -> Unit) {
        sp.edit().apply(block).apply()
        Style.load(this)
        Palette.accent = effectiveAccent(System.currentTimeMillis())
        changed()
    }

    /** Percent of card/dock see-through, 0..90 (default 25); coerced on read and write. */
    var cardTransparency: Int
        get() = sp.safeInt(KEY_TRANSPARENCY, DEFAULT_TRANSPARENCY).coerceIn(0, MAX_TRANSPARENCY)
        set(v) {
            val c = v.coerceIn(0, MAX_TRANSPARENCY)
            sp.edit().putInt(KEY_TRANSPARENCY, c).apply()
            Palette.cardAlpha = Palette.alphaForTransparency(c)
            changed()
        }

    /** Show the Hijri date under the clock's date (default on). */
    var showHijri: Boolean
        get() = sp.safeBoolean(KEY_SHOW_HIJRI, true)
        set(v) {
            if (v == showHijri) return
            sp.edit().putBoolean(KEY_SHOW_HIJRI, v).apply()
            changed()
        }

    /** Opt-in Home-button redirect. Not a look change: plain write, [version] is not bumped. */
    var homeButtonRedirect: Boolean
        get() = sp.safeBoolean(KEY_HOME_BUTTON_REDIRECT, false)
        set(v) { sp.edit().putBoolean(KEY_HOME_BUTTON_REDIRECT, v).apply() }

    /** Days added to the calculated Hijri date, -1..1 (default 0); clamped on read and write. */
    var hijriAdjust: Int
        get() = sp.safeInt(KEY_HIJRI_ADJUST, 0).coerceIn(-1, 1)
        set(v) {
            val c = v.coerceIn(-1, 1)
            if (c == hijriAdjust) return
            sp.edit().putInt(KEY_HIJRI_ADJUST, c).apply()
            changed()
        }

    // ---- personal (v0.7) ----

    /** The name on the greeting card: trimmed, at most [MAX_GREETING_NAME] characters. */
    var greetingName: String
        get() = (sp.safeString(KEY_GREETING_NAME, "") ?: "").trim().take(MAX_GREETING_NAME).trim()
        set(v) {
            val c = v.trim().take(MAX_GREETING_NAME).trim()
            if (c == greetingName) return
            putOption { putString(KEY_GREETING_NAME, c) }
        }

    /** The greeting card's second line: [LINE_NONE], [LINE_DATE] or [LINE_PRAYER]; anything else reads as date. */
    var greetingLine: String
        get() = sp.safeString(KEY_GREETING_LINE, LINE_DATE)?.takeIf { it in GREETING_LINES } ?: LINE_DATE
        set(v) {
            val c = v.takeIf { it in GREETING_LINES } ?: LINE_DATE
            if (c == greetingLine) return
            putOption { putString(KEY_GREETING_LINE, c) }
        }

    /** Which quotes the quote card draws from: [QUOTES_ALL], [QUOTES_EN], [QUOTES_AR] or [QUOTES_QURAN]; anything else reads as all. */
    var quoteSet: String
        get() = sp.safeString(KEY_QUOTE_SET, QUOTES_ALL)?.takeIf { it in QUOTE_SETS } ?: QUOTES_ALL
        set(v) {
            val c = v.takeIf { it in QUOTE_SETS } ?: QUOTES_ALL
            if (c == quoteSet) return
            putOption { putString(KEY_QUOTE_SET, c) }
        }

    /** Beep when a timer ends while Home is in front. */
    var timerBeep: Boolean
        get() = sp.safeBoolean(KEY_TIMER_BEEP, true)
        set(v) = putOption { putBoolean(KEY_TIMER_BEEP, v) }

    /**
     * Running timers as JSON `{"<cardId>":{"end":ms,"dur":ms}}` (see `timer/Timers`). Written every time a timer starts or
     * changes, and not a look change: [version] is not bumped, so Home is not rebuilt.
     */
    var timers: String
        get() = sp.safeString(KEY_TIMERS, "") ?: ""
        set(v) { sp.edit().putString(KEY_TIMERS, v).apply() }

    /** Minutes of no touch before the dim idle clock (0 = off); only 0, 1, 5, 10 or 30, anything else reads as 0. */
    var idleMinutes: Int
        get() = sp.safeInt(KEY_IDLE_MINUTES, 0).takeIf { it in IDLE_MINUTES } ?: 0
        set(v) {
            val c = v.takeIf { it in IDLE_MINUTES } ?: 0
            if (c == idleMinutes) return
            putOption { putInt(KEY_IDLE_MINUTES, c) }
        }

    // ---- valet mode (v0.7) ----

    /** Valet mode: hides the chosen apps and cards and locks the layout (see `Valet`). Turning it on never needs the PIN. */
    var valetOn: Boolean
        get() = sp.safeBoolean(KEY_VALET_ON, false)
        set(v) {
            if (v == valetOn) return
            putOption { putBoolean(KEY_VALET_ON, v) }
        }

    /** Packages valet mode hides. Missing → WhatsApp and WhatsApp Business. Always a copy; Song Home itself is never in it. */
    var valetApps: Set<String>
        get() = (sp.safeStringSetOrNull(KEY_VALET_APPS) ?: DEFAULT_VALET_APPS).filterTo(HashSet()) { it != ownPackage }
        set(v) = putOption { putStringSet(KEY_VALET_APPS, v.filterTo(HashSet()) { it != ownPackage }) }

    /** `CardType` names valet mode hides. Missing → people, photos, note, greeting, destinations. Always a copy. */
    var valetCards: Set<String>
        get() = (sp.safeStringSetOrNull(KEY_VALET_CARDS) ?: DEFAULT_VALET_CARDS).toHashSet()
        set(v) = putOption { putStringSet(KEY_VALET_CARDS, HashSet(v)) }

    // ---- home screen options (v0.6): all opt-in, off by default ----

    /** Swipe up on the home screen opens the app list. */
    var swipeUpApps: Boolean
        get() = sp.safeBoolean(KEY_SWIPE_UP_APPS, false)
        set(v) = putOption { putBoolean(KEY_SWIPE_UP_APPS, v) }

    /** Double-tap an empty spot to dim the screen. */
    var doubleTapDim: Boolean
        get() = sp.safeBoolean(KEY_DOUBLE_TAP_DIM, false)
        set(v) = putOption { putBoolean(KEY_DOUBLE_TAP_DIM, v) }

    /** Long-press a card for a small menu instead of entering edit mode. */
    var cardQuickOptions: Boolean
        get() = sp.safeBoolean(KEY_CARD_QUICK_OPTIONS, false)
        set(v) = putOption { putBoolean(KEY_CARD_QUICK_OPTIONS, v) }

    // ---- dock options (v0.6) ----

    /** App slots in the dock before the two fixed buttons: 4..8, anything else reads as 6. */
    var dockSlots: Int
        get() = sp.safeInt(KEY_DOCK_SLOTS, DEFAULT_DOCK_SLOTS).takeIf { it in 4..8 } ?: DEFAULT_DOCK_SLOTS
        set(v) = putOption { putInt(KEY_DOCK_SLOTS, v.takeIf { it in 4..8 } ?: DEFAULT_DOCK_SLOTS) }

    /** One-line app names under the dock icons. */
    var dockLabels: Boolean
        get() = sp.safeBoolean(KEY_DOCK_LABELS, false)
        set(v) = putOption { putBoolean(KEY_DOCK_LABELS, v) }

    /** Portrait only: [DOCK_BOTTOM] or [DOCK_LEFT]; anything else reads as bottom. */
    var dockPortraitPosition: String
        get() = sp.safeString(KEY_DOCK_PORTRAIT, DOCK_BOTTOM)?.takeIf { it == DOCK_LEFT || it == DOCK_BOTTOM } ?: DOCK_BOTTOM
        set(v) = putOption { putString(KEY_DOCK_PORTRAIT, if (v == DOCK_LEFT) DOCK_LEFT else DOCK_BOTTOM) }

    // ---- app list (v0.6) ----

    /** [SORT_AZ] (default) or [SORT_USED]; anything else reads as A–Z. */
    var appSort: String
        get() = sp.safeString(KEY_APP_SORT, SORT_AZ)?.takeIf { it == SORT_USED || it == SORT_AZ } ?: SORT_AZ
        set(v) = putOption { putString(KEY_APP_SORT, if (v == SORT_USED) SORT_USED else SORT_AZ) }

    /** Components ("package/Activity") left out of the app list. Always a fresh copy; the setter stores a copy. */
    var hiddenApps: Set<String>
        get() = HashSet(sp.safeStringSet(KEY_HIDDEN_APPS))
        set(v) = putOption { putStringSet(KEY_HIDDEN_APPS, HashSet(v)) }

    // ---- lock (v0.6) ----

    /** Layout lock: no edit mode, no long-press menus. Never gates Settings safety controls or hand-back. */
    var layoutLocked: Boolean
        get() = sp.safeBoolean(KEY_LAYOUT_LOCKED, false)
        set(v) = putOption { putBoolean(KEY_LAYOUT_LOCKED, v) }

    /** Base64 PBKDF2 hash of the PIN, or "" (see [Lock]). */
    internal var lockPinHash: String
        get() = sp.safeString(KEY_LOCK_PIN_HASH, "") ?: ""
        set(v) = putOption { putString(KEY_LOCK_PIN_HASH, v) }

    internal var lockPinSalt: String
        get() = sp.safeString(KEY_LOCK_PIN_SALT, "") ?: ""
        set(v) = putOption { putString(KEY_LOCK_PIN_SALT, v) }

    val hasPin: Boolean get() = lockPinHash.isNotEmpty() && lockPinSalt.isNotEmpty()

    private inline fun putOption(block: SharedPreferences.Editor.() -> Unit) {
        sp.edit().apply(block).apply()
        changed()
    }

    var firstRunDone: Boolean
        get() = sp.safeBoolean(KEY_FIRST_RUN_DONE, false)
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
        private const val KEY_HOME_BUTTON_REDIRECT = "homeButtonRedirect"
        const val DEFAULT_TRANSPARENCY = 25
        const val MAX_TRANSPARENCY = 90
        private const val KEY_CARD_CORNER = "cardCorner"
        private const val KEY_CARD_GLOW = "cardGlow"
        private const val KEY_CARD_SHADOW = "cardShadow"
        private const val KEY_CARD_FONT = "cardFont"
        private const val KEY_CARD_TEXT_SIZE = "cardTextSize"
        private const val KEY_ICON_SIZE = "iconSize"
        private const val KEY_ICON_SHAPE = "iconShape"
        private const val KEY_ICON_LABELS = "iconLabels"
        private const val KEY_ICON_PACK = "iconPack"
        private const val KEY_WALLPAPER_MODE = "wallpaperMode"
        private const val KEY_SLIDESHOW_MINUTES = "slideshowMinutes"
        private const val KEY_DAY_NIGHT = "dayNight"
        private const val KEY_NIGHT_WALLPAPER = "nightWallpaperPath"
        private const val KEY_NIGHT_ACCENT = "nightAccent"
        private val SLIDESHOW_MINUTES = setOf(1, 5, 15, 60)

        /** What [resetStyle] removes. */
        private val STYLE_KEYS = listOf(
            KEY_CARD_CORNER, KEY_CARD_GLOW, KEY_CARD_SHADOW, KEY_CARD_FONT, KEY_CARD_TEXT_SIZE,
            KEY_ICON_SIZE, KEY_ICON_SHAPE, KEY_ICON_LABELS, KEY_ICON_PACK, KEY_DAY_NIGHT, KEY_NIGHT_ACCENT,
        )
        private const val KEY_SHOW_HIJRI = "showHijri"
        private const val KEY_HIJRI_ADJUST = "hijriAdjust"
        private const val KEY_FIRST_RUN_DONE = "firstRunDone"
        private const val KEY_SWIPE_UP_APPS = "swipeUpApps"
        private const val KEY_DOUBLE_TAP_DIM = "doubleTapDim"
        private const val KEY_CARD_QUICK_OPTIONS = "cardQuickOptions"
        private const val KEY_DOCK_SLOTS = "dockSlots"
        private const val KEY_DOCK_LABELS = "dockLabels"
        private const val KEY_DOCK_PORTRAIT = "dockPortraitPosition"
        private const val DEFAULT_DOCK_SLOTS = 6
        private const val KEY_APP_SORT = "appSort"
        private const val KEY_HIDDEN_APPS = "hiddenApps"
        private const val KEY_LAYOUT_LOCKED = "layoutLocked"
        private const val KEY_LOCK_PIN_HASH = "lockPinHash"
        private const val KEY_LOCK_PIN_SALT = "lockPinSalt"
        private const val KEY_GREETING_NAME = "greetingName"
        private const val KEY_GREETING_LINE = "greetingLine"
        private const val KEY_QUOTE_SET = "quoteSet"
        private const val KEY_TIMER_BEEP = "timerBeep"
        private const val KEY_TIMERS = "timers"
        private const val KEY_IDLE_MINUTES = "idleMinutes"
        private const val KEY_VALET_ON = "valetOn"
        private const val KEY_VALET_APPS = "valetApps"
        private const val KEY_VALET_CARDS = "valetCards"
        private val DEFAULT_VALET_APPS = setOf("com.whatsapp", "com.whatsapp.w4b")
        private val DEFAULT_VALET_CARDS = setOf("CONTACTS", "PHOTOS", "NOTE", "GREETING", "PLACES")
        val IDLE_MINUTES = setOf(0, 1, 5, 10, 30)
        const val MAX_GREETING_NAME = 24
        const val LINE_NONE = "none"
        const val LINE_DATE = "date"
        const val LINE_PRAYER = "prayer"
        private val GREETING_LINES = setOf(LINE_NONE, LINE_DATE, LINE_PRAYER)
        const val QUOTES_ALL = "all"
        const val QUOTES_EN = "en"
        const val QUOTES_AR = "ar"
        const val QUOTES_QURAN = "quran"
        private val QUOTE_SETS = setOf(QUOTES_ALL, QUOTES_EN, QUOTES_AR, QUOTES_QURAN)
        const val SORT_AZ = "az"
        const val SORT_USED = "used"
        const val DOCK_BOTTOM = "bottom"
        const val DOCK_LEFT = "left"
        val DEFAULT_ACCENT: Int = 0xFF3D8BFF.toInt()

        class AccentPreset(val name: String, val color: Int, @androidx.annotation.StringRes val label: Int)

        val ACCENTS = listOf(
            AccentPreset("Blue", 0xFF3D8BFF.toInt(), app.songhome.launcher.R.string.accent_blue),
            AccentPreset("Teal", 0xFF1FC7B6.toInt(), app.songhome.launcher.R.string.accent_teal),
            AccentPreset("Amber", 0xFFFFB020.toInt(), app.songhome.launcher.R.string.accent_amber),
            AccentPreset("Red", 0xFFFF5A5F.toInt(), app.songhome.launcher.R.string.accent_red),
            AccentPreset("White", 0xFFF2F2F2.toInt(), app.songhome.launcher.R.string.accent_white),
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

        /** A look-level change made outside Prefs (the language): Home recreates on its next resume. */
        fun bumpVersion() = changed()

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
            // A theme or restore that a crash interrupted is finished or undone before anything reads the prefs.
            app.songhome.launcher.share.ShareRecovery.recoverIfNeeded(ctx)
            val sp = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)
            sp.all // blocks until the file is loaded
            val flagSp = ctx.getSharedPreferences(FLAG_NAME, Context.MODE_PRIVATE)
            flagSp.all
            // Migration (v0.2.0 kept the flag in the main file): read it once, move it, remove the old key.
            if (sp.contains(KEY_VIDEO_IN_FLIGHT)) {
                if (sp.safeBoolean(KEY_VIDEO_IN_FLIGHT, false)) flagSp.edit().putBoolean(KEY_VIDEO_IN_FLIGHT, true).commit()
                sp.edit().remove(KEY_VIDEO_IN_FLIGHT).commit()
            }
            return Prefs(sp, flagSp, ctx.packageName)
        }

        private fun publish(gen: Int, p: Prefs): Prefs {
            val toRun: List<() -> Unit>
            synchronized(lock) {
                if (gen != generation) return p // a reset happened while we were reading
                cached = p
                Style.load(p)
                Palette.accent = p.effectiveAccent(System.currentTimeMillis())
                Palette.cardAlpha = Palette.alphaForTransparency(p.cardTransparency)
                toRun = ArrayList(waiting)
                waiting.clear()
            }
            toRun.forEach { Background.post(it) }
            return p
        }

        /**
         * A theme, restore or undo committed new values to the prefs file (the cached instance reads that same file): the
         * style and colours follow, the video flags start clean, and Home rebuilds on its next resume. Off the main thread.
         */
        fun reloadAfterRestore(ctx: Context) {
            val p = get(ctx)
            if (p != null) {
                Style.load(p)
                Palette.accent = p.effectiveAccent(System.currentTimeMillis())
                Palette.cardAlpha = Palette.alphaForTransparency(p.cardTransparency)
                p.videoAttemptInFlight = false
                p.videoOnScreen = false
            }
            changed()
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
            Style.resetForTest()
            Palette.accent = DEFAULT_ACCENT
            Palette.cardAlpha = Palette.alphaForTransparency(DEFAULT_TRANSPARENCY)
        }
    }
}

// A key left by another version (or a corrupt file) may hold another type; SharedPreferences then throws
// ClassCastException. These read such a value as the default instead.
private inline fun <T> safeRead(d: T, read: () -> T): T = try { read() } catch (e: ClassCastException) { d }
internal fun SharedPreferences.safeString(k: String, d: String?): String? = safeRead(d) { getString(k, d) }
internal fun SharedPreferences.safeBoolean(k: String, d: Boolean): Boolean = safeRead(d) { getBoolean(k, d) }
internal fun SharedPreferences.safeInt(k: String, d: Int): Int = safeRead(d) { getInt(k, d) }
internal fun SharedPreferences.safeLong(k: String, d: Long): Long = safeRead(d) { getLong(k, d) }
internal fun SharedPreferences.safeFloat(k: String, d: Float): Float = safeRead(d) { getFloat(k, d) }
internal fun SharedPreferences.safeStringSet(k: String): Set<String> =
    safeRead(emptySet()) { getStringSet(k, null)?.filterNotNull()?.toSet() ?: emptySet() }
internal fun SharedPreferences.safeStringSetOrNull(k: String): Set<String>? =
    safeRead(null) { getStringSet(k, null)?.filterNotNull()?.toSet() }
