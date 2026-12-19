package app.songhome.launcher.safety

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GuardMonitorTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 1_000_000L
    private val calls = mutableListOf<String>()
    private val log by lazy { RecordingLog(File(tmp.root, "safety.json"), calls) }
    private val monitor by lazy {
        GuardMonitor(
            clock = { now },
            killUi = { pid -> calls += "kill:$pid" },
            log = log,
            handBack = { reason -> calls += "handBack:$reason" },
            wallClock = { now },
        )
    }

    /** Records "record:<kind>" into the shared call list so ordering against kill can be asserted. */
    private class RecordingLog(file: File, private val calls: MutableList<String>) : SafetyLog(file) {
        override fun record(e: SafetyEvent) {
            calls += "record:${e.kind}"
            super.record(e)
        }
    }

    private fun advance(ms: Long) { now += ms; monitor.tick() }

    @Test fun noHeartbeatYetNeverKills() {
        repeat(20) { advance(1_000) }
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun healthyHeartbeatsNeverKill() {
        repeat(30) { monitor.onHeartbeat(42, now); advance(1_000) }
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun noKillBeforeFiveSeconds() {
        monitor.onHeartbeat(42, now)
        now += SafetyPolicy.FREEZE_MS - 1
        monitor.tick()
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun freezeKillsThenRecordsInThatOrder() {
        monitor.onHeartbeat(42, now)
        now += SafetyPolicy.FREEZE_MS
        monitor.tick()
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
        assertEquals(listOf(SafetyEvent(EventKind.FREEZE, now)), log.events())
    }

    @Test fun stopPreventsKill() {
        monitor.onHeartbeat(42, now)
        monitor.onStop()
        repeat(20) { advance(1_000) }
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun heartbeatAfterStopRearms() {
        monitor.onHeartbeat(42, now)
        monitor.onStop()
        advance(60_000)
        monitor.onHeartbeat(42, now)
        repeat(5) { advance(1_000) }
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun firstFreezeDoesNotHandBack() {
        monitor.onHeartbeat(42, now)
        repeat(6) { advance(1_000) }
        assertFalse(calls.any { it.startsWith("handBack") })
    }

    @Test fun secondFreezeWithinWindowHandsBack() {
        monitor.onHeartbeat(42, now)
        repeat(6) { advance(1_000) }
        advance(60_000)
        monitor.onHeartbeat(43, now)
        repeat(6) { advance(1_000) }
        assertEquals(
            listOf("kill:42", "record:FREEZE", "kill:43", "record:FREEZE", "handBack:screen froze twice"),
            calls,
        )
    }

    @Test fun crashThenFreezeWithinWindowHandsBack() {
        log.record(SafetyEvent(EventKind.CRASH, now - 60_000))
        calls.clear()
        monitor.onHeartbeat(42, now)
        repeat(6) { advance(1_000) }
        assertEquals(listOf("kill:42", "record:FREEZE", "handBack:screen froze twice"), calls)
    }

    @Test fun secondFreezeOutsideWindowDoesNotHandBack() {
        monitor.onHeartbeat(42, now)
        repeat(6) { advance(1_000) }
        advance(SafetyPolicy.WINDOW_MS + 1_000)
        monitor.onHeartbeat(43, now)
        repeat(6) { advance(1_000) }
        assertEquals(listOf("kill:42", "record:FREEZE", "kill:43", "record:FREEZE"), calls)
    }

    @Test fun heartbeatAfterKillFromNewPidResetsState() {
        monitor.onHeartbeat(42, now)
        repeat(6) { advance(1_000) }
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
        calls.clear()
        // Restarted UI: healthy beats from the new pid never kill...
        repeat(20) { monitor.onHeartbeat(77, now); advance(1_000) }
        assertEquals(emptyList<String>(), calls)
        // ...and a freeze of the new process kills the new pid, not the old one.
        repeat(6) { advance(1_000) }
        assertEquals(listOf("kill:77", "record:FREEZE", "handBack:screen froze twice"), calls)
    }

    @Test fun clockJumpBackDoesNotKill() {
        monitor.onHeartbeat(42, now)
        now -= 3 * 3_600_000L // clock jumps back three hours
        repeat(3) { advance(1_000) }
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun freezeAfterClockJumpBackIsStillDetected() {
        monitor.onHeartbeat(42, now)
        now -= 3 * 3_600_000L
        monitor.tick() // re-baselines to the new clock
        repeat(5) { advance(1_000) }
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun killsOnlyOncePerFreeze() {
        monitor.onHeartbeat(42, now)
        repeat(60) { advance(1_000) }
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun throwingKillStillRecordsAndHandsBack() {
        val m = GuardMonitor(
            clock = { now },
            killUi = { throw SecurityException("nope") },
            log = log,
            handBack = { calls += "handBack:$it" },
            wallClock = { now },
        )
        log.record(SafetyEvent(EventKind.CRASH, now - 1_000))
        calls.clear()
        m.onHeartbeat(42, now)
        now += SafetyPolicy.FREEZE_MS
        m.tick()
        assertEquals(listOf("record:FREEZE", "handBack:screen froze twice"), calls)
    }

    @Test fun eventUsesWallClockNotMonotonicClock() {
        var mono = 500L
        val m = GuardMonitor(
            clock = { mono },
            killUi = {},
            log = log,
            handBack = {},
            wallClock = { 1_700_000_000_000L },
        )
        m.onHeartbeat(42, mono)
        mono += SafetyPolicy.FREEZE_MS
        m.tick()
        assertEquals(listOf(SafetyEvent(EventKind.FREEZE, 1_700_000_000_000L)), log.events())
    }
}
