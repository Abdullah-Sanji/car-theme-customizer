package app.songhome.launcher.share

import android.content.Context
import android.os.Environment
import android.os.Looper
import android.os.storage.StorageManager
import android.util.Log
import app.songhome.launcher.DebugHooks
import java.io.File
import java.io.IOException

/** A folder on a USB stick that Song Home may write to (its own app folder), with the volume's name for the screen. */
data class UsbDir(val dir: File, val label: String)

/** A theme or backup file found on a stick. */
data class ShareFile(val file: File, val name: String, val modified: Long, val size: Long)

/**
 * Where theme and backup files live on USB sticks. Writing goes only to the app-specific folder on a removable volume
 * (`/storage/<id>/Android/data/<package>/files`), which Android 10 lets the app use without any permission; reading also
 * looks, with the existing READ_EXTERNAL_STORAGE grant, at the top of each stick and a `SongHome` folder there.
 * Everything here is binder or disk work: off the main thread only.
 */
class ShareVolumes(
    private val ctx: Context,
    private val storageRoot: File = File("/storage"),
    private val dirsProvider: () -> Array<File?> = { ctx.getExternalFilesDirs(null) },
    private val removable: (File) -> Boolean = { Environment.isExternalStorageRemovable(it) },
    private val mounted: (File) -> Boolean = { Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED },
    private val describe: (File) -> String? = { dir ->
        ctx.getSystemService(StorageManager::class.java)?.getStorageVolume(dir)?.getDescription(ctx)
    },
) {
    enum class Kind(val suffix: String) { THEME(".songtheme.zip"), BACKUP(".songbackup.zip") }

    /** The writable app folders on mounted removable volumes (never the primary storage), without duplicates. */
    fun writableDirs(): List<UsbDir> {
        check(Looper.getMainLooper().thread !== Thread.currentThread()) { "ShareVolumes must not run on the main thread" }
        overrideForTest?.let { return listOf(UsbDir(it, "Test folder")) }
        DebugHooks.shareDirOverride()?.let { return listOf(UsbDir(it, "Test folder")) }
        val found = LinkedHashMap<String, UsbDir>()
        fun add(d: File) {
            val key = canonical(d)
            if (key !in found) found[key] = UsbDir(d, labelOf(d))
        }
        val provided = try { dirsProvider().toList() } catch (e: RuntimeException) { Log.w(TAG, "no external dirs", e); emptyList() }
        for ((i, d) in provided.withIndex()) {
            if (i == 0 || d == null) continue
            if (!removable(d) || !mounted(d)) continue
            if (!d.isDirectory && !d.mkdirs()) continue
            add(d)
        }
        // The system did not hand out the volume: try the same place by path (works where the platform allows it).
        val volumeRoots = found.values.map { volumeRoot(it.dir) }.toSet()
        for (root in safeList(storageRoot)) {
            if (root.name == "emulated" || root.name == "self" || !root.isDirectory) continue
            if (canonical(root) in volumeRoots.map { canonical(it) }) continue
            if (!mounted(root)) continue
            val d = File(root, "Android/data/${ctx.packageName}/files")
            if (probe(d)) add(d)
        }
        return found.values.toList()
    }

    /** App folders always, plus (with the storage grant) each stick's top level and its `SongHome` folder. */
    fun readableRoots(hasReadPermission: Boolean): List<File> {
        val roots = LinkedHashMap<String, File>()
        val dirs = writableDirs()
        for (d in dirs) roots[canonical(d.dir)] = d.dir
        if (hasReadPermission) {
            for (d in dirs) {
                val top = volumeRoot(d.dir).takeIf { it.path != d.dir.path } ?: continue
                roots.putIfAbsent(canonical(top), top)
                val sh = File(top, "SongHome")
                if (sh.isDirectory) roots.putIfAbsent(canonical(sh), sh)
            }
        }
        return roots.values.toList()
    }

    /** Files of [kind] in [readableRoots], newest first, at most [MAX_LISTED], each canonical path once. */
    fun listFiles(kind: Kind, hasReadPermission: Boolean): List<ShareFile> {
        val seen = HashSet<String>()
        val out = ArrayList<ShareFile>()
        for (root in readableRoots(hasReadPermission)) {
            for (f in safeList(root)) {
                if (f.name.startsWith(".") || !f.name.lowercase().endsWith(kind.suffix) || !f.isFile) continue
                if (!seen.add(canonical(f))) continue
                out.add(ShareFile(f, f.name, f.lastModified(), f.length()))
            }
        }
        return out.sortedWith(compareByDescending<ShareFile> { it.modified }.thenBy { it.name }).take(MAX_LISTED)
    }

    private fun labelOf(dir: File): String {
        val described = try { describe(dir) } catch (e: RuntimeException) { null }
        if (!described.isNullOrBlank()) return described
        val parts = dir.path.split('/').filter { it.isNotEmpty() }
        val at = parts.indexOf("Android")
        return if (at > 0) parts[at - 1] else dir.name
    }

    /** `/storage/<id>` for an app folder `/storage/<id>/Android/data/<pkg>/files`; the folder itself if it doesn't look like one. */
    private fun volumeRoot(dir: File): File {
        val i = dir.path.indexOf("/Android/data/")
        return if (i > 0) File(dir.path.substring(0, i)) else dir
    }

    private fun probe(dir: File): Boolean = try {
        (dir.isDirectory || dir.mkdirs()) && File(dir, ".probe-${System.nanoTime()}").let { p ->
            try { p.createNewFile() } finally { p.delete() }
        }
    } catch (e: IOException) {
        false
    } catch (e: SecurityException) {
        false
    }

    private fun safeList(dir: File): List<File> = try {
        dir.listFiles()?.toList() ?: emptyList()
    } catch (e: SecurityException) {
        emptyList()
    }

    private fun canonical(f: File): String = try { f.canonicalPath } catch (e: IOException) { f.absolutePath }

    companion object {
        const val TAG = "SongHome"
        const val MAX_LISTED = 50

        /** Debug builds and tests: use this folder as the only "USB stick" (see DebugHooks). */
        @Volatile
        var overrideForTest: File? = null
    }
}
