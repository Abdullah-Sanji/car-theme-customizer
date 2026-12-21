package app.songhome.launcher.apps

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import app.songhome.launcher.Background
import app.songhome.launcher.settings.Valet
import app.songhome.launcher.ui.FolderIcon
import app.songhome.launcher.util.Lang
import java.text.Collator

data class AppEntry(val component: String, val label: String)

/**
 * Launchable apps, labels and icons. Every method except [cachedIcon], [loadIcon] (which hops threads
 * itself) and [invalidate] talks to PackageManager and reads APK resources: call them off the UI thread.
 */
class AppCatalog(
    private val pm: PackageManager,
    private val ownPackage: String,
    memoryClassMb: Int = 64,
    private val context: Context? = null,
) : AppLookup {

    /** Bumped by [invalidate]; a load that started before a bump does not cache its (old) bitmap. */
    private val generations = java.util.concurrent.ConcurrentHashMap<String, Int>()
    @Volatile private var allGeneration = 0

    private fun generation(pkg: String) = allGeneration.toLong() shl 32 or (generations[pkg] ?: 0).toLong()

    private val icons = object : LruCache<String, Bitmap>(maxOf(1, memoryClassMb) * 1024 * 1024 / 16) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** All launcher activities, alphabetical, without our own HomeAlias (Song Home Settings stays). */
    fun launchable(): List<AppEntry> {
        blockingCall()
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val collator = collatorFactory(context?.let { Lang.locale(it) } ?: java.util.Locale.getDefault())
        return pm.queryIntentActivities(intent, 0)
            .mapNotNull { ri ->
                val ai = ri.activityInfo ?: return@mapNotNull null
                val cn = ComponentName(ai.packageName, ai.name)
                if (cn.flattenToString() == homeAlias) return@mapNotNull null
                AppEntry(cn.flattenToString(), ri.loadLabel(pm)?.toString() ?: ai.packageName)
            }
            .distinctBy { it.component }
            .sortedWith { a, b -> collator.compare(a.label, b.label).takeIf { it != 0 } ?: a.component.compareTo(b.component) }
    }

    /** Shortcut/dock entries resolved to installed apps with labels; missing apps are dropped. */
    fun resolve(entries: List<String>): List<AppEntry> {
        blockingCall()
        context?.let { Folders.ensureLoaded(it) }
        val ctx = context
        return ShortcutResolver.targets(entries, this)
            .filterNot { ctx != null && (Valet.hidesComponent(ctx, it.entry) || Valet.hidesComponent(ctx, it.component)) } // valet mode
            .map { AppEntry(it.component, label(it.component)) }
    }

    override fun hasActivity(component: String): Boolean {
        blockingCall()
        val cn = ComponentName.unflattenFromString(component) ?: return false
        return try {
            pm.getActivityInfo(cn, 0).enabled
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    override fun launchComponent(pkg: String): String? {
        blockingCall()
        return pm.getLaunchIntentForPackage(pkg)?.component?.flattenToString()
    }

    fun label(component: String): String {
        blockingCall()
        Folders.idOf(component)?.let { id -> return Folders.find(id)?.name ?: Folders.DEFAULT_NAME }
        val cn = ComponentName.unflattenFromString(component) ?: return component
        return try {
            pm.getActivityInfo(cn, 0).loadLabel(pm).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            cn.packageName
        }
    }

    /** Memory cache only; safe on the UI thread. */
    fun cachedIcon(component: String, sizePx: Int): Bitmap? {
        folderKey(component, sizePx)?.let { return icons.get(it) }
        return icons.get(key(component, sizePx, IconStyle.current()))
    }

    /** Cache key of a folder's composed icon (it changes with the members and the look); null for a normal app. */
    private fun folderKey(component: String, sizePx: Int): String? {
        val id = Folders.idOf(component) ?: return null
        return FolderIcon.cacheKey(Folders.find(id)?.apps ?: emptyList(), sizePx, IconStyle.current().key)
    }

    /** Loads (or reuses) the icon off the UI thread; [done] runs on the UI thread, with null if unavailable. */
    fun loadIcon(component: String, sizePx: Int, done: (Bitmap?) -> Unit) {
        cachedIcon(component, sizePx)?.let { bmp -> done(bmp); return }
        Background.run {
            val bmp = try { iconBlocking(component, sizePx) } catch (t: Throwable) { null }
            Background.post { done(bmp) }
        }
    }

    /** Off the UI thread only. */
    fun iconBlocking(component: String, sizePx: Int): Bitmap? {
        cachedIcon(component, sizePx)?.let { return it }
        folderKey(component, sizePx)?.let { k ->
            val bmp = FolderIcon.compose(this, Folders.find(Folders.idOf(component)!!)?.apps ?: emptyList(), sizePx)
            icons.put(k, bmp)
            return bmp
        }
        val cn = ComponentName.unflattenFromString(component) ?: return null
        val style = IconStyle.current()
        val gen = generation(cn.packageName)
        blockingCall()
        return try {
            var cacheable = true
            var bmp: Bitmap? = null
            if (style.pack != "") {
                when (IconPacks.state(style.pack)) {
                    IconPacks.State.READY -> {
                        val ctx = context
                        if (ctx != null) bmp = IconPacks.iconFor(ctx, style.pack, component, sizePx)
                    }
                    IconPacks.State.FAILED -> {}
                    else -> cacheable = false // loading (or not started): do not cache the own icon under the pack's key
                }
            }
            if (bmp == null) {
                val d: Drawable = try {
                    pm.getActivityIcon(cn)
                } catch (e: PackageManager.NameNotFoundException) {
                    return null
                }
                bmp = IconShapes.render(d, style.shape, sizePx)
            }
            if (cacheable) {
                synchronized(generations) {
                    if (gen == generation(cn.packageName)) icons.put(key(component, sizePx, style), bmp)
                }
            }
            bmp
        } catch (t: Throwable) {
            android.util.Log.w("SongHome", "icon shaping failed for $component", t)
            try { pm.getActivityIcon(cn).toBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888) } catch (t2: Throwable) { null }
        }
    }

    /** Drops cached icons of [pkg] (or all, if null) after an install/update/uninstall. */
    fun invalidate(pkg: String?) = synchronized(generations) {
        if (pkg == null) {
            allGeneration++
            icons.evictAll()
        } else {
            generations.merge(pkg, 1, Int::plus)
            icons.snapshot().keys.filter { it.startsWith("$pkg/") || it.startsWith(Folders.PREFIX) }.forEach { icons.remove(it) }
        }
    }

    private val homeAlias = "$ownPackage/$ownPackage.HomeAlias"

    private fun key(component: String, sizePx: Int, style: IconStyle) = "$component@$sizePx#${style.key}"

    private fun blockingCall() { onBlockingCall?.invoke() }

    companion object {
        /** The collator for a locale; a test seam (default: [Collator.getInstance]). */
        @Volatile internal var collatorFactory: (java.util.Locale) -> Collator = { Collator.getInstance(it) }

        /** Test tripwire: called at the start of every PackageManager-touching method. */
        @Volatile
        internal var onBlockingCall: (() -> Unit)? = null

        @Volatile private var shared: AppCatalog? = null

        /** One catalog (and icon cache) per process. */
        fun get(ctx: Context): AppCatalog = shared ?: synchronized(this) {
            shared ?: run {
                val app = ctx.applicationContext
                val am = app.getSystemService(ActivityManager::class.java)
                AppCatalog(app.packageManager, app.packageName, am?.memoryClass ?: 64, app).also { shared = it }
            }
        }

        internal fun resetForTest() {
            shared = null
            onBlockingCall = null
        }
    }
}
