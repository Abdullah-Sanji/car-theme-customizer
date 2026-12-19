package app.songhome.launcher.apps

/** What is installed, as seen by [ShortcutResolver]. Implementations may block (PackageManager): call off the UI thread. */
interface AppLookup {
    /** True if the "package/fully.qualified.Activity" component exists. */
    fun hasActivity(component: String): Boolean

    /** The "package/Activity" of the package's launch intent, or null if not installed or not launchable. */
    fun launchComponent(pkg: String): String?
}

/** A shortcut entry as written in the layout, and the component that launches it. */
data class Target(val entry: String, val component: String)

/**
 * Shortcut and dock entries are either a "package/activity" component or a bare package name meaning
 * "that package's launch intent". Entries whose app is gone are dropped silently, order is kept.
 */
object ShortcutResolver {

    /** Keeps order; drops entries not in [installed] (which holds installed components and launchable packages). */
    fun resolve(components: List<String>, installed: Set<String>): List<String> =
        components.filter { it in installed }

    /** Resolves every entry to its launch component, keeping order and dropping missing or malformed ones. */
    fun targets(entries: List<String>, lookup: AppLookup): List<Target> {
        val resolved = LinkedHashMap<String, String>()
        for (raw in entries) {
            val entry = normalize(raw)
            if (entry in resolved) continue
            val component = componentFor(entry, lookup) ?: continue
            resolved[entry] = component
        }
        return resolve(entries.map(::normalize), resolved.keys).distinct().map { Target(it, resolved.getValue(it)) }
    }

    /** Trims, and expands "pkg/.Cls" to "pkg/pkg.Cls". Bare packages are returned trimmed. */
    fun normalize(entry: String): String {
        val e = entry.trim()
        val slash = e.indexOf('/')
        if (slash < 0) return e
        val pkg = e.substring(0, slash)
        val cls = e.substring(slash + 1)
        return if (cls.startsWith(".")) "$pkg/$pkg$cls" else e
    }

    private fun componentFor(entry: String, lookup: AppLookup): String? {
        if (entry.isEmpty()) return null
        val slash = entry.indexOf('/')
        if (slash < 0) return safe { lookup.launchComponent(entry) }
        if (slash == 0 || slash == entry.length - 1) return null
        return entry.takeIf { safe { lookup.hasActivity(entry) } == true }
    }

    private inline fun <T> safe(block: () -> T): T? = try { block() } catch (e: RuntimeException) { null }
}
