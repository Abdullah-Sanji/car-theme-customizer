package app.songhome.launcher.safety

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GuardMonitorTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Monotonic (uptime) clock used for heartbeat gaps. */
    private var now = 1_000_000L
    /** Wall clock stamped on events; moves with [now] unless a test splits them. */
    private var wallOffset = 1_700_000_000_000L
    private val alive = mutableSetOf<Int>()
    private val calls = mutableListOf<String>()
    private val log by lazy { RecordingLog(File(tmp.root, "safety.json"), calls) }
    private val monitor by lazy {
        GuardMonitor(
            clock = { now },
            killUi = { pid -> calls += "kill:$pid" },
            log = log,
            handBack = { reason -> calls += "handBack:$reason" },
            wallClock = { now + wallOffset },
            isAlive = { pid -> pid in alive },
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
    private fun connect(pid: Int) { monitor.onHello(pid, now); monitor.onHeartbeat(pid, now) }
    private fun freezeFor(ms: Long) { var left = ms; while (left > 0) { advance(1_000); left -= 1_000 } }

    @Test fun nothingConnectedNeverKills() {
        repeat(60) { advance(1_000) }
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun healthyHeartbeatsNeverKill() {
        connect(42)
        repeat(30) { monitor.onHeartbeat(42, now); advance(1_000) }
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun noKillBeforeFiveSeconds() {
        connect(42)
        now += SafetyPolicy.FREEZE_MS - 1
        monitor.tick()
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun freezeKillsThenRecordsInThatOrder() {
        connect(42)
        now += SafetyPolicy.FREEZE_MS
        monitor.tick()
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
        assertEquals(listOf(SafetyEvent(EventKind.FREEZE, now + wallOffset)), log.events())
    }

    @Test fun freezeBeforeFirstHeartbeatIsDetectedAfterGrace() {
        monitor.onHello(42, now)
        now += GuardMonitor.STARTUP_GRACE_MS - 1
        monitor.tick()
        assertEquals(emptyList<String>(), calls)
        now += 1
        monitor.tick()
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun firstHeartbeatSwitchesFromGraceToFreezeRule() {
        monitor.onHello(42, now)
        freezeFor(10_000)
        assertEquals(emptyList<String>(), calls)
        monitor.onHeartbeat(42, now)
        freezeFor(SafetyPolicy.FREEZE_MS) // ticks stay on time, as in production
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun backgroundedUiIsStillWatched() {
        // There is no "stop": the UI process is watched for as long as it lives.
        connect(42)
        repeat(4) { monitor.onHeartbeat(42, now); advance(1_000) }
        freezeFor(SafetyPolicy.FREEZE_MS)
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun helloAfterGuardRestartRearms() {
        // A fresh monitor stands in for a restarted :guard process: nothing armed until HELLO.
        val restarted = GuardMonitor({ now }, { calls += "kill:$it" }, log, { calls += "handBack:$it" }, { now })
        repeat(30) { now += 1_000; restarted.tick() }
        assertEquals(emptyList<String>(), calls)
        restarted.onHello(42, now)
        restarted.onHeartbeat(42, now)
        repeat(5) { now += 1_000; restarted.tick() }
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun firstFreezeDoesNotHandBack() {
        connect(42)
        freezeFor(6_000)
        assertFalse(calls.any { it.startsWith("handBack") })
    }

    @Test fun secondFreezeWithinWindowHandsBack() {
        connect(42)
        freezeFor(6_000)
        advance(60_000)
        connect(43)
        freezeFor(6_000)
        assertEquals(
            listOf("kill:42", "record:FREEZE", "kill:43", "handBack:screen froze twice", "record:FREEZE"),
            calls,
        )
    }

    @Test fun secondFreezeDisablesHomeBeforeRecording() {
        log.record(SafetyEvent(EventKind.FREEZE, now + wallOffset - 60_000))
        calls.clear()
        connect(42)
        now += SafetyPolicy.FREEZE_MS
        monitor.tick()
        assertEquals(listOf("kill:42", "handBack:screen froze twice", "record:FREEZE"), calls)
        assertEquals(2, log.events().size)
    }

    @Test fun crashThenFreezeWithinWindowHandsBack() {
        log.record(SafetyEvent(EventKind.CRASH, now + wallOffset - 60_000))
        calls.clear()
        connect(42)
        freezeFor(6_000)
        assertEquals(listOf("kill:42", "handBack:screen froze twice", "record:FREEZE"), calls)
    }

    @Test fun secondFreezeOutsideWindowDoesNotHandBack() {
        connect(42)
        freezeFor(6_000)
        advance(SafetyPolicy.WINDOW_MS + 1_000)
        connect(43)
        freezeFor(6_000)
        assertEquals(listOf("kill:42", "record:FREEZE", "kill:43", "record:FREEZE"), calls)
    }

    @Test fun heartbeatAfterKillFromNewPidResetsState() {
        connect(42)
        freezeFor(6_000)
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
        calls.clear()
        // Restarted UI: healthy beats from the new pid never kill...
        monitor.onHello(77, now)
        repeat(20) { monitor.onHeartbeat(77, now); advance(1_000) }
        assertEquals(emptyList<String>(), calls)
        // ...and a freeze of the new process kills the new pid, not the old one.
        freezeFor(6_000)
        assertEquals(listOf("kill:77", "handBack:screen froze twice", "record:FREEZE"), calls)
    }

    @Test fun heartbeatFromKilledPidDoesNotRearm() {
        connect(42)
        freezeFor(6_000)
        calls.clear()
        monitor.onHeartbeat(42, now) // late beat from the process we just killed
        freezeFor(30_000)
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun clockJumpBackDoesNotKill() {
        connect(42)
        now -= 3 * 3_600_000L
        repeat(3) { advance(1_000) }
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun freezeAfterClockJumpBackIsStillDetected() {
        connect(42)
        now -= 3 * 3_600_000L
        monitor.tick() // re-baselines to the new clock
        repeat(5) { advance(1_000) }
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun sleepGapDoesNotCountAsFreeze() {
        connect(42)
        // Car parked overnight: wall time moves 10 h, uptime (deep sleep excluded) barely moves.
        wallOffset += 10 * 3_600_000L
        advance(1_000)
        monitor.onHeartbeat(42, now)
        advance(1_000)
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun killsOnlyOncePerFreeze() {
        connect(42)
        freezeFor(60_000)
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun killIsRetriedWhileProcessStillAlive() {
        connect(42)
        alive += 42
        freezeFor(5_000)
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
        advance(1_000); advance(1_000)
        assertEquals("no retry before 3 s", 2, calls.size)
        advance(1_000) // 3 s after the kill
        assertEquals(listOf("kill:42", "record:FREEZE", "kill:42"), calls)
        freezeFor(3_000)
        assertEquals(listOf("kill:42", "record:FREEZE", "kill:42", "kill:42"), calls)
        alive -= 42
        freezeFor(30_000)
        assertEquals("stops once dead, records only one event", 4, calls.size)
        assertEquals(1, log.events().size)
    }

    @Test fun helloStopsKillRetries() {
        connect(42)
        alive += 42
        freezeFor(5_000)
        monitor.onHello(43, now)
        monitor.onHeartbeat(43, now)
        repeat(10) { monitor.onHeartbeat(43, now); advance(1_000) }
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun throwingKillStillRecordsAndHandsBack() {
        val m = GuardMonitor(
            clock = { now },
            killUi = { throw SecurityException("nope") },
            log = log,
            handBack = { calls += "handBack:$it" },
            wallClock = { now + wallOffset },
        )
        log.record(SafetyEvent(EventKind.CRASH, now + wallOffset - 1_000))
        calls.clear()
        m.onHello(42, now); m.onHeartbeat(42, now)
        now += SafetyPolicy.FREEZE_MS
        m.tick()
        assertEquals(listOf("handBack:screen froze twice", "record:FREEZE"), calls)
    }

    @Test fun eventUsesWallClockNotMonotonicClock() {
        var mono = 500L
        val m = GuardMonitor({ mono }, {}, log, {}, { 1_700_000_000_000L })
        m.onHello(42, mono); m.onHeartbeat(42, mono)
        mono += SafetyPolicy.FREEZE_MS
        m.tick()
        assertEquals(listOf(SafetyEvent(EventKind.FREEZE, 1_700_000_000_000L)), log.events())
    }

    @Test fun systemStallDelayingGuardTickIsNotAFreeze() {
        connect(42)
        advance(1_000)
        now += 30_000 // whole system paused: the guard's tick came 29 s late
        monitor.tick()
        assertEquals(emptyList<String>(), calls)
        monitor.onHeartbeat(42, now) // the UI's queued beat arrives right after
        repeat(3) { advance(1_000) }
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun realFreezeWithOnTimeTicksStillDetectedAt5s() {
        connect(42)
        repeat(4) { advance(1_000) }
        assertEquals(emptyList<String>(), calls)
        advance(1_000)
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun stallDuringStartupGraceExtendsGrace() {
        monitor.onHello(42, now)
        advance(1_000)
        now += 20_000 // stall longer than the grace itself
        monitor.tick()
        assertEquals(emptyList<String>(), calls)
        repeat(12) { advance(1_000) }
        assertEquals(emptyList<String>(), calls)
        repeat(3) { advance(1_000) }
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun realFreezeAfterAStallIsStillDetected() {
        connect(42)
        advance(1_000)
        now += 10_000
        monitor.tick()
        monitor.onHeartbeat(42, now)
        repeat(4) { advance(1_000) }
        assertEquals(emptyList<String>(), calls)
        advance(1_000)
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    /**
     * Every tick arrives 3 s late (4 s apart) while the UI is truly frozen. Each late tick credits the UI
     * with 3 s, so the gap still grows 1 s per tick: killed after exactly 5 ticks.
     * The first tick after construction is never credited (there is no previous tick to measure
     * lateness against), so it is spent priming the monitor before the UI connects.
     */
    @Test fun stallRuleStillDetectsFrozenUiWhenEveryTickIsLate() {
        monitor.tick() // first tick after construction: never credited
        connect(42)
        repeat(4) {
            now += GuardMonitor.TICK_MS + 3_000
            monitor.tick()
        }
        assertEquals(emptyList<String>(), calls)
        now += GuardMonitor.TICK_MS + 3_000
        monitor.tick()
        assertEquals(listOf("kill:42", "record:FREEZE"), calls)
    }

    @Test fun helloWithTwoRecentProblemsHandsBack() {
        log.record(SafetyEvent(EventKind.CRASH, now + wallOffset - 2_000))
        log.record(SafetyEvent(EventKind.CRASH, now + wallOffset - 1_000))
        calls.clear()
        monitor.onHello(42, now)
        assertEquals(listOf("handBack:${GuardMonitor.REASON_REPEATED}"), calls)
        assertTrue("still watches the new UI", monitor.armedForTest)
    }

    @Test fun helloWithOneRecentProblemDoesNotHandBack() {
        log.record(SafetyEvent(EventKind.CRASH, now + wallOffset - 1_000))
        calls.clear()
        monitor.onHello(42, now)
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun throwingHandBackOnHelloDoesNotCrashTheGuard() {
        log.record(SafetyEvent(EventKind.CRASH, now + wallOffset - 2_000))
        log.record(SafetyEvent(EventKind.CRASH, now + wallOffset - 1_000))
        val m = GuardMonitor({ now }, {}, log, { throw IllegalStateException("pm gone") }, { now + wallOffset })
        m.onHello(42, now)
        assertTrue(m.armedForTest)
    }
}
