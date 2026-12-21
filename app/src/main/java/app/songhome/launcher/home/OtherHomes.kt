package app.songhome.launcher.home

import android.content.Context
import android.content.Intent

/** Finds BYD's launcher at run time: the enabled HOME activities that are not Song Home or Android's FallbackHome. */
object OtherHomes {
    private const val SETTINGS = "com.android.settings"

    /** Binder work: Background only. Any failure gives an empty set (the redirect then stays inert). */
    fun find(ctx: Context): Set<HomeTarget> = try {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val byPkg = LinkedHashMap<String, MutableSet<String>>()
        for (ri in ctx.packageManager.queryIntentActivities(intent, 0)) {
            val ai = ri.activityInfo ?: continue
            if (!ai.enabled || ai.packageName == ctx.packageName || ai.packageName == SETTINGS) continue
            val set = byPkg.getOrPut(ai.packageName) { LinkedHashSet() }
            set.add(ai.name)
            ai.targetActivity?.let { set.add(it) }
        }
        byPkg.map { HomeTarget(it.key, it.value) }.toSet()
    } catch (t: Throwable) {
        emptySet()
    }
}
