package app.songhome.launcher.safety

/**
 * The :guard watchdog's decision logic, free of Android so it can be unit-tested.
 * All methods must be called from one thread (GuardService's HandlerThread).
 *
 * @param clock monotonic time used to measure heartbeat gaps (elapsedRealtime in production), so a
 *   wall-clock change in the car (time zone fix, GPS sync) can never look like a freeze.
 * @param wallClock wall time stamped on recorded events, comparable with CRASH events across reboots.
 */
class GuardMonitor(
    private val clock: () -> Long,
    private val killUi: (pid: Int) -> Unit,
    private val log: SafetyLog,
    private val handBack: (reason: String) -> Unit,
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private var lastBeat = 0L
    private var uiPid = 0
    /** True while a foreground UI is sending heartbeats; false before the first one, after stop or kill. */
    private var armed = false

    fun onHeartbeat(pid: Int, now: Long = clock()) {
        uiPid = pid
        lastBeat = now
        armed = true
    }

    fun onStop() {
        armed = false
    }

    fun tick() {
        if (!armed) return
        val now = clock()
        if (lastBeat > now) {
            // Clock went backwards: restart the 5 s count from now instead of waiting it out.
            lastBeat = now
            return
        }
        if (!SafetyPolicy.isFrozen(lastBeat, now)) return
        armed = false // one kill per freeze; a new heartbeat re-arms
        // Kill FIRST: record() blocks on a file lock the frozen UI may be holding; killing it frees the lock.
        try {
            killUi(uiPid)
        } catch (t: Throwable) {
            // still record and evaluate
        }
        log.record(SafetyEvent(EventKind.FREEZE, wallClock()))
        if (SafetyPolicy.verdict(log.events(), wallClock()) == Verdict.HAND_BACK) {
            try {
                handBack(REASON_FROZE_TWICE)
            } catch (t: Throwable) {
                // never crash the guard
            }
        }
    }

    internal val lastPidForTest: Int get() = uiPid
    internal val armedForTest: Boolean get() = armed

    companion object {
        const val REASON_FROZE_TWICE = "screen froze twice"
    }
}
