package app.songhome.launcher.widgets

import android.content.ComponentName
import app.songhome.launcher.Background
import app.songhome.launcher.layout.Orientation

/**
 * The widget add in progress, process-wide (it outlives a rotation while Android's allow screen or the widget's
 * set-up screen is open). Written on the main thread; [WidgetCleanup] reads it from a background thread.
 *
 * Ordering that keeps [WidgetCleanup] from deleting the id of an add in progress: [allocating] is set before the
 * id is allocated and cleared only after [pending] holds it; when the card is committed, the layout is recorded
 * ([app.songhome.launcher.ui.LayoutSaves.latest]) before [pending] is cleared.
 */
object WidgetAdds {
    data class Pending(val id: Int, val provider: ComponentName, val orientation: Orientation, val hasConfigure: Boolean)

    @Volatile
    var pending: Pending? = null

    /** True from just before an id is allocated until [pending] holds it (or the allocation failed). */
    @Volatile
    var allocating = false

    fun pendingId(): Int? = pending?.id

    /** Drops the add in progress, if any, deleting its id off the main thread. */
    fun cancel(backend: WidgetBackend) {
        val p = pending ?: return
        pending = null
        Background.run { backend.delete(p.id) }
    }

    fun resetForTest() {
        pending = null
        allocating = false
    }
}
