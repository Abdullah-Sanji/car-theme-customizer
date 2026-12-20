package app.songhome.launcher.apps

import android.graphics.drawable.Drawable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** An [IconPackSource] the tests drive by hand. */
class FakeIconPackSource : IconPackSource {
    var packs: List<IconPackInfo> = emptyList()
    var filter: AppFilterParser.Result? = AppFilterParser.Result(emptyMap(), emptyMap())
    var throwOnAppfilter = false
    var delayMs = 0L
    val drawables = HashMap<String, Drawable>()
    val appfilterThreads = CopyOnWriteArrayList<String>()
    val appfilterCalls = AtomicInteger()

    override fun installed(): List<IconPackInfo> = packs

    override fun appfilter(pkg: String): AppFilterParser.Result? {
        appfilterCalls.incrementAndGet()
        appfilterThreads.add(Thread.currentThread().name)
        if (delayMs > 0) Thread.sleep(delayMs)
        if (throwOnAppfilter) throw IllegalStateException("broken pack")
        return filter
    }

    override fun drawable(pkg: String, name: String, densityDpi: Int): Drawable? = drawables["$pkg/$name"]
}
