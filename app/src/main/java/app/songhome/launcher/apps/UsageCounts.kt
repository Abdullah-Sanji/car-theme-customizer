package app.songhome.launcher.apps

import android.content.Context
import app.songhome.launcher.Background

/**
 * How often each app was started from Song Home itself (cards, dock, app list); the "Most used" sort reads it.
 * Only Song Home's own launches count. Stored in the `songhome_usage` prefs file (component → count) and trimmed
 * to the [MAX_USAGE_ENTRIES] highest counts. Reads and writes run off the main thread.
 */
object UsageCounts {
    const val NAME = "songhome_usage"
    const val MAX_USAGE_ENTRIES = 500

    private val lock = Any()

    /** Counts one launch of [component]; the write happens on [Background]. */
    fun record(ctx: Context, component: String) {
        val app = ctx.applicationContext
        Background.run {
            synchronized(lock) {
                val sp = app.getSharedPreferences(NAME, Context.MODE_PRIVATE)
                val counts = readAll(sp)
                counts[component] = (counts[component] ?: 0) + 1
                val e = sp.edit()
                val keep = if (counts.size > MAX_USAGE_ENTRIES) {
                    // Drop the lowest counts (ties: the alphabetically later component goes first).
                    counts.entries
                        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                        .take(MAX_USAGE_ENTRIES).map { it.key }.toSet()
                } else counts.keys
                for (k in counts.keys) if (k !in keep) e.remove(k)
                if (component in keep) e.putInt(component, counts.getValue(component))
                e.apply()
            }
        }
    }

    /** Blocking: off the main thread only. Non-numeric values are ignored. */
    fun countsBlocking(ctx: Context): Map<String, Int> = synchronized(lock) {
        readAll(ctx.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE))
    }

    /** Forgets every count (on [Background]). */
    fun clear(ctx: Context) {
        val app = ctx.applicationContext
        Background.run {
            synchronized(lock) { app.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit().clear().apply() }
        }
    }

    private fun readAll(sp: android.content.SharedPreferences): MutableMap<String, Int> {
        val out = HashMap<String, Int>()
        for ((k, v) in sp.all) if (v is Int && v > 0) out[k] = v
        return out
    }

    internal fun resetForTest() {}
}
