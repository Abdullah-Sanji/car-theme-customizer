package app.songhome.launcher.people

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.os.Looper
import android.util.Log
import android.util.LruCache
import app.songhome.launcher.Background
import app.songhome.launcher.layout.Contact
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Random

/**
 * The pictures of favourite people: each one copied from a USB stick or Pictures into `files/people/<8>.jpg` as a
 * 192 x 192 JPEG (centre square, upright), so the stick can be removed. [import] and the decode in [load] run off
 * the main thread only.
 */
object PeoplePhotos {
    const val SIZE = 192
    const val DIR = "people"
    private const val QUALITY = 90
    private const val MAX_SOURCE_PIXELS = 100_000_000L
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
    private val random = Random()
    private val cache = LruCache<String, Bitmap>(12)

    /** Tests: told whether [import] runs on the main thread. */
    @Volatile internal var threadSeam: ((Boolean) -> Unit)? = null

    /** Tests: told the EXIF rotation applied. */
    @Volatile internal var rotationSeam: ((Int) -> Unit)? = null

    /** Tests: replaces the JPEG write of [import] (target file, bitmap). */
    @Volatile internal var writeSeam: ((File, Bitmap) -> Unit)? = null

    fun dir(ctx: Context): File = File(ctx.filesDir, DIR)

    /** A restore or undo replaced the pictures: forget the decoded ones. */
    fun clearCache() = cache.evictAll()

    internal fun resetForTest() {
        threadSeam = null
        rotationSeam = null
        writeSeam = null
        cache.evictAll()
    }

    private fun onMain() = Looper.getMainLooper().thread === Thread.currentThread()

    private fun newName(dir: File): String {
        while (true) {
            val n = buildString { repeat(8) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }
            if (!File(dir, "$n.jpg").exists()) return n
        }
    }

    /**
     * Copies [srcPath] into `files/people` and returns the new file name (`<8 a-z0-9>.jpg`), or null if it is not a
     * usable picture. Writes a temp file first and renames it, so a failure leaves nothing behind. Off main only.
     */
    fun import(ctx: Context, srcPath: String): String? {
        val main = onMain()
        threadSeam?.invoke(main)
        check(!main) { "PeoplePhotos.import must not run on the main thread" }
        var decoded: Bitmap? = null
        var turned: Bitmap? = null
        var square: Bitmap? = null
        var tmp: File? = null
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(srcPath, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0 || w.toLong() * h > MAX_SOURCE_PIXELS) return null
            var sample = 1
            while (minOf(w, h) / (sample * 2) >= SIZE) sample *= 2
            decoded = BitmapFactory.decodeFile(srcPath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val rotation = exifRotation(srcPath)
            rotationSeam?.invoke(rotation)
            turned = if (rotation == 0) decoded else Bitmap.createBitmap(
                decoded, 0, 0, decoded.width, decoded.height, Matrix().apply { postRotate(rotation.toFloat()) }, true,
            )
            square = centreSquare(turned)
            val dir = dir(ctx)
            dir.mkdirs()
            val name = newName(dir)
            tmp = File(dir, "$name.tmp")
            val seam = writeSeam
            if (seam != null) seam(tmp, square) else {
                tmp.outputStream().use { if (!square.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)) throw IOException("compress failed") }
            }
            Files.move(tmp.toPath(), File(dir, "$name.jpg").toPath(), StandardCopyOption.ATOMIC_MOVE)
            tmp = null
            return "$name.jpg"
        } catch (t: Throwable) { // includes OutOfMemoryError
            Log.w("SongHome", "people photo import failed", t)
            return null
        } finally {
            tmp?.delete()
            if (square != null && square !== turned) square.recycle()
            if (turned != null && turned !== decoded) turned.recycle()
            decoded?.recycle()
        }
    }

    /** The centre square of [src], scaled to [SIZE] x [SIZE]. */
    private fun centreSquare(src: Bitmap): Bitmap {
        val side = minOf(src.width, src.height)
        val from = Rect((src.width - side) / 2, (src.height - side) / 2, (src.width - side) / 2 + side, (src.height - side) / 2 + side)
        val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, from, Rect(0, 0, SIZE, SIZE), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun exifRotation(path: String): Int = try {
        when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    } catch (t: Throwable) {
        0
    }

    /**
     * Loads `files/people/[name]` for a view [px] wide: cached, else decoded on [Background]. [done] runs on the main
     * thread with the picture, or null if the name is not valid or the file cannot be read.
     */
    fun load(ctx: Context, name: String, px: Int, done: (Bitmap?) -> Unit) {
        if (!Contact.PHOTO_NAME.matches(name)) return done(null)
        val key = "$name@$px"
        cache.get(key)?.let { if (!it.isRecycled) return done(it) }
        val app = ctx.applicationContext
        Background.run(onError = { done(null) }) {
            val f = File(dir(app), name)
            val bmp = if (f.isFile) decodeFor(f, px) else null
            if (bmp != null) cache.put(key, bmp)
            Background.post { done(bmp) }
        }
    }

    private fun decodeFor(f: File, px: Int): Bitmap? = try {
        var sample = 1
        while (SIZE / (sample * 2) >= px) sample *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (t: Throwable) {
        null
    }
}
