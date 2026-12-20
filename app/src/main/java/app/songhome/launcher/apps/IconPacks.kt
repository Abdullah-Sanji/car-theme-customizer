package app.songhome.launcher.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.Process
import android.util.Xml
import androidx.core.graphics.drawable.toBitmap
import app.songhome.launcher.Background
import org.xmlpull.v1.XmlPullParser
import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors

data class IconPackInfo(val pkg: String, val label: String)

/**
 * Where icon pack data comes from. Implementations only read resources of the pack; the pack's code is never run.
 * All methods are called off the main thread.
 */
interface IconPackSource {
    fun installed(): List<IconPackInfo>
    fun appfilter(pkg: String): AppFilterParser.Result?
    fun drawable(pkg: String, name: String, densityDpi: Int): Drawable?
}

/** Ends the stream (as EOF) after [limit] bytes. */
internal class LimitedInputStream(input: InputStream, private val limit: Long) : FilterInputStream(input) {
    private var count = 0L

    override fun read(): Int {
        if (count >= limit) return -1
        val b = super.read()
        if (b >= 0) count++
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (count >= limit) return -1
        val n = super.read(b, off, minOf(len.toLong(), limit - count).toInt())
        if (n > 0) count += n
        return n
    }

    override fun skip(n: Long): Long {
        val s = super.skip(minOf(n, limit - count))
        if (s > 0) count += s
        return s
    }

    override fun markSupported() = false
}

/** Reads packs through PackageManager: resources and assets only. */
class SystemIconPackSource(private val pm: PackageManager, private val ownPackage: String) : IconPackSource {
    override fun installed(): List<IconPackInfo> = try {
        val intents = ACTIONS.map { Intent(it) } + Intent(Intent.ACTION_MAIN).addCategory(CATEGORY)
        val found = LinkedHashMap<String, IconPackInfo>()
        for (i in intents) {
            for (ri in pm.queryIntentActivities(i, 0)) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName
                if (pkg == ownPackage || pkg in found) continue
                val label = try { ai.applicationInfo?.loadLabel(pm)?.toString() } catch (t: Throwable) { null } ?: pkg
                found[pkg] = IconPackInfo(pkg, label)
            }
        }
        found.values.sortedWith(compareBy<IconPackInfo, String>(String.CASE_INSENSITIVE_ORDER) { it.label }.thenBy { it.pkg })
    } catch (t: Throwable) {
        emptyList()
    }

    override fun appfilter(pkg: String): AppFilterParser.Result? = try {
        val res = pm.getResourcesForApplication(pkg)
        val id = res.getIdentifier("appfilter", "xml", pkg)
        if (id != 0) {
            // Measure first: a compiled XML is inflated whole into native memory by getXml.
            if (!IconPacks.underByteCap(res.openRawResource(id), IconPacks.MAX_APPFILTER_BYTES)) null
            else res.getXml(id).use { AppFilterParser.parse(it) }
        } else {
            LimitedInputStream(res.assets.open("appfilter.xml"), IconPacks.MAX_APPFILTER_BYTES.toLong()).use { input ->
                val p = Xml.newPullParser()
                try { p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) } catch (t: Throwable) { }
                p.setInput(input, null)
                AppFilterParser.parse(p)
            }
        }?.takeUnless { it.tooManyTags }
    } catch (t: Throwable) {
        null
    }

    override fun drawable(pkg: String, name: String, densityDpi: Int): Drawable? = try {
        val res = pm.getResourcesForApplication(pkg)
        var id = res.getIdentifier(name, "drawable", pkg)
        if (id == 0) id = res.getIdentifier(name, "mipmap", pkg)
        if (id == 0) {
            null
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(res, id, o)
            val ok = IconPacks.acceptableBounds(o.outWidth, o.outHeight) {
                // Unknown bounds (an XML drawable): only a vector, which holds no bitmap, may pass.
                res.getXml(id).use { x ->
                    var ev = x.eventType
                    while (ev != XmlPullParser.START_TAG && ev != XmlPullParser.END_DOCUMENT) ev = x.next()
                    if (ev == XmlPullParser.START_TAG) x.name else null
                }
            }
            if (ok) res.getDrawableForDensity(id, densityDpi, null) else null
        }
    } catch (t: Throwable) {
        null
    }

    companion object {
        val ACTIONS = listOf(
            "org.adw.launcher.THEMES",
            "com.novalauncher.THEME",
            "com.teslacoilsw.launcher.THEME",
            "com.anddoes.launcher.THEME",
            "com.gau.go.launcherex.theme",
        )
        const val CATEGORY = "com.fede.launcher.THEME_ICONPACK"
    }
}

/** Loads icon packs on their own thread; every failure means "use the app's own icon". */
object IconPacks {
    const val MAX_APPFILTER_BYTES = 2 * 1024 * 1024
    const val MAX_ITEMS = 20_000
    const val MAX_ICON_SOURCE_PX = 1024

    enum class State { NONE, LOADING, READY, FAILED }

    private class Loaded(val source: IconPackSource) {
        @Volatile var state = State.LOADING
        @Volatile var filter: AppFilterParser.Result? = null
        /** Callers that asked while LOADING (a recreated Home); guarded by `synchronized(this)`. */
        val waiters = ArrayList<() -> Unit>()

        /** Sets the end state and returns everyone to tell. */
        fun finish(st: State): List<() -> Unit> = synchronized(this) {
            state = st
            ArrayList(waiters).also { waiters.clear() }
        }
    }

    private val defaultExecutor: Executor = Executors.newSingleThreadExecutor { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "songhome-iconpack").apply { isDaemon = true }
    }

    @Volatile var source: (Context) -> IconPackSource = { c ->
        val app = c.applicationContext ?: c
        SystemIconPackSource(app.packageManager, app.packageName)
    }

    @Volatile var executor: Executor = defaultExecutor

    private val packs = ConcurrentHashMap<String, Loaded>()

    internal fun tooBig(w: Int, h: Int) = w > MAX_ICON_SOURCE_PX || h > MAX_ICON_SOURCE_PX

    /** Known bounds within the cap, or unknown bounds (<= 0) with a root tag of "vector". Checked before any decode. */
    internal fun acceptableBounds(w: Int, h: Int, rootTag: () -> String?): Boolean =
        if (w > 0 && h > 0) !tooBig(w, h) else try { rootTag() == "vector" } catch (t: Throwable) { false }

    /** Reads [input] (closing it) and says whether it holds at most [cap] bytes. */
    internal fun underByteCap(input: InputStream, cap: Int): Boolean = input.use {
        val buf = ByteArray(8192)
        var total = 0L
        val limited = LimitedInputStream(it, cap + 1L)
        while (true) {
            val n = limited.read(buf)
            if (n < 0) break
            total += n
        }
        total <= cap
    }

    /** Off the main thread. */
    fun installed(ctx: Context): List<IconPackInfo> = try { source(ctx).installed() } catch (t: Throwable) { emptyList() }

    fun state(pkg: String): State = packs[pkg]?.state ?: State.NONE

    /** Main thread. Starts loading [pkg]'s appfilter; [onReady] runs once on the main thread when loading ends (READY or FAILED). */
    fun ensureLoaded(ctx: Context, pkg: String, onReady: () -> Unit) {
        if (pkg.isEmpty()) return
        val app = ctx.applicationContext ?: ctx
        val entry = Loaded(try { source(app) } catch (t: Throwable) { return })
        val existing = packs.putIfAbsent(pkg, entry)
        if (existing != null) {
            // Still loading for an earlier (maybe destroyed) caller: the newest caller gets the refresh too.
            synchronized(existing) { if (existing.state == State.LOADING) existing.waiters.add(onReady) }
            return
        }
        entry.waiters.add(onReady)
        try {
            executor.execute {
                val result = try { entry.source.appfilter(pkg) } catch (t: Throwable) { null }
                if (result != null) entry.filter = result
                entry.finish(if (result == null) State.FAILED else State.READY).forEach { Background.post(it) }
            }
        } catch (t: Throwable) {
            entry.finish(State.FAILED).forEach { Background.post(it) }
        }
    }

    /** Off the main thread. The pack's icon for [component] ("pkg/cls"), or null (own icon then). READY packs only. */
    fun iconFor(ctx: Context, pkg: String, component: String, size: Int): Bitmap? {
        val entry = packs[pkg] ?: return null
        val f = entry.filter ?: return null
        if (entry.state != State.READY) return null
        return try {
            val name = f.byComponent[component] ?: f.byPackage[component.substringBefore('/')] ?: return null
            val dpi = (ctx.applicationContext ?: ctx).resources.displayMetrics.densityDpi
            val d = entry.source.drawable(pkg, name, dpi) ?: return null
            if (tooBig(d.intrinsicWidth, d.intrinsicHeight)) return null
            d.toBitmap(size, size, Bitmap.Config.ARGB_8888)
        } catch (t: Throwable) {
            null
        }
    }

    fun drop(pkg: String) { packs.remove(pkg) }

    fun resetForTest() {
        packs.clear()
        source = { c ->
            val app = c.applicationContext ?: c
            SystemIconPackSource(app.packageManager, app.packageName)
        }
        executor = defaultExecutor
    }
}
