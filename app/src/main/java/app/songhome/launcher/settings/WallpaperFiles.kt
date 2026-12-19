package app.songhome.launcher.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Everything the wallpaper feature does with files. All of it is disk work: never on the main thread.
 */
class WallpaperFiles(
    private val storageRoot: File = File("/storage"),
    private val pictures: File = File("/sdcard/Pictures"),
) {
    /**
     * Images found at the top level and one folder down in every USB volume (all of /storage except
     * `emulated` and `self`) and in the Pictures folder. Unreadable places are skipped.
     */
    fun list(): List<File> {
        val roots = ArrayList<File>()
        for (v in safeList(storageRoot)) {
            if (v.name != "emulated" && v.name != "self") roots.add(v)
        }
        roots.add(pictures)
        val found = LinkedHashSet<File>()
        for (root in roots) {
            for (entry in safeList(root)) {
                if (entry.isDirectory) {
                    for (child in safeList(entry)) if (isImage(child)) found.add(child)
                } else if (isImage(entry)) {
                    found.add(entry)
                }
                if (found.size >= MAX_RESULTS) return sorted(found)
            }
        }
        return sorted(found)
    }

    private fun sorted(files: Collection<File>) = files.sortedBy { it.path.lowercase() }

    private fun safeList(dir: File): List<File> = try {
        dir.listFiles()?.toList() ?: emptyList()
    } catch (t: Throwable) {
        Log.w(TAG, "cannot list $dir", t)
        emptyList()
    }

    private fun isImage(f: File): Boolean =
        !f.name.startsWith(".") && f.isFile && f.extension.lowercase() in EXTENSIONS

    companion object {
        const val TAG = "SongHome"
        const val MAX_RESULTS = 300
        val EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        const val STORED_NAME = "wallpaper"

        /** Seam so tests can point the picker at temp dirs. */
        @Volatile
        var factory: () -> WallpaperFiles = { WallpaperFiles() }

        /**
         * Copies [source] into app storage as the wallpaper (tmp file + rename, so a failure never
         * damages the current wallpaper) and returns the stored file. Throws if [source] is not a
         * decodable image.
         */
        fun install(ctx: Context, source: File): File {
            val dir = ctx.filesDir
            dir.mkdirs()
            val target = File(dir, STORED_NAME)
            val tmp = File(dir, "$STORED_NAME.tmp")
            try {
                source.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(tmp.path, b)
                if (b.outWidth <= 0 || b.outHeight <= 0) throw IOException("not an image: ${source.name}")
                try {
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (e: AtomicMoveNotSupportedException) {
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                tmp.delete() // no-op after a successful move
            }
            return target
        }

        /** Removes the stored copy (best effort). */
        fun deleteStored(ctx: Context) {
            try { File(ctx.filesDir, STORED_NAME).delete() } catch (t: Throwable) { }
        }

        /**
         * Decodes [path] downsampled by the largest power of two that still leaves both sides at least
         * [maxW] x [maxH] (so centre-cropping never upscales more than 2x). Null if unreadable.
         */
        fun decode(path: String, maxW: Int, maxH: Int): Bitmap? = try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null
            else {
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= maxW && bounds.outHeight / (sample * 2) >= maxH) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        } catch (t: Throwable) { // includes OutOfMemoryError: fall back to the plain background
            Log.w(TAG, "wallpaper decode failed", t)
            null
        }
    }
}
