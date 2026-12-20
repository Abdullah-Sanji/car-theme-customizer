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
open class WallpaperFiles(
    private val storageRoot: File = File("/storage"),
    private val pictures: File = File("/sdcard/Pictures"),
) {
    /**
     * Images and MP4 videos found at the top level and one folder down in every USB volume (all of /storage except
     * `emulated` and `self`) and in the Pictures folder. Unreadable places are skipped.
     */
    open fun list(): List<File> {
        val roots = ArrayList<File>()
        for (v in safeList(storageRoot)) {
            if (v.name != "emulated" && v.name != "self") roots.add(v)
        }
        roots.add(pictures)
        val found = LinkedHashSet<File>()
        for (root in roots) {
            for (entry in safeList(root)) {
                if (entry.isDirectory) {
                    for (child in safeList(entry)) if (isCandidate(child)) found.add(child)
                } else if (isCandidate(entry)) {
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

    private fun isCandidate(f: File): Boolean =
        !f.name.startsWith(".") && f.isFile && f.extension.lowercase().let { it in EXTENSIONS || it == VideoFiles.EXTENSION }

    companion object {
        const val TAG = "SongHome"
        const val MAX_RESULTS = 300
        val EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        const val STORED_NAME = "wallpaper"

        /** Seam so tests can point the picker at temp dirs. */
        @Volatile
        var factory: () -> WallpaperFiles = { WallpaperFiles() }

        /** Serializes every change to the stored wallpaper files (photo, video, default). */
        internal val installLock = Any()

        /**
         * Removes leftovers of installs that died mid-copy, of both kinds ("wallpaper.*.tmp" and
         * "wallpaper.mp4.*.tmp"). Call with [installLock] held (installs are serialized, so none is in flight).
         */
        /** Set (under [installLock]) once this process installed or removed a wallpaper; startup reconciliation then stands down. */
        @Volatile
        internal var changedThisProcess = false

        /** Off in unit tests (they call [reconcile] directly); see [scheduleStartupReconcile]. */
        @Volatile
        internal var startupReconcileEnabled = true

        /**
         * Once per main-process start, after prefs load: runs [reconcile] off the main thread. Main thread only.
         */
        fun scheduleStartupReconcile(ctx: Context) {
            val appCtx = ctx.applicationContext
            Prefs.whenLoaded(appCtx) {
                if (!startupReconcileEnabled) return@whenLoaded
                val prefs = Prefs.get(appCtx) ?: return@whenLoaded
                app.songhome.launcher.Background.run { if (startupReconcileEnabled) reconcile(appCtx, prefs) }
            }
        }

        /**
         * Brings the stored files and prefs back in line after a crash or process death mid-change: a
         * wallpaper whose file is gone is cleared, the stored file of the kind prefs do not reference is
         * deleted, and stale temps are removed. Under [installLock]; does nothing if this process already
         * changed the wallpaper (prefs may not have caught up with that install yet). Disk work: off-main.
         */
        fun reconcile(ctx: Context, prefs: Prefs) = synchronized(installLock) {
            if (changedThisProcess) return@synchronized
            val dir = ctx.filesDir
            deleteStaleTemps(dir)
            val photo = File(dir, STORED_NAME)
            val video = File(dir, VideoFiles.STORED_NAME)
            val path = prefs.wallpaperPath
            if (path != null && !File(path).isFile) {
                Log.w(TAG, "stored wallpaper missing; using the default background")
                prefs.setWallpaper(null, isVideo = false)
            }
            val keep = prefs.wallpaperPath?.let { canonical(File(it)) }
            for (f in listOf(photo, video)) {
                if (f.exists() && canonical(f) != keep) f.delete()
            }
        }

        private fun canonical(f: File): String = try { f.canonicalPath } catch (e: IOException) { f.absolutePath }

        internal fun resetForTest() {
            changedThisProcess = false
            startupReconcileEnabled = false
        }

        internal fun deleteStaleTemps(dir: File) {
            dir.listFiles { f -> f.name.startsWith("$STORED_NAME.") && f.name.endsWith(".tmp") }?.forEach { it.delete() }
        }

        /**
         * Copies [source] into app storage as the wallpaper (unique temp file + atomic rename under a
         * process-wide lock, so a failure or a concurrent install never damages the current wallpaper)
         * and returns the stored file. Throws if [source] is not an image that [decode] would accept
         * on this screen. Replaces a stored video wallpaper ([VideoFiles.STORED_NAME] is deleted).
         */
        fun install(ctx: Context, source: File): File = synchronized(installLock) {
            val dm = ctx.resources.displayMetrics
            val dir = ctx.filesDir
            dir.mkdirs()
            val target = File(dir, STORED_NAME)
            deleteStaleTemps(dir)
            val tmp = File.createTempFile("$STORED_NAME.", ".tmp", dir)
            try {
                source.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                if (plan(tmp.path, dm.widthPixels, dm.heightPixels) == null) {
                    throw IOException("not a usable image: ${source.name}")
                }
                try {
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (e: AtomicMoveNotSupportedException) {
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                tmp.delete() // no-op after a successful move
            }
            File(dir, VideoFiles.STORED_NAME).delete()
            changedThisProcess = true
            target
        }

        const val MAX_BITMAP_BYTES = 24L * 1024 * 1024

        /** True if the first bytes look like PNG, JPEG or WebP; keeps junk away from the native decoder. */
        private fun looksLikeImage(path: String): Boolean = try {
            java.io.FileInputStream(path).use { f ->
                val h = ByteArray(12)
                var n = 0
                while (n < h.size) {
                    val r = f.read(h, n, h.size - n)
                    if (r < 0) break
                    n += r
                }
                n >= 12 && (
                    (h[0] == 0x89.toByte() && h[1] == 'P'.code.toByte() && h[2] == 'N'.code.toByte() && h[3] == 'G'.code.toByte()) ||
                        (h[0] == 0xFF.toByte() && h[1] == 0xD8.toByte()) ||
                        (String(h, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(h, 8, 4, Charsets.ISO_8859_1) == "WEBP")
                    )
            }
        } catch (t: Throwable) {
            false
        }

        const val MAX_SOURCE_PIXELS = 100_000_000L

        /**
         * The inSampleSize to decode [path] with, or null if it is not a usable image. The smallest power of
         * two that leaves both sides at most 2 x the larger screen side AND the ARGB_8888 result within
         * [MAX_BITMAP_BYTES]. Sources over [MAX_SOURCE_PIXELS] are rejected (too slow and heavy for the unit).
         * Reads only the image header.
         */
        fun plan(path: String, screenW: Int, screenH: Int): Int? {
            if (!looksLikeImage(path)) return null
            val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            try { BitmapFactory.decodeFile(path, b) } catch (t: Throwable) { return null }
            if (b.outWidth <= 0 || b.outHeight <= 0) return null
            if (b.outWidth.toLong() * b.outHeight > MAX_SOURCE_PIXELS) return null
            val cap = 2L * maxOf(screenW, screenH, 1)
            var sample = 1
            while (true) {
                val w = (b.outWidth + sample - 1) / sample
                val h = (b.outHeight + sample - 1) / sample
                if (w <= cap && h <= cap && w.toLong() * h * 4 <= MAX_BITMAP_BYTES) return sample
                sample *= 2
            }
        }

        /** Decodes [path] as [plan] says. Null if unusable or unreadable (the plain background is shown). */
        fun decode(path: String, screenW: Int, screenH: Int): Bitmap? = try {
            plan(path, screenW, screenH)?.let { sample ->
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        } catch (t: Throwable) { // includes OutOfMemoryError
            Log.w(TAG, "wallpaper decode failed", t)
            null
        }

        /** Removes the stored photo and video (best effort). */
        fun deleteStored(ctx: Context) {
            try {
                synchronized(installLock) {
                    val dir = ctx.filesDir
                    File(dir, STORED_NAME).delete()
                    File(dir, VideoFiles.STORED_NAME).delete()
                    changedThisProcess = true
                }
            } catch (t: Throwable) { }
        }
    }
}
