package app.songhome.launcher.share

import androidx.annotation.StringRes
import app.songhome.launcher.R
import app.songhome.launcher.settings.VideoRules
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Thrown inside a job when the driver stopped it; the job's partial output is thrown away. */
class ShareCancelled : IOException("cancelled")

/** The file format shared by themes and backups: which entry names exist and a writer for them. */
object ShareZip {
    const val FORMAT_VERSION = 1

    /** Every entry name a theme or backup may hold; anything else is never written and (Task 6) never read. */
    private val ALLOWED = listOf(
        Regex("^manifest\\.json$"),
        Regex("^prefs\\.json$"),
        Regex("^folders\\.json$"),
        Regex("^usage\\.json$"),
        Regex("^language\\.json$"),
        Regex("^layouts/(landscape|portrait|pages-landscape|pages-portrait)\\.json$"),
        Regex("^layouts/page-(landscape|portrait)-[a-z0-9]{8}\\.json$"),
        Regex("^media/wallpaper\\.(jpg|png|webp|mp4)$"),
        Regex("^media/night\\.jpg$"),
        Regex("^media/slideshow/slide-[0-2][0-9]\\.jpg$"),
        Regex("^people/[a-z0-9]{8}\\.jpg$"),
        Regex("^frames/[a-z0-9]{8}/slide-[0-2][0-9]\\.jpg$"),
    )

    /** What a theme may hold: the allowlist without folders, usage, language, people and frames. */
    fun isAllowed(name: String): Boolean = ALLOWED.any { it.matches(name) }

    const val MIB = 1024L * 1024
    const val MAX_SOURCE_BYTES = 320 * MIB
    const val MAX_THEME_ENTRIES = 120
    const val MAX_BACKUP_ENTRIES = 400
    const val MAX_JSON = MIB
    /** All JSON entries together (they are held in memory): a crafted file can't fill the launcher's heap. */
    const val MAX_JSON_TOTAL = 8 * MIB
    /** Extra page files a file may hold: both orientations' extra pages. */
    const val MAX_PAGE_ENTRIES = 2 * (app.songhome.launcher.layout.PageStore.MAX_PAGES - 1)
    const val MAX_PICTURE = 30 * MIB
    const val MAX_SLIDE = 8 * MIB
    const val MAX_THEME_BYTES = 256 * MIB
    const val MAX_BACKUP_BYTES = 320 * MIB

    fun isAllowedInTheme(name: String): Boolean = isAllowed(name) && !(
        name == "folders.json" || name == "usage.json" || name == "language.json" ||
            name.startsWith("people/") || name.startsWith("frames/")
        )
}

/**
 * Writes a zip with `java.util.zip` only. Every name must be on the allowlist (a name that is not is a programming error and
 * throws [IllegalArgumentException]). JSON is deflated; media are stored at [Deflater.NO_COMPRESSION] (JPEG and MP4 don't
 * shrink, and it saves the head unit's CPU). Call [finish] to write the central directory, then close the stream yourself
 * (or use [close]).
 */
class ShareZipWriter(out: OutputStream) {
    private val zip = ZipOutputStream(out)
    private val buf = ByteArray(64 * 1024)

    fun json(name: String, text: String) {
        require(ShareZip.isAllowed(name)) { "not an allowed entry name: $name" }
        zip.setLevel(Deflater.DEFAULT_COMPRESSION)
        zip.putNextEntry(ZipEntry(name))
        zip.write(text.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    /** Copies [src] in; [progress] gets the bytes of each chunk, and [cancelled] is asked before each one (then [ShareCancelled]). */
    fun file(name: String, src: File, progress: (Long) -> Unit, cancelled: () -> Boolean) {
        require(ShareZip.isAllowed(name)) { "not an allowed entry name: $name" }
        zip.setLevel(Deflater.NO_COMPRESSION)
        zip.putNextEntry(ZipEntry(name))
        src.inputStream().use { input ->
            while (true) {
                if (cancelled()) throw ShareCancelled()
                val n = input.read(buf)
                if (n < 0) break
                zip.write(buf, 0, n)
                progress(n.toLong())
            }
        }
        zip.closeEntry()
    }

    /** Writes the central directory and flushes; the underlying stream stays open (the caller syncs and closes it). */
    fun finish() {
        zip.finish()
        zip.flush()
    }

    fun close() = zip.close()
}

/**
 * Reads a theme or backup zip that came from a USB stick — untrusted — into [stagingDir], all or nothing. Uses the central
 * directory (`ZipFile`) and checks, in order: the entry count cap, duplicate names (the whole file is damaged), the allowlist
 * for [kind] (other names are ignored, never extracted), name sanity (`..`, a leading `/`, `\`, NUL, and the canonical path
 * must stay inside [stagingDir]), then streams each entry through a counting copy with per-entry and total caps on the REAL
 * bytes (the sizes in the headers are never trusted). `manifest.json` is copied and checked first, so a wrong or newer file
 * is turned down before anything big is copied. JSON entries are returned as text, media as files under [stagingDir]. Nothing
 * is executed or interpreted beyond that. Any failure deletes [stagingDir]. Disk work: off the main thread only.
 */
class ShareZipReader(private val file: File, private val kind: ShareVolumes.Kind, private val stagingDir: File) {
    sealed class Read {
        data class Ok(val manifest: Manifest, val json: Map<String, String>, val media: Map<String, File>) : Read()
        data class Bad(@StringRes val reason: Int) : Read()
    }

    private class Stop(@StringRes val reason: Int) : Exception()

    /** Real bytes written so far (tests check a bomb stops near its cap). */
    var bytesWritten = 0L
        private set

    private val theme = kind == ShareVolumes.Kind.THEME

    fun read(cancelled: () -> Boolean = { false }): Read = try {
        readOrThrow(cancelled)
    } catch (e: Stop) {
        stagingDir.deleteRecursively()
        Read.Bad(e.reason)
    } catch (e: IOException) { // includes ZipException: not a zip, a broken central directory, a CRC mismatch
        stagingDir.deleteRecursively()
        Read.Bad(R.string.share_damaged)
    } catch (e: RuntimeException) {
        stagingDir.deleteRecursively()
        Read.Bad(R.string.share_damaged)
    }

    private fun readOrThrow(cancelled: () -> Boolean): Read {
        ZipFile(file).use { zip ->
            val entries = ArrayList<ZipEntry>()
            val max = if (theme) ShareZip.MAX_THEME_ENTRIES else ShareZip.MAX_BACKUP_ENTRIES
            for (e in zip.entries()) {
                entries.add(e)
                if (entries.size > max) throw Stop(R.string.share_too_big)
            }
            val names = HashSet<String>()
            for (e in entries) if (!names.add(e.name)) throw Stop(R.string.share_damaged)
            val wanted = entries.filter { !it.isDirectory && allowed(it.name) && sane(it.name) }
                .sortedBy { if (it.name == "manifest.json") 0 else 1 }
            if (wanted.firstOrNull()?.name != "manifest.json") throw Stop(R.string.share_damaged)
            if (wanted.count { it.name.startsWith("layouts/page-") } > ShareZip.MAX_PAGE_ENTRIES) throw Stop(R.string.share_too_big)
            stagingDir.mkdirs()
            val json = LinkedHashMap<String, String>()
            val media = LinkedHashMap<String, File>()
            val totalCap = if (theme) ShareZip.MAX_THEME_BYTES else ShareZip.MAX_BACKUP_BYTES
            var total = 0L
            var jsonTotal = 0L
            var manifest: Manifest? = null
            for (e in wanted) {
                if (cancelled()) throw Stop(R.string.share_cancelled)
                val cap = capFor(e.name)
                if (e.name.endsWith(".json")) {
                    val bytes = ByteArrayOutputStream()
                    val n = copy(zip.getInputStream(e), bytes, cap, minOf(totalCap - total, ShareZip.MAX_JSON_TOTAL - jsonTotal), cancelled)
                    total += n
                    jsonTotal += n
                    json[e.name] = bytes.toString("UTF-8")
                } else {
                    val out = File(stagingDir, e.name)
                    out.parentFile?.mkdirs()
                    total += FileOutputStream(out).use { copy(zip.getInputStream(e), it, cap, totalCap - total, cancelled) }
                    media[e.name] = out
                }
                if (e.name == "manifest.json") manifest = checkManifest(json.getValue("manifest.json"))
            }
            return Read.Ok(manifest ?: throw Stop(R.string.share_damaged), json, media)
        }
    }

    private fun allowed(name: String) = if (theme) ShareZip.isAllowedInTheme(name) else ShareZip.isAllowed(name)

    /** Defence in depth (the allowlist already excludes all of these). */
    private fun sane(name: String): Boolean {
        if (name.isEmpty() || name.contains("..") || name.startsWith("/") || name.contains('\\') || name.contains('\u0000')) return false
        return try {
            val root = stagingDir.canonicalPath + File.separator
            File(stagingDir, name).canonicalPath.startsWith(root)
        } catch (e: IOException) {
            false
        }
    }

    private fun capFor(name: String): Long = when {
        name.endsWith(".json") -> ShareZip.MAX_JSON
        name == "media/wallpaper.mp4" -> VideoRules.MAX_BYTES
        name.startsWith("media/wallpaper.") || name == "media/night.jpg" -> ShareZip.MAX_PICTURE
        else -> ShareZip.MAX_SLIDE // slides, people photos, frame pictures
    }

    /** Copies at most [cap] (and [totalLeft]) real bytes; one more byte than allowed stops the read as too big. */
    private fun copy(input: InputStream, out: OutputStream, cap: Long, totalLeft: Long, cancelled: () -> Boolean): Long {
        val limit = minOf(cap, totalLeft)
        val buf = ByteArray(64 * 1024)
        var n = 0L
        input.use {
            while (true) {
                if (cancelled()) throw Stop(R.string.share_cancelled)
                val want = minOf(buf.size.toLong(), limit - n + 1).toInt()
                val r = it.read(buf, 0, want)
                if (r < 0) break
                if (n + r > limit) throw Stop(R.string.share_too_big)
                out.write(buf, 0, r)
                n += r
                bytesWritten += r
            }
        }
        return n
    }

    private fun checkManifest(text: String): Manifest {
        val o = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: throw Stop(R.string.share_damaged)
        val format = (o["format"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (format != ShareManifest.FORMAT_THEME && format != ShareManifest.FORMAT_BACKUP) throw Stop(R.string.share_wrong_kind)
        val version = (o["formatVersion"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull ?: throw Stop(R.string.share_damaged)
        if (version > ShareZip.FORMAT_VERSION) throw Stop(R.string.share_newer_version)
        if (version != ShareZip.FORMAT_VERSION) throw Stop(R.string.share_damaged)
        val expected = if (theme) ShareManifest.FORMAT_THEME else ShareManifest.FORMAT_BACKUP
        if (format != expected) throw Stop(R.string.share_wrong_kind)
        val name = (o["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty().take(ShareManifest.MAX_NAME)
        val created = (o["created"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty().take(40)
        return Manifest(format, version, name, created)
    }
}
