package app.songhome.launcher.settings

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.Log
import java.io.File

/**
 * The copy loop shared by the wallpaper slideshow ([Slideshow.install]) and photo frames: the pictures of a folder
 * (by name) become upright JPEGs no longer than a given side, `slide-00.jpg` … in a temp dir. Disk and decode work:
 * never on the main thread.
 */
object SlideImporter {
    const val JPEG_QUALITY = 90

    /**
     * Copies up to [maxCount] pictures of [folder] into [destTmp] as `slide-NN.jpg`, each at most [maxSide] on its
     * longer side. Files that cannot be decoded are skipped. [progress] gets (files looked at, files in the folder)
     * after each. Throws [WallpaperCancelledException] as soon as [isCurrent] turns false (what was written stays in
     * [destTmp] for the caller to delete). Returns the number written.
     */
    fun importInto(
        folder: File,
        destTmp: File,
        maxSide: Int,
        maxCount: Int,
        isCurrent: () -> Boolean,
        progress: (Int, Int) -> Unit,
    ): Int {
        val candidates = (folder.listFiles()?.toList() ?: emptyList()).filter { isPicture(it) }.sortedBy { it.name.lowercase() }
        var saved = 0
        for ((i, src) in candidates.withIndex()) {
            if (!isCurrent()) throw WallpaperCancelledException()
            if (saved >= maxCount) break
            if (convert(src, File(destTmp, "slide-%02d.jpg".format(java.util.Locale.ROOT, saved)), maxSide)) saved++
            progress(i + 1, candidates.size)
        }
        return saved
    }

    internal fun isPicture(f: File) = !f.name.startsWith(".") && f.isFile && f.extension.lowercase() in WallpaperFiles.EXTENSIONS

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

    /** One picture to one slide; false (and no file) on any failure, out of memory included. Also re-encodes imported pictures (`share/ShareImport`). */
    internal fun convert(src: File, out: File, maxSide: Int): Boolean {
        var decoded: Bitmap? = null
        var turned: Bitmap? = null
        var scaled: Bitmap? = null
        try {
            val sample = WallpaperFiles.plan(src.path, maxSide, maxSide) ?: return false
            decoded = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return false
            val rotation = exifRotation(src.path)
            turned = if (rotation == 0) decoded else Bitmap.createBitmap(
                decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(rotation.toFloat()) }, true,
            )
            val (w, h) = scaledSize(turned.width, turned.height, maxSide)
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
