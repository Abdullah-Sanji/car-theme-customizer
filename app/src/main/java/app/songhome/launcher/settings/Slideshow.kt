package app.songhome.launcher.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The wallpaper slideshow's files: up to [MAX_SLIDES] pictures from one folder, copied into app storage as
 * downsized JPEGs (`files/slideshow/slide-00.jpg` …) so a USB stick can be removed. Disk and decode work only:
 * [install] runs on the wallpaper thread, never on main.
 */
object Slideshow {
    const val MAX_SLIDES = 30
    const val SLIDE_MAX_SIDE = 1920
    const val JPEG_QUALITY = 90
    const val DIR = "slideshow"
    const val NO_USABLE = "No usable pictures in this folder."
    private const val TMP_SUFFIX = ".tmpdir"
    private val SLIDE_NAME = Regex("slide-\\d+\\.jpg")

    /** The stored slides of [dir], in order. */
    fun slides(dir: File): List<File> =
        dir.listFiles { f -> f.isFile && SLIDE_NAME.matches(f.name) }?.sortedBy { it.name } ?: emptyList()

    /** `index` of the slide to show at [nowMs]: the slides take turns, one per [minutes]. */
    fun index(nowMs: Long, minutes: Int, count: Int): Int = ((nowMs / (minutes * 60_000L)) % count).toInt()

    internal fun scaledSize(w: Int, h: Int, maxSide: Int): Pair<Int, Int> {
        val longest = maxOf(w, h)
        if (longest <= maxSide) return w to h
        val f = maxSide.toDouble() / longest
        return maxOf(1, Math.round(w * f).toInt()) to maxOf(1, Math.round(h * f).toInt())
    }

    /** 0, 90, 180 or 270 degrees the picture must be turned clockwise to be upright; any error gives 0. */
    internal fun exifRotation(path: String): Int = try {
        when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    } catch (t: Throwable) {
        0
    }

    private fun isPicture(f: File) = !f.name.startsWith(".") && f.isFile && f.extension.lowercase() in WallpaperFiles.EXTENSIONS

    /** Temp dirs an install in this process is still filling; the stale sweep leaves them alone. */
    private val activeTmpDirs = HashSet<String>()
    private var tmpCounter = 0

    /** Removes `slideshow.<n>.tmpdir` leftovers of installs that died, except those in progress here. Under the install lock. */
    internal fun deleteStaleTempDirs(filesDir: File) {
        synchronized(activeTmpDirs) {
            filesDir.listFiles { f -> f.isDirectory && f.name.startsWith("$DIR.") && f.name.endsWith(TMP_SUFFIX) && f.name !in activeTmpDirs }
                ?.forEach { it.deleteRecursively() }
        }
    }

    private fun newTmpDir(filesDir: File): File = synchronized(activeTmpDirs) {
        var d: File
        do {
            tmpCounter++
            d = File(filesDir, "$DIR.${System.nanoTime()}.$tmpCounter$TMP_SUFFIX")
        } while (d.exists())
        d.mkdirs()
        activeTmpDirs.add(d.name)
        d
    }

    private fun releaseTmpDir(d: File) {
        d.deleteRecursively()
        synchronized(activeTmpDirs) { activeTmpDirs.remove(d.name) }
    }

    /**
     * Copies the pictures of [folder] (up to [MAX_SLIDES], by name) into a temp dir as JPEGs no longer than
     * [SLIDE_MAX_SIDE] on a side, upright, then commits: the temp dir becomes `files/slideshow`, the mode becomes
     * "slideshow" and the stored photo and video are deleted. Files that cannot be decoded are skipped. [progress]
     * gets (files looked at, files in the folder) after each. Throws [IOException] ([NO_USABLE]) with fewer than two
     * usable, and [WallpaperCancelledException] as soon as [choice] is no longer current; either way nothing changed.
     * Wallpaper thread only.
     */
    fun install(ctx: Context, folder: File, choice: Int, progress: (Int, Int) -> Unit): Int {
        val dir = ctx.filesDir
        dir.mkdirs()
        synchronized(WallpaperFiles.installLock) { deleteStaleTempDirs(dir) }
        if (!WallpaperFiles.isCurrent(choice)) throw WallpaperCancelledException()
        val prefs = Prefs.get(ctx) ?: Prefs.load(ctx) // disk read: before the lock
        val candidates = (folder.listFiles()?.toList() ?: emptyList()).filter { isPicture(it) }.sortedBy { it.name.lowercase() }
        val tmp = newTmpDir(dir)
        try {
            var saved = 0
            for ((i, src) in candidates.withIndex()) {
                if (!WallpaperFiles.isCurrent(choice)) throw WallpaperCancelledException()
                if (saved >= MAX_SLIDES) break
                if (convert(src, File(tmp, "slide-%02d.jpg".format(saved)))) saved++
                progress(i + 1, candidates.size)
            }
            if (saved < 2) throw IOException(NO_USABLE)
            WallpaperFiles.commit(choice) {
                val show = File(dir, DIR)
                val aside = newTmpDir(dir)
                try {
                    if (show.exists()) moveDir(show, File(aside, "old"))
                    moveDir(tmp, show)
                } finally {
                    releaseTmpDir(aside)
                }
                File(dir, WallpaperFiles.STORED_NAME).delete()
                File(dir, VideoFiles.STORED_NAME).delete()
                WallpaperFiles.changedThisProcess = true
                prefs.setWallpaperMode("slideshow")
            }
            return saved
        } finally {
            releaseTmpDir(tmp) // gone already after a successful commit
        }
    }

    private fun moveDir(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath())
        }
    }

    /** One picture to one slide; false (and no file) on any failure, out of memory included. */
    private fun convert(src: File, out: File): Boolean {
        var decoded: Bitmap? = null
        var turned: Bitmap? = null
        var scaled: Bitmap? = null
        try {
            val sample = WallpaperFiles.plan(src.path, SLIDE_MAX_SIDE, SLIDE_MAX_SIDE) ?: return false
            decoded = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return false
            val rotation = exifRotation(src.path)
            turned = if (rotation == 0) decoded else Bitmap.createBitmap(
                decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(rotation.toFloat()) }, true,
            )
            val (w, h) = scaledSize(turned.width, turned.height, SLIDE_MAX_SIDE)
            scaled = if (w == turned.width && h == turned.height) turned else Bitmap.createScaledBitmap(turned, w, h, true)
            val ok = out.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            if (!ok) out.delete()
            return ok
        } catch (t: Throwable) { // includes OutOfMemoryError
            Log.w(WallpaperFiles.TAG, "slideshow: skipping ${src.name}", t)
            out.delete()
            return false
        } finally {
            if (scaled != null && scaled !== turned) scaled.recycle()
            if (turned != null && turned !== decoded) turned.recycle()
            decoded?.recycle()
        }
    }
}
