package app.songhome.launcher.widgets

import android.app.Activity
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A [WidgetBackend] for tests. Records every call; off-main methods called on the main looper (or main
 * methods called elsewhere) are recorded in [wrongThread] and throw.
 */
class FakeWidgetBackend : WidgetBackend {
    var providers: List<WidgetProvider> = emptyList()
    var allowBind = true
    var configureResult = true
    var createViewResult: ((Context) -> AppWidgetHostView?)? = null
    val infos = HashMap<Int, AppWidgetProviderInfo>()
    var hostIds: IntArray = IntArray(0)
    private var nextId = 100

    val allocated = CopyOnWriteArrayList<Int>()
    val deleted = CopyOnWriteArrayList<Int>()
    val bound = CopyOnWriteArrayList<Pair<Int, ComponentName>>()
    val configured = CopyOnWriteArrayList<Int>()
    val created = CopyOnWriteArrayList<Int>()
    val sizes = CopyOnWriteArrayList<List<Int>>()
    val providerCalls = CopyOnWriteArrayList<Int>()
    val wrongThread = CopyOnWriteArrayList<String>()
    var listening = false
    var everListened = false

    private fun offMain(name: String) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            wrongThread.add("$name on main")
            throw IllegalStateException("$name on main")
        }
    }

    private fun onMain(name: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            wrongThread.add("$name off main")
            throw IllegalStateException("$name off main")
        }
    }

    override fun providers(densityDpi: Int): List<WidgetProvider> { offMain("providers"); providerCalls.add(densityDpi); return providers }
    override fun allocate(): Int { offMain("allocate"); val id = nextId++; allocated.add(id); return id }
    override fun bindIfAllowed(id: Int, provider: ComponentName): Boolean {
        offMain("bindIfAllowed")
        if (allowBind) bound.add(id to provider)
        return allowBind
    }
    override fun info(id: Int): AppWidgetProviderInfo? { offMain("info"); return infos[id] }
    override fun delete(id: Int) { offMain("delete"); deleted.add(id) }
    override fun hostIds(): IntArray { offMain("hostIds"); return hostIds }
    override fun updateSize(id: Int, minW: Int, minH: Int, maxW: Int, maxH: Int) {
        offMain("updateSize"); sizes.add(listOf(id, minW, minH, maxW, maxH))
    }

    override fun startListening() { onMain("startListening"); listening = true; everListened = true }
    override fun stopListening() { onMain("stopListening"); listening = false }
    override fun createView(ctx: Context, id: Int, info: AppWidgetProviderInfo): AppWidgetHostView? {
        onMain("createView")
        created.add(id)
        val f = createViewResult
        return if (f != null) f(ctx) else SafeWidgetHostView(ctx)
    }
    var clearedViews = 0
    override fun clearViews() { onMain("clearViews"); clearedViews++ }
    override fun startConfigure(activity: Activity, id: Int, requestCode: Int): Boolean {
        onMain("startConfigure")
        configured.add(id)
        return configureResult
    }

    companion object {
        fun info(provider: ComponentName, configure: ComponentName? = null) = AppWidgetProviderInfo().apply {
            this.provider = provider
            this.configure = configure
            minWidth = 100
            minHeight = 100
        }
    }
}
