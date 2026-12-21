package app.songhome.launcher.util

import android.content.Context
import android.content.res.Configuration
import app.songhome.launcher.Background
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.widgets.StrictModeScope
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * The app language, read once per process from `files/language.json` (`{"lang":"system|en|ar","digits":"latn|arab"}`,
 * at most [MAX_BYTES] bytes; anything missing, corrupt or unknown means system / Western digits). Every Activity wraps its
 * base context with [wrap]. With the default (system language, not Arabic) the base context comes back unchanged.
 * `Locale.setDefault` is never called.
 */
object Lang {
    enum class Choice(val key: String) { SYSTEM("system"), EN("en"), AR("ar") }
    enum class Digits(val key: String) { WESTERN("latn"), ARABIC("arab") }

    const val MAX_BYTES = 256
    private const val FILE = "language.json"
    private val ARABIC_DIGITS = "٠١٢٣٤٥٦٧٨٩"

    private val lock = Any()
    @Volatile private var loaded = false
    @Volatile private var choice = Choice.SYSTEM
    @Volatile private var digits = Digits.WESTERN

    /** Reads the file (null if absent). Test seam: counts reads. */
    @Volatile
    internal var fileReader: (File) -> String? = ::readSmallFile

    /** The system locale to use instead of the real one. Test seam. */
    @Volatile
    internal var systemLocaleForTest: Locale? = null

    /**
     * The first call reads the file (one tiny read per process) inside the documented main-thread disk-read permit
     * (spec: the second StrictMode exception, next to v0.4's AppWidgetHost calls); later calls do nothing.
     */
    fun ensureLoaded(ctx: Context) {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            val text = try {
                // Never ctx.filesDir here: it creates the folder (a disk write on main) on a fresh install.
                StrictModeScope.allowDiskReads { fileReader(File(ctx.applicationInfo.dataDir, "files/$FILE")) }
            } catch (e: Exception) {
                null
            }
            parse(text)
            loaded = true
        }
    }

    private fun readSmallFile(f: File): String? =
        if (!f.isFile) null else f.inputStream().use { s ->
            val buf = ByteArray(MAX_BYTES + 1)
            var n = 0
            while (n < buf.size) {
                val r = s.read(buf, n, buf.size - n)
                if (r < 0) break
                n += r
            }
            if (n > MAX_BYTES) "" else String(buf, 0, n, Charsets.UTF_8) // too big: unusable
        }

    private fun parse(text: String?) {
        var c = Choice.SYSTEM
        var d = Digits.WESTERN
        if (!text.isNullOrEmpty() && text.length <= MAX_BYTES) {
            try {
                val o = JSONObject(text)
                c = Choice.values().firstOrNull { it.key == o.optString("lang") } ?: Choice.SYSTEM
                d = Digits.values().firstOrNull { it.key == o.optString("digits") } ?: Digits.WESTERN
            } catch (e: Exception) {
                c = Choice.SYSTEM
                d = Digits.WESTERN
            }
        }
        choice = c
        digits = d
    }

    fun choice(): Choice = choice
    fun digits(): Digits = digits

    private fun systemLocale(): Locale =
        systemLocaleForTest ?: android.content.res.Resources.getSystem().configuration.locales[0]

    /** The effective locale for the current choice (before any context is wrapped). */
    fun locale(ctx: Context): Locale {
        ensureLoaded(ctx)
        return when (choice) {
            Choice.EN -> Locale("en")
            Choice.AR -> Locale.Builder().setLanguage("ar").setRegion("JO").setUnicodeLocaleKeyword("nu", digits.key).build()
            Choice.SYSTEM -> {
                val sys = systemLocale()
                if (sys.language == "ar") Locale.Builder().setLocale(sys).setUnicodeLocaleKeyword("nu", digits.key).build() else sys
            }
        }
    }

    private fun isArabic(ctx: Context) = locale(ctx).language == "ar"

    fun wrap(base: Context): Context {
        ensureLoaded(base)
        if (choice == Choice.SYSTEM && systemLocale().language != "ar") return base
        val loc = locale(base)
        val cfg = Configuration(base.resources.configuration).apply {
            setLocale(loc)
            setLayoutDirection(loc)
        }
        return base.createConfigurationContext(cfg)
    }

    fun isRtl(ctx: Context): Boolean =
        ctx.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL

    /** Western digits become Arabic-Indic only for Arabic with the Arabic-digits choice. */
    fun digits(ctx: Context, text: String): String {
        ensureLoaded(ctx)
        if (digits != Digits.ARABIC || !isArabic(ctx)) return text
        val sb = StringBuilder(text.length)
        for (ch in text) sb.append(if (ch in '0'..'9') ARABIC_DIGITS[ch - '0'] else ch)
        return sb.toString()
    }

    /**
     * `getString(id, args)` with the digit choice applied to the template and the numbers only: String arguments (folder names, paths
     * the driver typed or the file system holds) come through untouched.
     */
    fun format(ctx: Context, @androidx.annotation.StringRes id: Int, vararg args: Any): String {
        val keep = ArrayList<String>()
        val marked = args.map { a ->
            if (a is CharSequence) { keep.add(a.toString()); "\uE000${'a' + keep.size - 1}\uE001" } else a
        }
        var out = digits(ctx, ctx.getString(id, *marked.toTypedArray()))
        keep.forEachIndexed { i, s -> out = out.replace("\uE000${'a' + i}\uE001", s) }
        return out
    }

    /** [s] kept left-to-right inside right-to-left text (a file name, a command): wrapped in isolates only when the UI is RTL. */
    fun ltr(ctx: Context, s: String): String = if (isRtl(ctx)) "\u2066$s\u2069" else s

    /** Arabic-Indic (U+0660-0669) and Persian (U+06F0-06F9) digits become ASCII 0-9; everything else is unchanged. For PINs and phone numbers. */
    fun asciiDigits(s: String): String {
        if (s.none { it in '\u0660'..'\u0669' || it in '\u06F0'..'\u06F9' }) return s
        val sb = StringBuilder(s.length)
        for (ch in s) sb.append(
            when (ch) {
                in '\u0660'..'\u0669' -> '0' + (ch - '\u0660')
                in '\u06F0'..'\u06F9' -> '0' + (ch - '\u06F0')
                else -> ch
            }
        )
        return sb.toString()
    }

    /** Typing filter for PIN and phone fields: Arabic digits from the keyboard turn into ASCII before the field's own key listener sees them. */
    val asciiDigitsFilter = android.text.InputFilter { source, start, end, _, _, _ ->
        val part = source.subSequence(start, end).toString()
        val mapped = asciiDigits(part)
        if (mapped == part) null else mapped
    }

    fun number(ctx: Context, n: Int): String = digits(ctx, n.toString())

    /** Writes the file (temp + rename) off the main thread (if that fails, [onError] runs on main), then reloads the cache, bumps [Prefs.version] and calls [done] on main. */
    fun save(ctx: Context, choice: Choice, digits: Digits, onError: (() -> Unit)? = null, done: () -> Unit) {
        val appCtx = ctx.applicationContext
        Background.run(onError = { onError?.invoke() }) {
            val dir = appCtx.filesDir // resolving it touches the disk: never on main
            val json = "{\"lang\":\"${choice.key}\",\"digits\":\"${digits.key}\"}"
            val tmp = File(dir, "$FILE.tmp")
            tmp.writeText(json)
            if (!tmp.renameTo(File(dir, FILE))) {
                tmp.delete()
                throw java.io.IOException("could not save language")
            }
            Background.post {
                synchronized(lock) { parse(json); loaded = true }
                Prefs.bumpVersion()
                done()
            }
        }
    }

    /** A restore or undo replaced `files/language.json`: read it again (off the main thread) and use it from now on. */
    fun reloadAfterRestore(ctx: Context) {
        val text = try { fileReader(File(ctx.applicationContext.filesDir, FILE)) } catch (e: Exception) { null }
        synchronized(lock) { parse(text); loaded = true }
    }

    internal fun resetForTest() {
        synchronized(lock) { loaded = false; choice = Choice.SYSTEM; digits = Digits.WESTERN }
        systemLocaleForTest = null
        fileReader = ::readSmallFile
    }
}
