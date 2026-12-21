package app.songhome.launcher.share

import android.content.Context
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.DefaultLayouts
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.layout.PageStore
import app.songhome.launcher.ui.LayoutSaves
import kotlinx.serialization.json.Json
import java.io.File

/** What the layouts of a theme or backup contain, and how they are read for export (off the main thread). */
object LayoutCodec {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * A theme keeps the look of every card but none of the driver's own content: destinations, people, note text and the
     * photo-frame folder are emptied and widget ids dropped (the provider stays). Apps, positions, sizes, types and the per-card
     * style fields stay.
     */
    fun forTheme(layout: HomeLayout): HomeLayout = layout.copy(cards = layout.cards.map { c ->
        when (c.type) {
            CardType.PLACES -> c.copy(places = emptyList())
            CardType.CONTACTS -> c.copy(contacts = emptyList())
            CardType.NOTE -> c.copy(text = "")
            CardType.PHOTOS -> c.copy(frame = "")
            CardType.WIDGET -> c.copy(widgetId = 0)
            else -> c
        }
    })

    /** A backup keeps everything except widget ids, which belong to one unit and one install. */
    fun forExport(layout: HomeLayout): HomeLayout =
        layout.copy(cards = layout.cards.map { if (it.type == CardType.WIDGET) it.copy(widgetId = 0) else it })

    /**
     * The layout files of every page of both orientations, as zip entry name → JSON text: page 1 (`layouts/<o>.json`, with the
     * dock), the extra pages' manifest (`layouts/pages-<o>.json`, only when there are extra pages) and each extra page
     * (`layouts/page-<o>-<id>.json`). The newest layouts committed in this process win over the files. A layout file that
     * cannot be read stops the export with [ExportError.LAYOUT_DAMAGED]; a page 1 that was never saved is the default layout.
     * [transform] is [forTheme] or [forExport].
     */
    fun collectLayoutFiles(ctx: Context, transform: (HomeLayout) -> HomeLayout = ::forExport): Map<String, String> {
        val dir = File(ctx.filesDir, "layouts")
        val store = LayoutStore(dir)
        val pages = PageStore(dir)
        val out = LinkedHashMap<String, String>()
        for (o in listOf(Orientation.LANDSCAPE, Orientation.PORTRAIT)) {
            val name = if (o == Orientation.LANDSCAPE) "landscape" else "portrait"
            val page1 = LayoutSaves.latest(o) ?: when (val st = store.loadStrict(o)) {
                is LayoutStore.Strict.Loaded -> st.layout
                is LayoutStore.Strict.Absent -> DefaultLayouts.forOrientation(o, DefaultLayouts.dockFor(null))
                is LayoutStore.Strict.Failed -> throw ExportException(ExportError.LAYOUT_DAMAGED)
            }
            out["layouts/$name.json"] = json.encodeToString(HomeLayout.serializer(), transform(page1))
            val ids = LayoutSaves.latestPages(o) ?: pages.manifestIds(o) ?: throw ExportException(ExportError.LAYOUT_DAMAGED)
            if (ids.isEmpty()) continue
            out["layouts/pages-$name.json"] = ids.joinToString(",", "{\"pages\":[", "]}") { "\"$it\"" }
            for (id in ids) {
                val page = LayoutSaves.latest(o, id) ?: when (val st = pages.loadPageStrict(o, id)) {
                    is LayoutStore.Strict.Loaded -> st.layout
                    is LayoutStore.Strict.Absent -> HomeLayout(emptyList(), emptyList())
                    is LayoutStore.Strict.Failed -> throw ExportException(ExportError.LAYOUT_DAMAGED)
                }
                out["layouts/page-$name-$id.json"] = json.encodeToString(HomeLayout.serializer(), transform(page).copy(dock = emptyList()))
            }
        }
        return out
    }
}
