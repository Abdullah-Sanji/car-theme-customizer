package app.songhome.launcher.home

/** One BYD-style launcher: its package and the HOME activity class names (the activity, plus its target if it is an alias). */
data class HomeTarget(val pkg: String, val classes: Set<String>)

/** The four things that must all hold before Song Home's Home is brought forward. */
data class Conditions(
    val featureOn: Boolean,
    val aliasEnabled: Boolean,
    val songHomeIsDefault: Boolean,
    val verdictNormal: Boolean,
) {
    val all: Boolean get() = featureOn && aliasEnabled && songHomeIsDefault && verdictNormal
}

/**
 * Pure decisions for the Home-button redirect (no Android, no clock: callers pass elapsed-realtime milliseconds).
 * Acts only on a transition into another launcher's HOME class that survives a settle with no newer window, is not a
 * deliberate open, is not rate-limited or backed off. Never touches any other app.
 */
class HomeButtonPolicy(private val ownPackage: String) {
    @Volatile var targets: Set<HomeTarget> = emptySet()
    @Volatile var transient: Set<String> = emptySet()

    private var generation = 0
    private var lastRedirectAt = NEVER
    private val redirects = ArrayList<Long>()
    private var backoffUntil = NEVER
    private var noteAt = NEVER
    private var deliberate = false
    private var frontClass: String? = null

    @get:Synchronized var front: String? = null
        private set

    @Synchronized
    fun noteDeliberate(now: Long) {
        noteAt = now
    }

    @Synchronized
    fun backedOff(now: Long): Boolean = backoffUntil != NEVER && now < backoffUntil

    /** Returns the generation to confirm after [SETTLE_MS], or [NO_ACTION]. */
    @Synchronized
    fun onWindowStateChanged(pkg: CharSequence?, cls: CharSequence?, now: Long): Int {
        val p = pkg?.toString()?.takeIf { it.isNotEmpty() } ?: return NO_ACTION
        if (p in transient) return NO_ACTION
        val t = targets
        val targetPkg = t.any { it.pkg == p }
        val c = cls?.toString()
        // Transient windows (status bar, IME) neither change `front` nor cancel a pending redirect (deliberate).
        if (p == front && c == frontClass) return NO_ACTION // exact re-report (rotation): neither cancels nor re-triggers
        val previous = front
        front = p
        frontClass = c
        if (!targetPkg) deliberate = false
        generation++ // any other window (even inside the launcher's package) cancels a pending redirect
        if (previous == p) return NO_ACTION // same app still in front: not a transition
        if (c == null || t.none { it.pkg == p && c in it.classes }) return NO_ACTION
        if (deliberate) return NO_ACTION
        if (noteAt != NEVER && now - noteAt <= GRACE_MS) {
            deliberate = true
            noteAt = NEVER
            return NO_ACTION
        }
        if (backedOff(now)) return NO_ACTION
        if (lastRedirectAt != NEVER) {
            val since = now - lastRedirectAt
            if (since <= FIGHT_MS) {
                backoffUntil = now + BACKOFF_MS
                return NO_ACTION
            }
            if (since < MIN_INTERVAL_MS) return NO_ACTION
        }
        return generation
    }

    /** Called after the settle on a background thread; true means redirect now (and records it). */
    @Synchronized
    fun shouldRedirect(gen: Int, now: Long, c: Conditions): Boolean {
        if (gen != generation || gen == NO_ACTION) return false
        if (!c.all) return false
        val f = front ?: return false
        val fc = frontClass ?: return false
        if (targets.none { it.pkg == f && fc in it.classes } || deliberate || backedOff(now)) return false
        if (lastRedirectAt != NEVER && now - lastRedirectAt < MIN_INTERVAL_MS) return false
        redirects.removeAll { now - it >= BURST_WINDOW_MS }
        if (redirects.size >= BURST_MAX) {
            backoffUntil = now + BACKOFF_MS
            return false
        }
        redirects.add(now)
        lastRedirectAt = now
        return true
    }

    companion object {
        const val SETTLE_MS = 400L
        const val MIN_INTERVAL_MS = 5_000L
        const val FIGHT_MS = 3_000L
        const val BURST_WINDOW_MS = 60_000L
        const val BURST_MAX = 2
        const val BACKOFF_MS = 600_000L
        const val GRACE_MS = 10_000L
        const val TARGETS_TTL_MS = 60_000L
        const val NO_ACTION = -1
        private const val NEVER = Long.MIN_VALUE
    }
}
