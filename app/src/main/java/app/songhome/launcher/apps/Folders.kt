package app.songhome.launcher.apps

import android.content.Context
import android.util.Log
import app.songhome.launcher.layout.PageStore
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.ui.LayoutSaves
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files

/** An app-list folder: apps ("package/Activity") in the order they were added. */
@Serializable
data class Folder(val id: String, val name: String, val apps: List<String>)

/**
 * The app-list folders, kept in `files/folders.json` as `{"folders":[{"id","name","apps"}]}`. Memory is the truth while the
 * app runs: [load][loadBlocking] fills it, the editing functions change it and [save] writes it (atomically, in order, on
 * the layout-save thread). An unreadable file is copied once to `folders.json.bad` and reads as "no folders".
 * Cards and the dock refer to a folder by the entry `"folder:<id>"`.
 */
object Folders {
    const val PREFIX = "folder:"
    const val MAX_FOLDERS = 20
    const val MAX_FOLDER_APPS = 12
    const val MAX_NAME = 24
    const val DEFAULT_NAME = "Folder"

    private val json = Json { ignoreUnknownKeys = true }
    private val ID = Regex("^[a-z0-9]{8}$")

    @Volatile private var memory: List<Folder>? = null

    /** Bumped by every [save]; Home compares it when it resumes to refresh folder tiles. */
    @Volatile var version: Int = 0
        private set

    fun ref(id: String) = PREFIX + id

    /** The folder id in a "folder:<id>" entry, else null. */
    fun idOf(entry: String): String? = entry.trim().takeIf { it.startsWith(PREFIX) }?.substring(PREFIX.length)?.takeIf { it.isNotEmpty() }

    /** The folders loaded or edited in this process; null until [loadBlocking] ran. */
    fun current(): List<Folder>? = memory

    fun find(id: String): Folder? = memory?.firstOrNull { it.id == id }

    /** Loads once if nothing is in memory yet. Blocking: off the main thread only. */
    fun ensureLoaded(ctx: Context): List<Folder> = memory ?: loadBlocking(ctx)

    /** Reads the file (blocking: off the main thread only) and makes it the in-memory list. Never throws. */
    @Synchronized
    fun loadBlocking(ctx: Context): List<Folder> {
        val f = file(ctx)
        val list = try {
            if (!f.exists()) emptyList() else parse(f.readText())
        } catch (e: Exception) {
            Log.w("SongHome", "unreadable folders.json", e)
            keepBad(f)
            emptyList()
        }
        memory = list
        return list
    }

    /** The folders of an imported `folders.json` (checked exactly like the app's own file), or null when it is unreadable. */
    fun decodeForImport(text: String): List<Folder>? = try {
        parse(text)
    } catch (e: Exception) {
        null
    }

    /** After a restore or undo replaced `folders.json`: reads it again and lets Home refresh. Off the main thread only. */
    fun reloadAfterRestore(ctx: Context) {
        loadBlocking(ctx)
        version++
    }

    private fun parse(text: String): List<Folder> {
        val arr = json.parseToJsonElement(text).jsonObject["folders"] as JsonArray
        val seen = HashSet<String>()
        val out = ArrayList<Folder>()
        for (el in arr) {
            val f = parseOne(el) ?: continue
            if (!seen.add(f.id) || out.size >= MAX_FOLDERS) continue
            out.add(f)
        }
        return out
    }

    private fun parseOne(el: kotlinx.serialization.json.JsonElement): Folder? = try {
        val o = el.jsonObject
        val id = (o["id"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        if (id == null || !ID.matches(id)) null else {
            val apps = (o["apps"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }
                ?.filter { it.isNotBlank() && idOf(it) == null }?.distinct()?.take(MAX_FOLDER_APPS) ?: emptyList()
            Folder(id, cleanName((o["name"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: ""), apps)
        }
    } catch (e: Exception) {
        null
    }

    private fun keepBad(f: File) {
        val bad = File(f.parentFile, f.name + ".bad")
        if (bad.exists()) return
        try { Files.copy(f.toPath(), bad.toPath()) } catch (e: Exception) { Log.w("SongHome", "couldn't keep ${bad.name}", e) }
    }

    /** Memory first, then the write on the layout-save thread (atomic: temp file, then rename; writes stay in order). */
    fun save(ctx: Context, list: List<Folder>) {
        memory = list
        version++
        val app = ctx.applicationContext
        val text = encode(list)
        LayoutSaves.executor.execute {
            try {
                val f = file(app)
                f.parentFile?.mkdirs()
                LayoutStore.writeAtomic(f, text)
            } catch (e: Exception) {
                Log.w("SongHome", "couldn't save folders.json", e)
            }
        }
    }

    internal fun encode(list: List<Folder>): String =
        json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Folder.serializer()), list).let { "{\"folders\":$it}" }

    // ---- editing the in-memory list (callers then [save]) ----

    private fun edit(block: (MutableList<Folder>) -> Boolean): Boolean {
        val list = (memory ?: emptyList()).toMutableList()
        val ok = block(list)
        if (ok) memory = list
        return ok
    }

    /** A new folder holding [first]; null at [MAX_FOLDERS]. [first] leaves any other folder. */
    fun create(name: String, first: String): Folder? {
        var made: Folder? = null
        edit { list ->
            if (list.size >= MAX_FOLDERS) return@edit false
            var id = PageStore.newId()
            while (list.any { it.id == id }) id = PageStore.newId()
            list.replaceAll { f -> if (first in f.apps) f.copy(apps = f.apps - first) else f }
            made = Folder(id, cleanName(name), listOf(first))
            list.add(made!!)
            true
        }
        return made
    }

    /** Puts [component] into folder [id] (it leaves any other folder); false when that folder is full or unknown. */
    fun addApp(id: String, component: String): Boolean = edit { list ->
        val target = list.firstOrNull { it.id == id } ?: return@edit false
        if (component in target.apps) return@edit true
        if (target.apps.size >= MAX_FOLDER_APPS) return@edit false
        list.replaceAll { f -> if (f.id == id) f.copy(apps = f.apps + component) else if (component in f.apps) f.copy(apps = f.apps - component) else f }
        true
    }

    fun removeApp(id: String, component: String) {
        edit { list -> list.replaceAll { f -> if (f.id == id) f.copy(apps = f.apps - component) else f }; true }
    }

    fun rename(id: String, name: String) {
        edit { list -> list.replaceAll { f -> if (f.id == id) f.copy(name = cleanName(name)) else f }; true }
    }

    fun delete(id: String) {
        edit { list -> list.removeAll { it.id == id } }
    }

    private fun cleanName(raw: String): String = raw.trim().take(MAX_NAME).trim().ifEmpty { DEFAULT_NAME }

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, "folders.json")

    internal fun setForTest(list: List<Folder>) { memory = list }
    internal fun resetForTest() { memory = null }
}
