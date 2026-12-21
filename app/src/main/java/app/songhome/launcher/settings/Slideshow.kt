package app.songhome.launcher.settings

import app.songhome.launcher.R
import android.content.Context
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
    const val JPEG_QUALITY = SlideImporter.JPEG_QUALITY
    const val DIR = "slideshow"
    /** The exception message for "fewer than two usable pictures" (not shown: screens map it to [R.string.slideshow_no_usable]). */
    const val NO_USABLE_ERROR = "no usable pictures"
    val NO_USABLE = R.string.slideshow_no_usable
    private const val TMP_SUFFIX = ".tmpdir"
    private val SLIDE_NAME = Regex("slide-\\d+\\.jpg")

    /** The stored slides of [dir], in order. */
    fun slides(dir: File): List<File> =
        dir.listFiles { f -> f.isFile && SLIDE_NAME.matches(f.name) }?.sortedBy { it.name } ?: emptyList()

    /** `index` of the slide to show at [nowMs]: the slides take turns, one per [minutes]. */
    fun index(nowMs: Long, minutes: Int, count: Int): Int = ((nowMs / (minutes * 60_000L)) % count).toInt()

    internal fun scaledSize(w: Int, h: Int, maxSide: Int): Pair<Int, Int> = SlideImporter.scaledSize(w, h, maxSide)

    internal fun exifRotation(path: String): Int = SlideImporter.exifRotation(path)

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
     * gets (files looked at, files in the folder) after each. Throws [IOException] ([NO_USABLE_ERROR]) with fewer than two
     * usable, and [WallpaperCancelledException] as soon as [choice] is no longer current; either way nothing changed.
     * Wallpaper thread only.
     */
    fun install(ctx: Context, folder: File, choice: Int, progress: (Int, Int) -> Unit): Int {
        val dir = ctx.filesDir
        dir.mkdirs()
        synchronized(WallpaperFiles.installLock) { deleteStaleTempDirs(dir) }
        if (!WallpaperFiles.isCurrent(choice)) throw WallpaperCancelledException()
        val prefs = Prefs.get(ctx) ?: Prefs.load(ctx) // disk read: before the lock
        val tmp = newTmpDir(dir)
        try {
            val saved = SlideImporter.importInto(
                folder, tmp, SLIDE_MAX_SIDE, MAX_SLIDES, { WallpaperFiles.isCurrent(choice) }, progress,
            )
            if (saved < 2) throw IOException(NO_USABLE_ERROR)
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
}
