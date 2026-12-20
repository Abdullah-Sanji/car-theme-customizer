package app.songhome.launcher.widgets

import android.content.Context
import app.songhome.launcher.Background
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.ui.LayoutSaves
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Deletes widget ids our host holds that no card uses (left by a crash or a killed process mid-add). Once per
 * process, off the main thread. If either orientation's layout fails to load, nothing is deleted: an id may
 * belong to a card we just cannot read right now.
 */
object WidgetCleanup {
    private val ran = AtomicBoolean(false)

    fun runOnce(ctx: Context, backend: WidgetBackend, layouts: ((Orientation) -> LayoutStore.Strict)? = null) {
        if (!ran.compareAndSet(false, true)) return
        val app = ctx.applicationContext
        val load = layouts ?: { o ->
            LayoutSaves.latest(o)?.let { LayoutStore.Strict.Loaded(it) }
                ?: LayoutStore(File(app.filesDir, "layouts"), null).loadStrict(o)
        }
        Background.run { clean(backend, load) }
    }

    private fun clean(backend: WidgetBackend, load: (Orientation) -> LayoutStore.Strict) {
        // Order matters (see WidgetAdds): ids first, then the add in progress, then the layouts.
        val ids = backend.hostIds()
        if (ids.isEmpty()) return
        if (WidgetAdds.allocating) return
        val keep = HashSet<Int>()
        WidgetAdds.pendingId()?.let { keep.add(it) }
        for (o in Orientation.values()) {
            when (val s = load(o)) {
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
