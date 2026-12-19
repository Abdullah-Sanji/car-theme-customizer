package app.songhome.launcher.safety

/**
 * The :guard watchdog's decision logic, free of Android so it can be unit-tested.
 * All methods must be called from one thread (GuardService's HandlerThread).
 *
 * The UI process says HELLO when it connects, then sends a HEARTBEAT every second from its main
 * thread for as long as it lives (foreground or not). No first heartbeat within [STARTUP_GRACE_MS]
 * of HELLO, or a gap of [SafetyPolicy.FREEZE_MS] after one, is a freeze.
 *
 * @param clock monotonic time for heartbeat gaps (uptimeMillis in production: excludes deep sleep and
 *   ignores wall-clock changes, so neither a parked car nor a time-zone fix looks like a freeze).
 * @param wallClock wall time stamped on recorded events, comparable with CRASH events across reboots.
 * @param isAlive whether a killed pid still exists; while it does, the kill is retried every [KILL_RETRY_MS].
 */
class GuardMonitor(
    private val clock: () -> Long,
    private val killUi: (pid: Int) -> Unit,
    private val log: SafetyLog,
    private val handBack: (reason: String) -> Unit,
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val isAlive: (pid: Int) -> Boolean = { false },
) {
    private var uiPid = 0
    /** Last HELLO or HEARTBEAT time on [clock]. */
    private var lastBeat = 0L
    private var gotHeartbeat = false
    /** True while a live UI is connected; false before HELLO and after a kill. */
    private var armed = false
    /** The pid we killed and keep re-killing while it lingers; 0 = none. */
    private var killedPid = 0
    private var lastKillAt = 0L
    /** [clock] at the previous tick; 0 = none yet. */
    private var lastTick = 0L

    /**
     * A UI process connected. If the log already holds enough recent trouble (e.g. crashes recorded by a
     * UI that died before it could hand back), hand HOME back now: this must not depend on the UI getting
     * far enough to do it. events() takes no lock, so this cannot hang the guard.
     */
    fun onHello(pid: Int, now: Long = clock()) {
        arm(pid, now)
        val verdict = try { SafetyPolicy.verdict(log.events(), wallClock()) } catch (t: Throwable) { Verdict.NORMAL }
        if (verdict == Verdict.HAND_BACK) safeHandBack(REASON_REPEATED)
    }

    private fun arm(pid: Int, now: Long) {
        uiPid = pid
        lastBeat = now
        gotHeartbeat = false
        armed = true
        killedPid = 0
    }

    fun onHeartbeat(pid: Int, now: Long = clock()) {
        if (pid == killedPid) return // late message from the process we just killed
        if (pid != uiPid || !armed) {
            // Beat without (or before) its HELLO, e.g. guard restarted: watch this pid from now.
            arm(pid, now)
        }
        lastBeat = now
        gotHeartbeat = true
    }

    fun tick() {
        val now = clock()
        val previous = lastTick
        lastTick = now
        retryKill(now)
        if (!armed) return
        // A late tick means the whole system stalled (the guard was delayed too), not just the UI.
        // A real UI freeze leaves our ticks on time. Credit the UI with the stall before judging.
        if (previous != 0L && now > previous && now - previous > TICK_MS + STALL_SLACK_MS) {
            val lateness = now - previous - TICK_MS
            if (lastBeat <= now) lastBeat = minOf(now, lastBeat + lateness)
        }
        if (lastBeat > now) {
            // Clock went backwards: restart the count from now instead of waiting it out.
            lastBeat = now
            return
        }
        val limit = if (gotHeartbeat) SafetyPolicy.FREEZE_MS else STARTUP_GRACE_MS
        if (now - lastBeat < limit) return
        onFreeze(now)
    }

    private fun onFreeze(now: Long) {
        armed = false // one freeze event per freeze; a HELLO re-arms
        killedPid = uiPid
        lastKillAt = now
        // 1. Kill FIRST: record() blocks on a file lock the frozen UI may hold; killing it frees the lock.
        safeKill(uiPid)
        val event = SafetyEvent(EventKind.FREEZE, wallClock())
        // 2. If this freeze tips the verdict, give HOME back before touching the (lockable) log.
        //    events() takes no lock, so this cannot hang.
        if (SafetyPolicy.verdict(log.events() + event, event.atMillis) == Verdict.HAND_BACK) {
            safeHandBack(REASON_FROZE_TWICE)
            log.record(event)
        } else {
            log.record(event)
            // Another process may have recorded meanwhile (e.g. a CRASH).
            if (SafetyPolicy.verdict(log.events(), wallClock()) == Verdict.HAND_BACK) safeHandBack(REASON_FROZE_TWICE)
        }
    }

    private fun retryKill(now: Long) {
        if (killedPid == 0) return
        if (now < lastKillAt) lastKillAt = now
        if (now - lastKillAt < KILL_RETRY_MS) return
        val stillAlive = try { isAlive(killedPid) } catch (t: Throwable) { false }
        if (!stillAlive) {
            killedPid = 0
            return
        }
        lastKillAt = now
        safeKill(killedPid)
    }

    private fun safeKill(pid: Int) {
        try { killUi(pid) } catch (t: Throwable) { /* still record and evaluate */ }
    }

    private fun safeHandBack(reason: String) {
        try { handBack(reason) } catch (t: Throwable) { /* never crash the guard */ }
    }

    internal val lastPidForTest: Int get() = uiPid
    internal val armedForTest: Boolean get() = armed

    companion object {
        const val REASON_FROZE_TWICE = "screen froze twice"
        const val REASON_REPEATED = "Song Home had repeated problems"
        const val STARTUP_GRACE_MS = 15_000L
        const val KILL_RETRY_MS = 3_000L
        /** Must match GuardService's tick period. */
        const val TICK_MS = 1_000L
        const val STALL_SLACK_MS = 1_000L
    }
}
