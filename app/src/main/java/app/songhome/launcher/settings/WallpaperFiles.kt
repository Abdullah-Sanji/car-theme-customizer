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
import java.util.concurrent.Executor
import java.util.concurrent.Executors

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
        val found = LinkedHashSet<File>()
        for (root in roots()) {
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

    /**
     * Folders (the same roots and depth as [list]: a root itself and its direct sub-folders) holding at least two
     * picture files, with how many (counted up to [MAX_FOLDER_COUNT]); videos do not count. Sorted by path.
     */
    open fun folders(): List<Pair<File, Int>> {
        val out = LinkedHashMap<File, Int>()
        fun consider(dir: File) {
            val n = safeList(dir).count { isPicture(it) }
            if (n >= 2) out[dir] = minOf(n, MAX_FOLDER_COUNT)
        }
        for (root in roots()) {
            consider(root)
            for (entry in safeList(root)) if (entry.isDirectory && !entry.name.startsWith(".")) consider(entry)
        }
        return out.entries.map { it.key to it.value }.sortedBy { it.first.path.lowercase() }
    }

    /** Every USB volume (all of /storage except `emulated` and `self`) and the Pictures folder. */
    private fun roots(): List<File> {
        val roots = ArrayList<File>()
        for (v in safeList(storageRoot)) {
            if (v.name != "emulated" && v.name != "self") roots.add(v)
        }
        roots.add(pictures)
        return roots
    }

    private fun isPicture(f: File): Boolean =
        !f.name.startsWith(".") && f.isFile && f.extension.lowercase() in EXTENSIONS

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
        const val MAX_FOLDER_COUNT = 999
        val EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        const val STORED_NAME = "wallpaper"
        const val NIGHT_NAME = "wallpaper.night"

        /** Seam so tests can point the picker at temp dirs. */
        @Volatile
        var factory: () -> WallpaperFiles = { WallpaperFiles() }

        /**
         * Serializes the short critical sections that change the stored wallpaper files: the final rename plus the
         * prefs update of an install, deletes, and reconcile. Never held while copying or probing a video.
         */
        internal val installLock = Any()

        private val thread: Executor = Executors.newSingleThreadExecutor { r ->
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                r.run()
            }, "songhome-wallpaper").apply { isDaemon = true }
        }

        /**
         * Where every wallpaper file mutation runs (video install, photo install, Default wallpaper's delete,
         * startup reconcile): one serial thread of its own, so a slow copy never holds the shared
         * [app.songhome.launcher.Background] pool and never delays the video player's thread. Test seam;
         * restored by [resetForTest].
         */
        @Volatile
        var executor: Executor = thread

        /** Like [app.songhome.launcher.Background.run], on [executor]: if [task] throws, [onError] runs on the main thread. */
        fun run(onError: ((Throwable) -> Unit)? = null, task: () -> Unit) {
            executor.execute {
                try {
                    task()
                } catch (t: Throwable) {
                    Log.w(TAG, "wallpaper task failed", t)
                    if (onError != null) app.songhome.launcher.Background.post { onError(t) }
                }
            }
        }

        // ---- last choice wins -------------------------------------------------------------------------

        private val choiceGeneration = java.util.concurrent.atomic.AtomicInteger(0)

        /**
         * Every user choice (a pick start, Default, leaving the picker mid-install) takes a new generation.
         * An install commits only if its generation is still current; otherwise it deletes its temp and reports
         * cancelled. Lock-free: safe on the main thread, which must never wait for file work.
         */
        fun newChoice(): Int = choiceGeneration.incrementAndGet()

        fun isCurrent(choice: Int): Boolean = choice == choiceGeneration.get()

        /** The night picture has its own counter, so choosing a day wallpaper never cancels a night install (and back). */
        private val nightGeneration = java.util.concurrent.atomic.AtomicInteger(0)

        fun newNightChoice(): Int = nightGeneration.incrementAndGet()

        fun isNightCurrent(choice: Int): Boolean = choice == nightGeneration.get()

        /**
         * "Default wallpaper". Main thread safe (no lock, no file work): takes a new choice and resets the prefs
         * (apply semantics). Then, on the wallpaper executor (after any install in flight): if still the last
         * choice, resets the prefs again (an install that committed in the window between its check and the
         * bump may have written them) and deletes the stored files. Returns the choice.
         */
        fun chooseDefault(ctx: Context, prefs: Prefs): Int {
            val c = newChoice()
            prefs.setWallpaper(null, isVideo = false)
            val appCtx = ctx.applicationContext
            run {
                if (isCurrent(c)) {
                    prefs.setWallpaper(null, isVideo = false)
                    deleteStored(appCtx)
                }
            }
            return c
        }

        /**
         * An animated scene as the wallpaper. Same rules as [chooseDefault], with mode "scene:[id]": takes a new
         * choice (superseding any install in flight), sets the mode now and again after queued installs, and
         * deletes the stored photo/video if this is still the last choice. Main thread safe.
         */
        fun chooseScene(ctx: Context, prefs: Prefs, id: String): Int {
            val c = newChoice()
            prefs.setWallpaperMode("scene:$id")
            val appCtx = ctx.applicationContext
            run {
                if (isCurrent(c)) {
                    prefs.setWallpaperMode("scene:$id")
                    deleteStored(appCtx)
                }
            }
            return c
        }

        // ---- the pick in progress (process-wide, so a rotated picker can still cancel it) -----------------

        @Volatile
        private var pendingChoice = 0

        /** A new pick: takes a choice and remembers it as the one in progress. */
        fun beginPick(): Int = newChoice().also { pendingChoice = it }

        /** The pick [choice] is over (committed, rejected, failed or cancelled). A newer pending pick is left alone. */
        fun endPick(choice: Int) { if (pendingChoice == choice) pendingChoice = 0 }

        @Volatile
        private var pendingNight = 0

        /** A new night-picture pick: takes a night choice and remembers it as the one in progress. */
        fun beginNightPick(): Int = newNightChoice().also { pendingNight = it }

        fun endNightPick(choice: Int) { if (pendingNight == choice) pendingNight = 0 }

        /** Back: cancels the pick in progress, if any, by taking a newer choice. */
        fun cancelPendingPick() {
            if (pendingChoice != 0) {
                pendingChoice = 0
                newChoice()
            }
            if (pendingNight != 0) {
                pendingNight = 0
                newNightChoice()
            }
        }

        /** Test hook: runs inside [commit], under [installLock], before the rename. */
        @Volatile
        internal var commitHook: (() -> Unit)? = null

        /** Runs [action] under [installLock] if [choice] (when given) is still current; else throws [WallpaperCancelledException]. */
        internal fun <T> commit(choice: Int?, current: (Int) -> Boolean = ::isCurrent, action: () -> T): T = synchronized(installLock) {
            if (choice != null && !current(choice)) throw WallpaperCancelledException()
            commitHook?.invoke()
            action()
        }

        // ---- temp files -------------------------------------------------------------------------------

        /** Names of temps that an install in this process is still writing; the stale sweep leaves them alone. */
        private val activeTemps = HashSet<String>()

        internal fun createTemp(dir: File, prefix: String): File = synchronized(activeTemps) {
            File.createTempFile(prefix, ".tmp", dir).also { activeTemps.add(it.name) }
        }

        internal fun releaseTemp(tmp: File) {
            tmp.delete() // no-op after a successful move
            synchronized(activeTemps) { activeTemps.remove(tmp.name) }
        }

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
                run { if (startupReconcileEnabled) reconcile(appCtx, prefs) }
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
            Slideshow.deleteStaleTempDirs(dir)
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
            // The night picture: forget a missing file, delete one nothing refers to.
            val night = File(dir, NIGHT_NAME)
            val nightPath = prefs.nightWallpaperPath
            if (nightPath != null && !File(nightPath).isFile) prefs.setNightWallpaper(null)
            val keepNight = prefs.nightWallpaperPath?.let { canonical(File(it)) }
            if (night.exists() && canonical(night) != keepNight) night.delete()
            // The slideshow: an empty one is no slideshow; files nothing refers to are deleted.
            val show = File(dir, Slideshow.DIR)
            if (prefs.wallpaperMode == "slideshow" && Slideshow.slides(show).size < 2) prefs.setWallpaperMode("")
            if (prefs.wallpaperMode != "slideshow") show.deleteRecursively()
        }

        private fun canonical(f: File): String = try { f.canonicalPath } catch (e: IOException) { f.absolutePath }

        internal fun resetForTest() {
            changedThisProcess = false
            startupReconcileEnabled = false
            executor = thread
            pendingChoice = 0
            pendingNight = 0
            commitHook = null
            synchronized(activeTemps) { activeTemps.clear() }
        }

        /**
         * Removes leftovers of installs that died mid-copy, of both kinds ("wallpaper.*.tmp" and
         * "wallpaper.mp4.*.tmp"), except temps an install in this process is still writing.
         */
        internal fun deleteStaleTemps(dir: File) {
            synchronized(activeTemps) {
                dir.listFiles { f -> f.name.startsWith("$STORED_NAME.") && f.name.endsWith(".tmp") && f.name !in activeTemps }
                    ?.forEach { it.delete() }
            }
        }

        /**
         * Copies [source] into app storage as the wallpaper and returns the stored file. Throws if [source] is not an
         * image that [decode] would accept on this screen. Replaces a stored video wallpaper. With a [choice]
         * (see [newChoice]) the install also records itself in prefs, and only if the choice is still current;
         * otherwise it throws [WallpaperCancelledException]. See [installFile].
         */
        fun install(ctx: Context, source: File, choice: Int? = null): File {
            val dm = ctx.resources.displayMetrics
            return installFile(
                ctx, source, STORED_NAME, VideoFiles.STORED_NAME, choice,
                record = { p, f -> p.setWallpaper(f.absolutePath, false) },
            ) { tmp ->
                if (plan(tmp.path, dm.widthPixels, dm.heightPixels) == null) {
                    throw IOException("not a usable image: ${source.name}")
                }
            }
        }

        /**
         * The night picture: stored as [NIGHT_NAME] (nothing else is deleted), checked like a day picture, recorded
         * with [Prefs.setNightWallpaper]. Takes its own [choice] (see [newNightChoice]); a stale one throws
         * [WallpaperCancelledException] and changes nothing. Disk work: off the main thread.
         */
        fun installNight(ctx: Context, source: File, choice: Int): File {
            val dm = ctx.resources.displayMetrics
            return installFile(
                ctx, source, NIGHT_NAME, null, choice,
                record = { p, f -> p.setNightWallpaper(f.absolutePath) },
                current = ::isNightCurrent,
            ) { tmp ->
                if (plan(tmp.path, dm.widthPixels, dm.heightPixels) == null) {
                    throw IOException("not a usable image: ${source.name}")
                }
            }
        }

        /**
         * Forgets the night picture: takes a new night choice (superseding an install in flight), clears the pref now
         * and, on the wallpaper executor, again and deletes the file if this is still the last night choice.
         * Main thread safe.
         */
        fun removeNight(ctx: Context, prefs: Prefs) {
            val c = newNightChoice()
            prefs.setNightWallpaper(null)
            val appCtx = ctx.applicationContext
            run {
                if (isNightCurrent(c)) {
                    prefs.setNightWallpaper(null)
                    synchronized(installLock) {
                        File(appCtx.filesDir, NIGHT_NAME).delete()
                        changedThisProcess = true
                    }
                }
            }
        }

        /**
         * The shared install: the copy into a uniquely named temp and its [check] run OUTSIDE [installLock] (a 200 MB
         * copy from a slow USB stick takes a minute); the lock is held only for the atomic rename, the delete of the
         * [otherName] file (null: none; a day wallpaper, which has one, also ends a slideshow) and, when [choice] is
         * given, [record] (the prefs update). A stale [choice] ([current] says) aborts the copy, deletes the temp and
         * throws [WallpaperCancelledException]. [dir] is the folder to install into (default the app's files; a staged
         * theme passes its staging folder). Disk work: off the main thread.
         */
        internal fun installFile(
            ctx: Context,
            source: File,
            storedName: String,
            otherName: String?,
            choice: Int?,
            record: ((Prefs, File) -> Unit)?,
            current: (Int) -> Boolean = ::isCurrent,
            dir: File = ctx.filesDir,
            check: (File) -> Unit,
        ): File {
            dir.mkdirs()
            // A theme being staged (`share/ShareImport`) installs into its own folder: the stored wallpaper is not changed.
            val live = dir == ctx.filesDir
            val target = File(dir, storedName)
            synchronized(installLock) { deleteStaleTemps(dir) }
            if (choice != null && !current(choice)) throw WallpaperCancelledException()
            val prefs = if (choice != null && record != null) Prefs.get(ctx) ?: Prefs.load(ctx) else null // disk read: before the lock
            val tmp = createTemp(dir, "$storedName.")
            try {
                copyUnlessCancelled(source, tmp, choice, current)
                check(tmp) // what is stored is what was checked
                commit(choice, current) {
                    try {
                        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    } catch (e: AtomicMoveNotSupportedException) {
                        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                    if (otherName != null) {
                        File(dir, otherName).delete()
                        if (record != null) File(dir, Slideshow.DIR).deleteRecursively()
                    }
                    if (live) changedThisProcess = true
                    if (prefs != null) record?.invoke(prefs, target)
                }
            } finally {
                releaseTemp(tmp)
            }
            return target
        }

        private fun copyUnlessCancelled(source: File, tmp: File, choice: Int?, current: (Int) -> Boolean) {
            source.inputStream().use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (choice != null && !current(choice)) throw WallpaperCancelledException()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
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

        /** Removes the stored photo, video and slideshow (best effort). */
        fun deleteStored(ctx: Context) {
            try {
                synchronized(installLock) {
                    val dir = ctx.filesDir
                    File(dir, STORED_NAME).delete()
                    File(dir, VideoFiles.STORED_NAME).delete()
                    File(dir, Slideshow.DIR).deleteRecursively()
                    changedThisProcess = true
                }
            } catch (t: Throwable) { }
        }
    }
}

/** An install whose choice was superseded (a newer pick, Default, or leaving the picker): nothing was changed. */
class WallpaperCancelledException : Exception("wallpaper choice cancelled")
