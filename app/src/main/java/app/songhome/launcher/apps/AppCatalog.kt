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
        val collator = Collator.getInstance()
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
        return ShortcutResolver.targets(entries, this).map { AppEntry(it.component, label(it.component)) }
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
        val cn = ComponentName.unflattenFromString(component) ?: return component
        return try {
            pm.getActivityInfo(cn, 0).loadLabel(pm).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            cn.packageName
        }
    }

    /** Memory cache only; safe on the UI thread. */
    fun cachedIcon(component: String, sizePx: Int): Bitmap? = icons.get(key(component, sizePx))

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
        val cn = ComponentName.unflattenFromString(component) ?: return null
        val gen = generation(cn.packageName)
        blockingCall()
        val d: Drawable = try {
            pm.getActivityIcon(cn)
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        }
        val bmp = d.toBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        synchronized(generations) {
            if (gen == generation(cn.packageName)) icons.put(key(component, sizePx), bmp)
        }
        return bmp
    }

    /** Drops cached icons of [pkg] (or all, if null) after an install/update/uninstall. */
    fun invalidate(pkg: String?) = synchronized(generations) {
        if (pkg == null) {
            allGeneration++
            icons.evictAll()
        } else {
            generations.merge(pkg, 1, Int::plus)
            icons.snapshot().keys.filter { it.startsWith("$pkg/") }.forEach { icons.remove(it) }
        }
    }

    private val homeAlias = "$ownPackage/$ownPackage.HomeAlias"

    private fun key(component: String, sizePx: Int) = "$component@$sizePx"

    private fun blockingCall() { onBlockingCall?.invoke() }

    companion object {
        /** Test tripwire: called at the start of every PackageManager-touching method. */
        @Volatile
        internal var onBlockingCall: (() -> Unit)? = null

        @Volatile private var shared: AppCatalog? = null

        /** One catalog (and icon cache) per process. */
        fun get(ctx: Context): AppCatalog = shared ?: synchronized(this) {
            shared ?: run {
                val app = ctx.applicationContext
                val am = app.getSystemService(ActivityManager::class.java)
                AppCatalog(app.packageManager, app.packageName, am?.memoryClass ?: 64).also { shared = it }
            }
        }

        internal fun resetForTest() {
            shared = null
            onBlockingCall = null
        }
    }
}
