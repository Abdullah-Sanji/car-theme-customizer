package app.songhome.launcher.widgets

import android.content.Context
import app.songhome.launcher.Background
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.layout.PageStore
import app.songhome.launcher.ui.LayoutSaves
import app.songhome.launcher.share.ShareRecovery
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Deletes widget ids our host holds that no card uses (left by a crash or a killed process mid-add). Once per
 * process, off the main thread. If any page of either orientation fails to load, nothing is deleted: an id may
 * belong to a card we just cannot read right now. Never while a theme, restore or undo is unfinished
 * (`ShareRecovery.whenNoSwap`).
 */
object WidgetCleanup {
    private val ran = AtomicBoolean(false)

    fun runOnce(ctx: Context, backend: WidgetBackend, layouts: (() -> List<LayoutStore.Strict>)? = null) {
        if (!ran.compareAndSet(false, true)) return
        val app = ctx.applicationContext
        val load = layouts ?: {
            val files = app.filesDir
            defaultLayouts(File(files, "layouts")) + undoLayouts(File(files, "share/undo/layouts"))
        }
        Background.run { ShareRecovery.whenNoSwap(app) { clean(backend, load) } }
    }

    /** Page 1 and every extra page of both orientations; what this process committed wins over the files. */
    internal fun defaultLayouts(dir: File): List<LayoutStore.Strict> {
        val store = LayoutStore(dir, null)
        val pages = PageStore(dir, null)
        val all = ArrayList<LayoutStore.Strict>()
        for (o in Orientation.values()) {
            all.add(LayoutSaves.latest(o)?.let { LayoutStore.Strict.Loaded(it) } ?: store.loadStrict(o))
            val extra = LayoutSaves.latestExtraPages(o)
            for ((_, l) in extra) all.add(LayoutStore.Strict.Loaded(l))
            val ids = LayoutSaves.latestPages(o) ?: (pages.manifestIds(o) ?: run { all.add(LayoutStore.Strict.Failed); emptyList() })
            for (id in ids) if (id !in extra) all.add(pages.loadPageStrict(o, id))
        }
        return all
    }

    /**
     * The layouts kept by "Undo last change" (`files/share/undo/layouts`): their widget ids stay allocated so an undo on this
     * unit brings working widgets back. Any file there that does not read cleanly counts as Failed (nothing is deleted).
     */
    internal fun undoLayouts(dir: File): List<LayoutStore.Strict> {
        val store = LayoutStore(dir, null)
        val out = ArrayList<LayoutStore.Strict>()
        for (f in dir.listFiles().orEmpty()) {
            val o = when {
                f.name == "layout-landscape.json" || f.name.startsWith("page-landscape-") -> Orientation.LANDSCAPE
                f.name == "layout-portrait.json" || f.name.startsWith("page-portrait-") -> Orientation.PORTRAIT
                else -> continue
            }
            if (f.name.endsWith(".json")) out.add(store.strictFile(f, o))
        }
        return out
    }

    private fun clean(backend: WidgetBackend, load: () -> List<LayoutStore.Strict>) {
        // Order matters (see WidgetAdds): ids first, then the add in progress, then the layouts.
        val ids = backend.hostIds()
        if (ids.isEmpty()) return
        if (WidgetAdds.allocating) return
        val keep = HashSet<Int>()
        WidgetAdds.pendingId()?.let { keep.add(it) }
        for (s in load()) {
            when (s) {
                is LayoutStore.Strict.Failed -> return
                is LayoutStore.Strict.Absent -> {}
                is LayoutStore.Strict.Loaded -> s.layout.cards.filter { it.type == CardType.WIDGET }.mapTo(keep) { it.widgetId }
            }
        }
        for (id in ids) if (id !in keep) backend.delete(id)
    }

    fun resetForTest() {
        ran.set(false)
    }
}
