package app.songhome.launcher.share

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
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
