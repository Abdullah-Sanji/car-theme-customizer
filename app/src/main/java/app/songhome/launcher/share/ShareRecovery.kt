package app.songhome.launcher.share

import android.content.Context
import android.util.Log
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.LayoutSaves
import app.songhome.launcher.util.Lang
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.withLock

/**
 * Finishes or undoes a theme / restore / undo that a crash or power cut interrupted. Runs once per process at the start of
 * the prefs load (off the main thread; see `Prefs.read`), before anything in this process can start a new one:
 * - journal "swapping": every target is put back (staged files back into their staging folder, the old ones out of
 *   `undo.new/`), the prefs and launch counts are set back from the snapshot, and a notice is left for the share screen;
 * - journal "prefs-done": everything was in place, so the last step is finished (the undo slot is kept);
 * - no journal: leftovers of a job that died before its swap are deleted.
 * Then Home rebuilds ([Prefs.bumpVersion]) in case it read files while they were moving.
 */
object ShareRecovery {
    private val ran = AtomicBoolean(false)

    /** Set once this process started a swap: recovery must never run over it. */
    @Volatile private var swapStarted = false

    internal fun markSwapStarted() {
        swapStarted = true
        ran.set(true)
    }

    fun recoverIfNeeded(ctx: Context) {
        val app = ctx.applicationContext
        // The lock first: a caller that finds recovery already under way waits for its result instead of reading half-restored files.
        ShareSwap.lock.withLock {
            if (!ran.compareAndSet(false, true)) return
            if (swapStarted) return
            val share = ShareSwap.shareDir(app)
            if (!share.isDirectory) return
            val jf = File(share, ShareSwap.JOURNAL)
            if (!jf.exists()) {
                ShareSwap.cleanLeftovers(app)
                return
            }
            val journal = try { ShareSwap.Journal.decode(jf.readText()) } catch (e: Exception) { null }
            if (journal == null) {
                // Not ours to guess about: keep it for a person to look at and leave every file where it is.
                Log.w(TAG, "unreadable share journal; leaving the files alone")
                jf.renameTo(File(share, "journal.bad"))
                return
            }
            try {
                if (journal.state == ShareSwap.STATE_PREFS_DONE) {
                    ShareSwap.finish(app, journal.staging)
                } else {
                    rollBack(app, journal)
                    LayoutStore.writeAtomic(File(share, ShareSwap.RECOVERED_FLAG), "1")
                }
            } catch (e: Exception) {
                Log.w(TAG, "share recovery failed", e)
                return
            }
            LayoutSaves.clearAfterRestore()
            Lang.reloadAfterRestore(app)
            Prefs.bumpVersion()
        }
    }

    /**
     * Puts every target of [journal] back as it was before the swap began, then the prefs and counts from the snapshot in
     * `undo.new/` (if the swap got that far), and removes `undo.new/`, the journal and the staging folder (the undo slot,
     * when it was the source, gets its files back instead). Safe to repeat.
     */
    internal fun rollBack(app: Context, journal: ShareSwap.Journal) {
        val files = app.filesDir
        val share = ShareSwap.shareDir(app)
        val staging = File(share, journal.staging)
        val undoNew = File(share, ShareSwap.UNDO_NEW)
        for (t in journal.targets.reversed()) {
            val place = File(files, t)
            val st = File(staging, t)
            val old = File(undoNew, t)
            // The staged file was moved in: back to its staging folder.
            if (t in journal.staged && place.exists() && !st.exists()) ShareSwap.move(place, st)
            // The old file was moved out: back into place.
            if (old.exists() && !place.exists()) ShareSwap.move(old, place)
        }
        val snapshot = File(undoNew, ShareSwap.PREFS_FILE)
        if (snapshot.isFile) {
            val values = PrefValues.decode(snapshot.readText())
            ShareSwap.writePrefs(app.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE), values)
        }
        val usage = File(undoNew, ShareSwap.USAGE_FILE)
        if (usage.isFile) ShareSwap.writeUsage(app, usage.readText())
        undoNew.deleteRecursively()
        File(share, ShareSwap.JOURNAL).delete()
        if (journal.staging != ShareSwap.UNDO) staging.deleteRecursively()
        File(share, ShareSwap.INCOMING).delete()
    }

    /**
     * Runs [block] — a startup cleanup that deletes files no layout uses (widget ids, people photos, frames) — only when no
     * theme, restore or undo is unfinished: recovery runs first, then [block] runs under the swap lock, and is skipped (null)
     * while a journal (or an unreadable `journal.bad`) or `undo.new/` exists, because their files are what rollback or the undo
     * slot needs. Off the main thread.
     */
    fun <T> whenNoSwap(ctx: Context, block: () -> T): T? {
        val app = ctx.applicationContext
        // A swap in progress holds the lock for a moment: skip this run rather than hold up a background thread.
        if (!ShareSwap.lock.tryLock()) {
            Log.w(TAG, "a theme or restore is running; skipping cleanup")
            return null
        }
        try {
            recoverIfNeeded(app)
            val share = ShareSwap.shareDir(app)
            if (File(share, ShareSwap.JOURNAL).exists() || File(share, "journal.bad").exists() || File(share, ShareSwap.UNDO_NEW).exists()) {
                Log.w(TAG, "a theme or restore is unfinished; skipping cleanup")
                return null
            }
            return block()
        } finally {
            ShareSwap.lock.unlock()
        }
    }

    /** True once after a rollback (the share screen shows "didn't finish"); the notice is then gone. Disk: off main. */
    fun consumeRecoveredNotice(ctx: Context): Boolean = File(ShareSwap.shareDir(ctx), ShareSwap.RECOVERED_FLAG).delete()

    internal fun resetForTest() {
        ran.set(false)
        swapStarted = false
    }

    private const val TAG = "SongHome"
}
