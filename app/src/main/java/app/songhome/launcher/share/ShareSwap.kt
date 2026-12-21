package app.songhome.launcher.share

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.annotation.StringRes
import app.songhome.launcher.DebugHooks
import app.songhome.launcher.R
import app.songhome.launcher.apps.Folders
import app.songhome.launcher.apps.UsageCounts
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.people.PeoplePhotos
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.Valet
import app.songhome.launcher.settings.VideoFiles
import app.songhome.launcher.settings.WallpaperFiles
import app.songhome.launcher.settings.Slideshow
import app.songhome.launcher.settings.safeBoolean
import app.songhome.launcher.ui.LayoutSaves
import app.songhome.launcher.util.Lang
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import kotlin.concurrent.withLock
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.withLock

/**
 * Applies a staged theme or backup, or the undo slot, so that it is never half done:
 * 1. a fresh `files/share/undo.new/` gets the current values of every pref the staged folder sets (`prefs.json`, missing →
 *    null) and, for a backup, the launch counts; then `journal.json` (state "swapping", the exact target list) is written;
 * 2. every target (wallpaper files, slideshow, night picture; with layouts all layout files; for a backup also folders,
 *    people, frames and the language) is **renamed** into `undo.new/` if it exists and the staged one renamed into place;
 * 3. one `commit()` of the prefs (and the counts), then the journal says "prefs-done";
 * 4. `undo/` is replaced by `undo.new/`, the journal, staging and `incoming.zip` deleted;
 * 5. the app reloads what changed (layouts in memory, folders, language, style; Home rebuilds through [Prefs.version]).
 * A crash before 3 finished rolls back on the next start ([ShareRecovery]); after it, rolls forward. Runs on the
 * [LayoutSaves] executor (see [onLayoutThread]) so no layout write can interleave. Refused while the layout is locked or
 * valet mode is on. The PIN, the lock and valet mode are never taken from a file (a restore turns valet off).
 */
object ShareSwap {
    enum class Op(val key: String) { APPLY_THEME("apply"), RESTORE("restore"), UNDO("undo") }

    /** Test seam: where [crashAfter] stops the swap, as a power cut would. */
    enum class Step { JOURNAL, SWAP_HALF, SWAP_FIRST, SWAPPED, PREFS, PREFS_DONE }

    class SimulatedCrash(step: String) : Error("simulated crash after $step")

    const val INCOMING = "incoming.zip"
    const val JOURNAL = "journal.json"
    const val UNDO = "undo"
    const val UNDO_NEW = "undo.new"
    const val RECOVERED_FLAG = "recovered.flag"
    const val PREFS_FILE = "prefs.json"
    const val MANIFEST_FILE = "manifest.json"
    const val USAGE_FILE = "usage.json"
    const val STATE_SWAPPING = "swapping"
    const val STATE_PREFS_DONE = "prefs-done"

    private val LOOK_TARGETS = listOf(WallpaperFiles.STORED_NAME, VideoFiles.STORED_NAME, WallpaperFiles.NIGHT_NAME, Slideshow.DIR)
    private val LAYOUT_FIXED = listOf("layout-landscape.json", "layout-portrait.json", "pages-landscape.json", "pages-portrait.json").map { "layouts/$it" }
    private val PAGE_FILE = Regex("^page-(landscape|portrait)-[a-z0-9]{8}\\.json$")
    private val PERSONAL_TARGETS = listOf("folders.json", PeoplePhotos.DIR, app.songhome.launcher.photos.PhotoFrames.DIR, "language.json")
    private val STAGING = Regex("^staging-(\\d{1,6})$")

    /** Held for every change under `files/share/` (swap, recovery, leftover cleanup). */
    internal val lock = java.util.concurrent.locks.ReentrantLock()

    /** Test seams; restored by [resetForTest]. */
    @Volatile internal var crashAfter: Step? = null
    @Volatile internal var beforeSwap: (() -> Unit)? = null

    internal fun resetForTest() {
        crashAfter = null
        beforeSwap = null
    }

    fun shareDir(ctx: Context): File = File(ctx.applicationContext.filesDir, "share")

    /**
     * Why apply/restore/undo is refused right now, or null. Reads the prefs file itself (not the cache), so it holds before
     * the prefs finish loading. Off the main thread.
     */
    @StringRes
    fun gate(ctx: Context): Int? {
        val sp = ctx.applicationContext.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
        return when {
            sp.safeBoolean("valetOn", false) -> Valet.VALET_ON
            sp.safeBoolean("layoutLocked", false) -> R.string.share_unlock_first
            else -> null
        }
    }

    /** True when "Undo last change" has something to bring back. Disk read: off the main thread. */
    fun hasUndo(ctx: Context): Boolean = File(shareDir(ctx), "$UNDO/$MANIFEST_FILE").isFile

    /** Runs [block] on the layout-save thread after the writes queued before it, and waits for it. Never on the main thread. */
    fun <T> onLayoutThread(block: () -> T): T {
        val done = CountDownLatch(1)
        var result: Result<T>? = null
        LayoutSaves.executor.execute {
            result = runCatching(block)
            done.countDown()
        }
        done.await()
        return result!!.getOrThrow()
    }

    /** "Undo last change": the undo slot is staged as it is and applied like any other change. */
    fun undo(ctx: Context): Boolean {
        val app = ctx.applicationContext
        if (!hasUndo(app)) return false
        return apply(app, ShareImport.Staged(File(shareDir(app), UNDO), ShareVolumes.Kind.THEME, ""), Op.UNDO)
    }

    /** Steps 1–5 above; false (nothing changed) when refused or when a step failed and was rolled back. */
    fun apply(ctx: Context, staged: ShareImport.Staged, op: Op): Boolean = lock.withLock {
        val app = ctx.applicationContext
        if (gate(app) != null) return false
        val files = app.filesDir
        val share = shareDir(app)
        // An unfinished swap (journal) or an unreadable one (journal.bad) owns undo.new/: touch nothing until a person looks.
        if (File(share, JOURNAL).exists() || File(share, "journal.bad").exists()) return false
        val stagingDir = staged.dir
        val info = readManifest(File(stagingDir, MANIFEST_FILE)) ?: return false
        val values = try { PrefValues.decode(File(stagingDir, PREFS_FILE).readText()) } catch (e: Exception) { return false }
        val debugCrash = DebugHooks.shareCrashAfter()
        ShareRecovery.markSwapStarted()
        val targets = targetsFor(info.groups, files, stagingDir)
        val stagedTargets = targets.filter { File(stagingDir, it).exists() }
        val undoNew = File(share, UNDO_NEW)
        val journal = Journal(op.key, stagingDir.name, targets, stagedTargets, STATE_SWAPPING)
        // A pick in flight must not land over what we put in place.
        WallpaperFiles.newChoice()
        WallpaperFiles.newNightChoice()
        try {
            undoNew.deleteRecursively()
            undoNew.mkdirs()
            val sp = app.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
            val current = try { sp.all } catch (e: RuntimeException) { emptyMap<String, Any?>() }
            LayoutStore.writeAtomic(File(undoNew, PREFS_FILE), PrefValues.encode(values.keys.associateWith { current[it] }))
            if (info.usage) LayoutStore.writeAtomic(File(undoNew, USAGE_FILE), usageJson(app))
            LayoutStore.writeAtomic(File(undoNew, MANIFEST_FILE), stagedManifest(op.key, info.groups, info.usage))
            writeJournal(share, journal)
            crash(Step.JOURNAL)
            beforeSwap?.invoke()
            synchronized(WallpaperFiles.installLock) {
                targets.forEachIndexed { i, t ->
                    val place = File(files, t)
                    if (place.exists()) move(place, File(undoNew, t))
                    if (i == 0) crash(Step.SWAP_HALF)
                    if (t in stagedTargets) move(File(stagingDir, t), place)
                    if (i == 0) crash(Step.SWAP_FIRST)
                    if (debugCrash != null && i + 1 == debugCrash) android.os.Process.killProcess(android.os.Process.myPid())
                }
                crash(Step.SWAPPED)
                writePrefs(sp, values)
                if (info.usage) writeUsage(app, File(stagingDir, USAGE_FILE).readText())
                crash(Step.PREFS)
                writeJournal(share, journal.copy(state = STATE_PREFS_DONE))
                crash(Step.PREFS_DONE)
            }
        } catch (e: IOException) {
            Log.w(TAG, "apply failed; rolling back", e)
            ShareRecovery.rollBack(app, journal)
            return false
        } catch (e: RuntimeException) {
            Log.w(TAG, "apply failed; rolling back", e)
            ShareRecovery.rollBack(app, journal)
            return false
        }
        // Everything is in place from here on: a hiccup while tidying up or reloading must not report a failure.
        try {
            finish(app, stagingDir.name)
            reload(app, info.groups)
        } catch (e: Exception) {
            Log.w(TAG, "applied; tidying up or reloading failed", e)
            Prefs.bumpVersion()
        }
        return true
    }

    /** Step 4: the new undo slot replaces the old one; the journal, staging and incoming file go. Idempotent. */
    internal fun finish(app: Context, staging: String) {
        val share = shareDir(app)
        val undo = File(share, UNDO)
        val undoNew = File(share, UNDO_NEW)
        if (undoNew.exists()) {
            undo.deleteRecursively()
            if (!undoNew.renameTo(undo)) Log.w(TAG, "could not keep the undo slot")
        }
        File(share, JOURNAL).delete()
        if (STAGING.matches(staging)) File(share, staging).deleteRecursively()
        File(share, INCOMING).delete()
    }

    /** Step 5: everything that keeps the old files or values in memory takes the new ones; Home rebuilds on its next resume. */
    internal fun reload(app: Context, groups: List<String>) {
        LayoutSaves.clearAfterRestore()
        if (ShareImport.GROUP_PERSONAL in groups) {
            Folders.reloadAfterRestore(app)
            PeoplePhotos.clearCache()
        }
        Lang.reloadAfterRestore(app)
        WallpaperFiles.newChoice()
        WallpaperFiles.newNightChoice()
        Prefs.reloadAfterRestore(app)
        Prefs.get(app)?.let { WallpaperFiles.reconcile(app, it) }
    }

    /** The concrete files and folders (relative to `files/`) a staged folder with [groups] replaces, in swap order. */
    internal fun targetsFor(groups: List<String>, files: File, staging: File): List<String> {
        val out = ArrayList<String>()
        if (ShareImport.GROUP_LOOK in groups) out += LOOK_TARGETS
        if (ShareImport.GROUP_LAYOUTS in groups) {
            out += LAYOUT_FIXED
            val pages = sortedSetOf<String>()
            for (dir in listOf(File(files, "layouts"), File(staging, "layouts"))) {
                dir.list()?.filter { PAGE_FILE.matches(it) }?.forEach { pages.add("layouts/$it") }
            }
            out += pages
        }
        if (ShareImport.GROUP_PERSONAL in groups) out += PERSONAL_TARGETS
        return out
    }

    private fun crash(step: Step) {
        if (crashAfter == step) throw SimulatedCrash(step.name)
    }

    internal fun move(from: File, to: File) {
        to.parentFile?.mkdirs()
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath())
        }
    }

    internal fun writePrefs(sp: SharedPreferences, values: Map<String, Any?>) {
        val e = sp.edit()
        for ((k, v) in values) {
            if (k in PrefValues.NEVER_WRITTEN) continue
            if (k == "valetOn" && v == true) continue // valet mode is never switched on by a file
            @Suppress("UNCHECKED_CAST")
            when (v) {
                null -> e.remove(k)
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v)
                is String -> e.putString(k, v)
                is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toHashSet())
            }
        }
        if (!e.commit()) throw IOException("prefs commit failed")
    }

    internal fun usageJson(app: Context): String = PrefValues.encode(
        app.getSharedPreferences(UsageCounts.NAME, Context.MODE_PRIVATE).all.filterValues { it is Int },
    )

    /** Replaces every launch count with those in [text] (`{"component": n}` or the typed form of [PrefValues]). */
    internal fun writeUsage(app: Context, text: String) {
        val counts = PrefValues.decode(text)
        val e = app.getSharedPreferences(UsageCounts.NAME, Context.MODE_PRIVATE).edit().clear()
        for ((k, v) in counts) if (v is Int && v > 0) e.putInt(k, v)
        if (!e.commit()) throw IOException("usage commit failed")
    }

    // ---- the staged manifest and the journal -------------------------------------------------------------

    internal class StagedInfo(val op: String, val groups: List<String>, val usage: Boolean)

    internal fun stagedManifest(op: String, groups: List<String>, usage: Boolean): String = JsonObject(
        linkedMapOf(
            "op" to JsonPrimitive(op),
            "groups" to JsonArray(groups.map { JsonPrimitive(it) }),
            "usage" to JsonPrimitive(usage),
        )
    ).toString()

    private val KNOWN_GROUPS = setOf(ShareImport.GROUP_LOOK, ShareImport.GROUP_LAYOUTS, ShareImport.GROUP_PERSONAL)

    internal fun readManifest(f: File): StagedInfo? = try {
        val o = Json.parseToJsonElement(f.readText()).jsonObject
        val groups = o["groups"]!!.jsonArray.map { it.jsonPrimitive.content }.filter { it in KNOWN_GROUPS }
        StagedInfo(o["op"]?.jsonPrimitive?.contentOrNull ?: "", groups, o["usage"]?.jsonPrimitive?.booleanOrNull == true)
    } catch (e: Exception) {
        null
    }

    internal data class Journal(val op: String, val staging: String, val targets: List<String>, val staged: List<String>, val state: String) {
        fun encode(): String = JsonObject(
            linkedMapOf(
                "op" to JsonPrimitive(op),
                "staging" to JsonPrimitive(staging),
                "state" to JsonPrimitive(state),
                "targets" to JsonArray(targets.map { JsonPrimitive(it) }),
                "staged" to JsonArray(staged.map { JsonPrimitive(it) }),
            )
        ).toString()

        companion object {
            private val TARGET = Regex("^[a-z0-9.\\-]+(/[a-z0-9.\\-]+)?$")

            /** Null when unreadable or when a name could point outside `files/` (the journal is ours, but checked anyway). */
            fun decode(text: String): Journal? = try {
                val o = Json.parseToJsonElement(text).jsonObject
                fun list(k: String) = o[k]!!.jsonArray.map { it.jsonPrimitive.content }
                val j = Journal(
                    o["op"]!!.jsonPrimitive.content, o["staging"]!!.jsonPrimitive.content,
                    list("targets"), list("staged"), o["state"]!!.jsonPrimitive.content,
                )
                val namesOk = (j.targets + j.staged).all { TARGET.matches(it) && !it.contains("..") }
                if (namesOk && (j.staging == UNDO || STAGING.matches(j.staging))) j else null
            } catch (e: Exception) {
                null
            }
        }
    }

    private fun writeJournal(share: File, j: Journal) = LayoutStore.writeAtomic(File(share, JOURNAL), j.encode())

    // ---- leftovers and new staging folders ----------------------------------------------------------------

    /**
     * Deletes staging folders, `incoming.zip` and `undo.new` that no journal refers to (a job that died). False when a journal
     * is still there (recovery could not finish): then nothing new may start.
     */
    internal fun cleanLeftovers(ctx: Context): Boolean = lock.withLock {
        val share = shareDir(ctx)
        if (File(share, JOURNAL).exists()) return false
        share.listFiles()?.forEach { f ->
            if (STAGING.matches(f.name) || f.name == INCOMING || f.name == UNDO_NEW) f.deleteRecursively()
        }
        true
    }

    internal fun newStagingDir(ctx: Context): File = lock.withLock {
        val share = shareDir(ctx)
        val used = share.list()?.mapNotNull { STAGING.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.orEmpty()
        File(share, "staging-${(used.maxOrNull() ?: 0) + 1}").apply { mkdirs() }
    }

    // ---- the jobs the screen starts ------------------------------------------------------------------------

    /** Copy, check and stage [file], then (unless stopped before the swap) apply it on the layout thread. Share jobs' thread. */
    fun importJob(ctx: Context, file: File, kind: ShareVolumes.Kind, withLayouts: Boolean, progress: (Int) -> Unit, cancelled: () -> Boolean): ShareExport.Result {
        val app = ctx.applicationContext
        gate(app)?.let { return ShareExport.Result.Failed(it) }
        val staged = when (val r = ShareImport.stage(app, file, kind, withLayouts, progress, cancelled)) {
            is ShareImport.Failed -> return ShareExport.Result.Failed(r.reason)
            is ShareImport.Staged -> r
        }
        if (cancelled()) {
            cleanLeftovers(app)
            return ShareExport.Result.Failed(R.string.share_cancelled)
        }
        // From here on a stop is no longer honoured: the swap is short and never half done.
        val op = if (kind == ShareVolumes.Kind.BACKUP) Op.RESTORE else Op.APPLY_THEME
        val ok = onLayoutThread { apply(app, staged, op) }
        if (!ok) {
            cleanLeftovers(app)
            return ShareExport.Result.Failed(gate(app) ?: R.string.share_apply_failed)
        }
        return ShareExport.Result.Done(if (op == Op.RESTORE) R.string.share_restored else R.string.share_applied)
    }

    fun undoJob(ctx: Context): ShareExport.Result {
        val app = ctx.applicationContext
        gate(app)?.let { return ShareExport.Result.Failed(it) }
        if (!hasUndo(app)) return ShareExport.Result.Failed(R.string.share_undo_none)
        return if (onLayoutThread { undo(app) }) ShareExport.Result.Done(R.string.share_undone)
        else ShareExport.Result.Failed(gate(app) ?: R.string.share_apply_failed)
    }

    private const val TAG = "SongHome"
}

/**
 * Pref values with their exact types, as JSON: `{"key":{"b":true}}`, `{"i":3}`, `{"l":…}`, `{"f":…}`, `{"s":"…"}`,
 * `{"ss":["…"]}`, or `null` for "not set". Used for staged prefs and the undo snapshot.
 */
internal object PrefValues {
    /** Never written from a staged or undo folder, whatever it says. */
    val NEVER_WRITTEN = setOf("lockPinHash", "lockPinSalt", "layoutLocked", "timers", "firstRunDone")

    fun encode(values: Map<String, Any?>): String {
        val out = LinkedHashMap<String, JsonElement>()
        for ((k, v) in values) {
            out[k] = when (v) {
                null -> JsonNull
                is Boolean -> JsonObject(mapOf("b" to JsonPrimitive(v)))
                is Int -> JsonObject(mapOf("i" to JsonPrimitive(v)))
                is Long -> JsonObject(mapOf("l" to JsonPrimitive(v)))
                is Float -> JsonObject(mapOf("f" to JsonPrimitive(v)))
                is String -> JsonObject(mapOf("s" to JsonPrimitive(v)))
                is Set<*> -> JsonObject(mapOf("ss" to JsonArray(v.filterIsInstance<String>().sorted().map { JsonPrimitive(it) })))
                else -> JsonNull
            }
        }
        return JsonObject(out).toString()
    }

    fun decode(text: String): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for ((k, el) in Json.parseToJsonElement(text).jsonObject) {
            out[k] = when {
                el is JsonNull -> null
                el is JsonPrimitive -> el.intOrNull // plain counts ({"component": n})
                el is JsonObject -> {
                    val (t, v) = el.entries.single()
                    when (t) {
                        "b" -> v.jsonPrimitive.booleanOrNull
                        "i" -> v.jsonPrimitive.intOrNull
                        "l" -> v.jsonPrimitive.longOrNull
                        "f" -> v.jsonPrimitive.contentOrNull?.toFloatOrNull()
                        "s" -> v.jsonPrimitive.contentOrNull
                        "ss" -> v.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull }.toSet()
                        else -> null
                    }
                }
                else -> null
            }
        }
        return out
    }
}
