package app.songhome.launcher.layout

import android.util.Log
import app.songhome.launcher.apps.AppLookup
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.SecureRandom

data class PageRef(val id: String, val layout: HomeLayout)

/** [pages] always starts with page 1; [manifestOk] is false when the manifest was unreadable (page 1 only then). */
data class PageSet(val pages: List<PageRef>, val manifestOk: Boolean) {
    /** The extra pages' ids, in order. */
    fun ids(): List<String> = pages.drop(1).map { it.id }
}

/**
 * Extra home pages. Page 1 stays in today's layout file (via [LayoutStore], never rewritten here); the extra pages
 * are listed by a per-orientation manifest `pages-<orientation>.json` and each lives in `page-<orientation>-<id>.json`.
 * Callers run these off the main thread.
 */
class PageStore(private val dir: File, private val lookup: AppLookup? = null) {
    private val json = Json { ignoreUnknownKeys = true }
    private val main = LayoutStore(dir, lookup)

    /** Never throws. */
    fun loadPages(o: Orientation): PageSet {
        val page1 = PageRef(MAIN, main.load(o))
        val (ids, ok) = try {
            (manifestIds(o) ?: return PageSet(listOf(page1), false)) to true
        } catch (e: Exception) {
            return PageSet(listOf(page1), false)
        }
        return PageSet(listOf(page1) + ids.map { PageRef(it, loadPage(o, it)) }, ok)
    }

    /** Widget ids on page 1 and every listed page except [skipId]; null when any of them cannot be read. */
    fun referencedWidgetIds(o: Orientation, skipId: String, page1: HomeLayout?, memory: Map<String, HomeLayout>): Set<Int>? {
        val out = HashSet<Int>()
        fun add(st: LayoutStore.Strict): Boolean = when (st) {
            is LayoutStore.Strict.Failed -> false
            is LayoutStore.Strict.Absent -> true
            is LayoutStore.Strict.Loaded -> { st.layout.cards.filter { it.type == CardType.WIDGET }.mapTo(out) { it.widgetId }; true }
        }
        if (page1 != null) add(LayoutStore.Strict.Loaded(page1)) else if (!add(main.loadStrict(o))) return null
        val ids = manifestIds(o) ?: return null
        for (id in (ids + memory.keys).distinct()) {
            if (id == skipId) continue
            if (!add(memory[id]?.let { LayoutStore.Strict.Loaded(it) } ?: loadPageStrict(o, id))) return null
        }
        return out
    }

    /** Extra pages only (page 1 is the caller's), with whether the manifest was readable. */
    fun loadExtras(o: Orientation): PageSet {
        val set = loadPages(o)
        return PageSet(set.pages.drop(1), set.manifestOk)
    }

    private fun loadPage(o: Orientation, id: String): HomeLayout =
        main.readFile(pageFile(o, id), o) ?: HomeLayout(emptyList(), emptyList())

    fun loadPageStrict(o: Orientation, id: String): LayoutStore.Strict = main.strictFile(pageFile(o, id), o)

    /** Page 1 strict, then each listed page strict. An unreadable manifest gives just [Failed]. */
    fun loadPagesStrict(o: Orientation): List<LayoutStore.Strict> {
        val ids = manifestIds(o) ?: return listOf(LayoutStore.Strict.Failed)
        return listOf(main.loadStrict(o)) + ids.map { loadPageStrict(o, it) }
    }

    /** The listed ids; empty when there is no manifest; null when it is unreadable or invalid. */
    fun manifestIds(o: Orientation): List<String>? = try {
        val f = manifestFile(o)
        if (!f.exists()) emptyList() else {
            val arr = json.parseToJsonElement(f.readText()).jsonObject["pages"] as JsonArray
            val ids = arr.map { it.jsonPrimitive.contentOrNull ?: throw IllegalArgumentException("id") }
            if (ids.size > MAX_PAGES - 1 || ids.toSet().size != ids.size || ids.any { !ID.matches(it) }) null else ids
        }
    } catch (e: Exception) {
        Log.w("SongHome", "unreadable page manifest", e)
        null
    }

    fun savePage(o: Orientation, id: String, l: HomeLayout) {
        require(ID.matches(id)) { "bad page id" }
        dir.mkdirs()
        val target = pageFile(o, id)
        // A page file we could not read is kept once as <file>.bad (never overwritten) before we replace it.
        if (target.exists() && main.strictFile(target, o) == LayoutStore.Strict.Failed) {
            val bad = File(dir, target.name + ".bad")
            if (!bad.exists()) try {
                java.nio.file.Files.copy(target.toPath(), bad.toPath())
            } catch (e: Exception) {
                Log.w("SongHome", "couldn't keep ${bad.name}", e)
            }
        }
        LayoutStore.writeAtomic(
            target,
            json.encodeToString(HomeLayout.serializer(), l.copy(dock = emptyList())),
        )
    }

    fun saveManifest(o: Orientation, ids: List<String>) {
        require(ids.size <= MAX_PAGES - 1 && ids.toSet().size == ids.size && ids.all { ID.matches(it) }) { "bad page ids" }
        dir.mkdirs()
        val body = ids.joinToString(",", "{\"pages\":[", "]}") { "\"$it\"" }
        LayoutStore.writeAtomic(manifestFile(o), body)
    }

    fun deletePage(o: Orientation, id: String) {
        if (!ID.matches(id)) return
        val f = pageFile(o, id)
        File(dir, f.name + ".tmp").delete()
        if (f.exists() && !f.delete()) throw java.io.IOException("couldn't delete ${f.name}")
    }

    private fun name(o: Orientation) = if (o == Orientation.LANDSCAPE) "landscape" else "portrait"
    private fun manifestFile(o: Orientation) = File(dir, "pages-${name(o)}.json")
    private fun pageFile(o: Orientation, id: String) = File(dir, "page-${name(o)}-$id.json")

    companion object {
        const val MAIN = ""
        const val MAX_PAGES = 5
        private val ID = Regex("^[a-z0-9]{8}$")
        private const val CHARS = "abcdefghijklmnopqrstuvwxyz0123456789"
        private val random = SecureRandom()

        fun newId(): String = String(CharArray(8) { CHARS[random.nextInt(CHARS.length)] })
    }
}
