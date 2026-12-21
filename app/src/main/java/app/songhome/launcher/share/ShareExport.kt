package app.songhome.launcher.share

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import app.songhome.launcher.R
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.people.PeoplePhotos
import app.songhome.launcher.photos.PhotoFrames
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.Slideshow
import app.songhome.launcher.settings.VideoFiles
import app.songhome.launcher.settings.VideoRules
import app.songhome.launcher.settings.safeBoolean
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Why an export stopped before writing anything; [reason] is the message shown. */
enum class ExportError(@StringRes val reason: Int) {
    LAYOUT_DAMAGED(R.string.share_layout_damaged),
    TOO_BIG(R.string.share_too_big),
}

class ExportException(val error: ExportError) : Exception(error.name)

/**
 * Writes a theme or a backup file to a USB stick: `<final>.tmp`, fsync, rename — never over an existing file, and a failure or
 * stop deletes the temp. Disk work: off the main thread only (the share jobs' thread).
 */
object ShareExport {
    sealed class Result {
        data class Saved(val file: File) : Result()
        data class Failed(@StringRes val reason: Int) : Result()
        /** An import, restore or undo finished; [message] says which. */
        data class Done(@StringRes val message: Int) : Result()
    }

    const val MIB = 1024L * 1024
    private const val MAX_JSON = MIB
    private const val MAX_PICTURE = 30 * MIB
    private const val MAX_SLIDE = 8 * MIB
    private const val MAX_THEME_ENTRIES = 120
    private const val MAX_BACKUP_ENTRIES = 400
    private const val MAX_THEME_BYTES = 256 * MIB
    private const val MAX_BACKUP_BYTES = 320 * MIB
    private const val SPACE_MARGIN = 8 * MIB
    private val SLIDE_NAME = Regex("^slide-[0-2][0-9]\\.jpg$")
    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.ROOT)

    /** Test seams; restored by [resetForTest]. */
    @Volatile internal var usableSpace: (File) -> Long = { it.usableSpace }
    @Volatile internal var openOut: (File) -> FileOutputStream = { FileOutputStream(it) }

    internal fun resetForTest() {
        usableSpace = { it.usableSpace }
        openOut = { FileOutputStream(it) }
    }

    /** Letters, digits, space, `-` and `_` stay; anything else becomes a space. Runs of spaces collapse; 1–40 characters, else "theme". */
    fun sanitizeName(raw: String): String {
        val sb = StringBuilder()
        for (ch in raw) {
            val keep = Character.isLetterOrDigit(ch) || ch == ' ' || ch == '-' || ch == '_' ||
                Character.getType(ch) == Character.NON_SPACING_MARK.toInt()
            sb.append(if (keep) ch else ' ')
        }
        return sb.toString().trim().replace(Regex(" {2,}"), " ").take(ShareManifest.MAX_NAME).trim().ifEmpty { "theme" }
    }

    fun exportTheme(ctx: Context, name: String, dir: UsbDir, progress: (Int) -> Unit, cancelled: () -> Boolean): Result {
        val clean = sanitizeName(name)
        return run(ctx, dir, backup = false, base = clean, manifestName = clean, now = Instant.now(), progress, cancelled)
    }

    fun exportBackup(ctx: Context, dir: UsbDir, now: Instant, progress: (Int) -> Unit, cancelled: () -> Boolean): Result {
        val base = "SongHome-backup-" + STAMP.format(now.atZone(ZoneId.systemDefault()))
        return run(ctx, dir, backup = true, base = base, manifestName = base, now = now, progress, cancelled)
    }

    private class Entry(val name: String, val text: String?, val file: File?, val size: Long)

    private fun run(
        ctx: Context, dir: UsbDir, backup: Boolean, base: String, manifestName: String, now: Instant,
        progress: (Int) -> Unit, cancelled: () -> Boolean,
    ): Result {
        val app = ctx.applicationContext
        val sp = app.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
        // Backups carry personal data: not while valet mode is on (a theme has none and is always allowed).
        if (backup && sp.safeBoolean("valetOn", false)) return Result.Failed(R.string.share_valet_on)
        if (cancelled()) return Result.Failed(R.string.share_cancelled)
        if (!dir.dir.isDirectory) return Result.Failed(R.string.share_usb_removed)
        val entries = try {
            collect(app, sp, backup, now, manifestName)
        } catch (e: ExportException) {
            return Result.Failed(e.error.reason)
        } catch (e: IOException) {
            Log.w(TAG, "export: cannot read the files to save", e)
            return Result.Failed(R.string.share_write_failed)
        }
        val total = entries.sumOf { it.size }
        val mediaTotal = entries.filter { it.file != null }.sumOf { it.size }
        if (entries.size > (if (backup) MAX_BACKUP_ENTRIES else MAX_THEME_ENTRIES) || total > (if (backup) MAX_BACKUP_BYTES else MAX_THEME_BYTES)) {
            return Result.Failed(R.string.share_too_big)
        }
        if (usableSpace(dir.dir) < total + SPACE_MARGIN) return Result.Failed(R.string.share_no_space_usb)

        val suffix = if (backup) ShareVolumes.Kind.BACKUP.suffix else ShareVolumes.Kind.THEME.suffix
        val final = freeName(dir.dir, base, suffix)
        val tmp = File(dir.dir, final.name + ".tmp")
        try {
            progress(0)
            val fos = openOut(tmp)
            var closed = false
            try {
                val writer = ShareZipWriter(BufferedOutputStream(fos, 64 * 1024))
                var copied = 0L
                var last = -1
                for (e in entries) {
                    if (cancelled()) throw ShareCancelled()
                    if (e.text != null) writer.json(e.name, e.text) else writer.file(e.name, e.file!!, { n ->
                        copied += n
                        val pct = if (mediaTotal <= 0) 0 else minOf(99L, copied * 100 / mediaTotal).toInt()
                        if (pct != last) { last = pct; progress(pct) }
                    }, cancelled)
                }
                writer.finish()
                fos.fd.sync()
                closed = true
                writer.close()
            } finally {
                if (!closed) try { fos.close() } catch (e: IOException) { /* the stick may be gone */ }
            }
            if (final.exists() || !tmp.renameTo(final)) throw IOException("could not rename ${tmp.name}")
            progress(100)
            return Result.Saved(final)
        } catch (e: ShareCancelled) {
            tmp.delete()
            return Result.Failed(R.string.share_cancelled)
        } catch (e: IOException) {
            Log.w(TAG, "export failed", e)
            tmp.delete()
            val msg = e.message.orEmpty()
            return Result.Failed(
                when {
                    !dir.dir.isDirectory -> R.string.share_usb_removed
                    msg.contains("ENOSPC") || msg.contains("No space", ignoreCase = true) -> R.string.share_no_space_usb
                    else -> R.string.share_write_failed
                }
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "export failed", e)
            tmp.delete()
            return Result.Failed(R.string.share_write_failed)
        }
    }

    private fun freeName(dir: File, base: String, suffix: String): File {
        var i = 1
        while (true) {
            val n = if (i == 1) base + suffix else "$base ($i)$suffix"
            val f = File(dir, n)
            if (!f.exists() && !File(dir, "$n.tmp").exists()) return f
            i++
        }
    }

    /** Everything that goes into the file, in order, with sizes; reads (and checks the size of) the sources but writes nothing. */
    private fun collect(app: Context, sp: android.content.SharedPreferences, backup: Boolean, now: Instant, manifestName: String): List<Entry> {
        val scope = if (backup) PrefsCodec.Scope.BACKUP else PrefsCodec.Scope.THEME
        val out = ArrayList<Entry>()
        fun text(name: String, s: String) {
            val bytes = s.toByteArray(Charsets.UTF_8).size.toLong()
            if (bytes > MAX_JSON) throw ExportException(ExportError.TOO_BIG)
            out.add(Entry(name, s, null, bytes))
        }
        fun media(name: String, f: File, max: Long) {
            val n = f.length()
            if (n > max) throw ExportException(ExportError.TOO_BIG)
            out.add(Entry(name, null, f, n))
        }
        text("manifest.json", ShareManifest.json(if (backup) ShareManifest.FORMAT_BACKUP else ShareManifest.FORMAT_THEME, manifestName, now))
        val prefs: JsonObject = PrefsCodec.export(sp, scope)
        val prefsAt = out.size
        out.add(Entry("prefs.json", "", null, 0)) // filled in below, once the wallpaper media are known
        val layouts = LayoutCodec.collectLayoutFiles(app, if (backup) LayoutCodec::forExport else LayoutCodec::forTheme)
        for ((n, t) in layouts) text(n, t)
        if (backup) {
            val folders = File(app.filesDir, "folders.json")
            if (folders.isFile) text("folders.json", folders.readText())
            text("usage.json", usageJson(app))
            languageJson(app)?.let { text("language.json", it) }
        }
        // The wallpaper's media, by the kind the prefs say; a kind whose media are missing is written as "none".
        val files = app.filesDir
        val wallpaperEntries = out.size
        when (prefs[PrefsCodec.WALLPAPER_KIND]?.jsonPrimitive?.content) {
            "picture" -> {
                val f = File(files, "wallpaper")
                val ext = sniffPicture(f)
                if (ext != null) media("media/wallpaper.$ext", f, MAX_PICTURE)
            }
            "video" -> {
                val f = File(files, VideoFiles.STORED_NAME)
                if (f.isFile) media("media/wallpaper.mp4", f, VideoRules.MAX_BYTES)
            }
            "slideshow" -> {
                val slides = Slideshow.slides(File(files, Slideshow.DIR)).take(Slideshow.MAX_SLIDES)
                if (slides.size >= 2) slides.forEachIndexed { i, f -> media("media/slideshow/slide-%02d.jpg".format(Locale.ROOT, i), f, MAX_SLIDE) }
            }
        }
        val kind = prefs[PrefsCodec.WALLPAPER_KIND]?.jsonPrimitive?.content ?: "none"
        val fixed = if (kind.startsWith("scene:") || kind == "none" || out.size > wallpaperEntries) prefs else {
            JsonObject(prefs.filterKeys { it != "wallpaperMode" } + (PrefsCodec.WALLPAPER_KIND to JsonPrimitive("none")))
        }
        val prefsText = fixed.toString()
        out[prefsAt] = Entry("prefs.json", prefsText, null, prefsText.toByteArray(Charsets.UTF_8).size.toLong())
        val night = File(files, "wallpaper.night")
        if (prefsHasNight(sp) && night.isFile && sniffPicture(night) != null) media("media/night.jpg", night, MAX_PICTURE)
        if (backup) {
            File(files, PeoplePhotos.DIR).listFiles { f -> f.isFile && Contact.PHOTO_NAME.matches(f.name) }
                ?.sortedBy { it.name }?.forEach { media("people/${it.name}", it, MAX_SLIDE) }
            File(files, PhotoFrames.DIR).listFiles { f -> f.isDirectory && Card.FRAME_NAME.matches(f.name) }
                ?.sortedBy { it.name }?.forEach { d ->
                    d.listFiles { f -> f.isFile && SLIDE_NAME.matches(f.name) }?.sortedBy { it.name }
                        ?.forEach { media("frames/${d.name}/${it.name}", it, MAX_SLIDE) }
                }
        }
        return out
    }

    private fun prefsHasNight(sp: android.content.SharedPreferences): Boolean =
        !(sp.all["nightWallpaperPath"] as? String).isNullOrEmpty()

    /** The picture type of [f] by its first bytes ("jpg", "png", "webp"), or null when it is none of them or missing. */
    private fun sniffPicture(f: File): String? {
        if (!f.isFile) return null
        val h = ByteArray(12)
        val n = try { f.inputStream().use { it.read(h) } } catch (e: IOException) { return null }
        if (n < 12) return null
        fun b(i: Int) = h[i].toInt() and 0xFF
        return when {
            b(0) == 0xFF && b(1) == 0xD8 && b(2) == 0xFF -> "jpg"
            b(0) == 0x89 && b(1) == 'P'.code && b(2) == 'N'.code && b(3) == 'G'.code -> "png"
            String(h, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(h, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "webp"
            else -> null
        }
    }

    private fun usageJson(app: Context): String {
        val sp = app.getSharedPreferences("songhome_usage", Context.MODE_PRIVATE)
        val m = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        for ((k, v) in sp.all.toSortedMap()) if (v is Int && v > 0 && k.length in 1..400) m[k] = JsonPrimitive(v)
        return JsonObject(m).toString()
    }

    /** `files/language.json` rewritten from its two known fields, or null when missing or unusable. */
    private fun languageJson(app: Context): String? = try {
        val f = File(app.filesDir, "language.json")
        if (!f.isFile || f.length() > 256) null else {
            val o = JSONObject(f.readText())
            val lang = o.optString("lang")
            val digits = o.optString("digits")
            if (lang in setOf("system", "en", "ar") && digits in setOf("latn", "arab")) "{\"lang\":\"$lang\",\"digits\":\"$digits\"}" else null
        }
    } catch (e: Exception) {
        null
    }

    private const val TAG = "SongHome"
}
