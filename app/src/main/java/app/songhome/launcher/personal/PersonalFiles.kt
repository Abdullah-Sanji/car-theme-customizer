package app.songhome.launcher.personal

import android.content.Context
import app.songhome.launcher.Background
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.photos.PhotoFrames
import app.songhome.launcher.widgets.WidgetCleanup
import app.songhome.launcher.share.ShareRecovery
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Removes the personal files no card uses any more: `files/people/<8>.jpg` and `files/frames/<8>` that no layout
 * references, and leftover `*.tmp` files and `*.tmpdir` folders. Once per process, off the main thread, and only
 * when EVERY layout (all pages, both orientations) loaded cleanly: a card we cannot read right now may use any of
 * them; the layouts of the undo slot count as used, and nothing runs while a theme or restore is unfinished (see
 * `ShareRecovery.whenNoSwap`). Only things older than [MAX_AGE_MS] go, so a picture an open editor just made is never touched.
 */
object PersonalFiles {
    const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
    private val ran = AtomicBoolean(false)
    private val FRAME_DIR = Regex("^[a-z0-9]{8}$")
    private val FRAME_TMPDIR = Regex("^[a-z0-9]{8}\\.tmpdir$")
    private val TMP_FILE = Regex("^[a-z0-9]{8}\\.tmp$")

    fun cleanupOnce(ctx: Context, layouts: () -> List<LayoutStore.Strict>, nowMs: Long = System.currentTimeMillis()) {
        if (!ran.compareAndSet(false, true)) return
        val app = ctx.applicationContext
        Background.run { // filesDir is a disk call: off main
            ShareRecovery.whenNoSwap(app) {
                val files = app.filesDir
                // What "Undo last change" would bring back is in use too.
                clean(files, layouts() + WidgetCleanup.undoLayouts(File(files, "share/undo/layouts")), nowMs)
            }
        }
    }

    /** The people pictures and frame folders the loaded layouts use. */
    internal fun referenced(layouts: List<LayoutStore.Strict>): Pair<Set<String>, Set<String>> {
        val photos = HashSet<String>()
        val frames = HashSet<String>()
        for (s in layouts) {
            if (s !is LayoutStore.Strict.Loaded) continue
            for (c in s.layout.cards) {
                when (c.type) {
                    CardType.CONTACTS -> c.contacts.mapNotNullTo(photos) { it.photo.takeIf { p -> p.isNotEmpty() } }
                    CardType.PHOTOS -> if (c.frame.isNotEmpty()) frames.add(c.frame)
                    else -> {}
                }
            }
        }
        return photos to frames
    }

    private fun clean(filesDir: File, layouts: List<LayoutStore.Strict>, nowMs: Long) {
        if (layouts.any { it is LayoutStore.Strict.Failed }) return
        val (photos, frames) = referenced(layouts)
        val cutoff = nowMs - MAX_AGE_MS
        fun old(f: File) = f.lastModified() < cutoff

        File(filesDir, "people").listFiles()?.forEach { f ->
            if (!f.isFile || !old(f)) return@forEach
            if ((Contact.PHOTO_NAME.matches(f.name) && f.name !in photos) || TMP_FILE.matches(f.name)) f.delete()
        }
        File(filesDir, PhotoFrames.DIR).listFiles()?.forEach { f ->
            if (!old(f)) return@forEach
            when {
                f.isDirectory && FRAME_DIR.matches(f.name) && f.name !in frames -> f.deleteRecursively()
                f.isDirectory && FRAME_TMPDIR.matches(f.name) -> f.deleteRecursively()
                f.isFile && TMP_FILE.matches(f.name) -> f.delete()
            }
        }
    }

    internal fun resetForTest() {
        ran.set(false)
    }
}
