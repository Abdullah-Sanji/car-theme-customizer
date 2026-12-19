package app.songhome.launcher.safety

import org.junit.Assert.*
import org.junit.Test

class SafetyPolicyTest {
    private val now = 10_000_000L
    private fun ev(at: Long) = SafetyEvent(EventKind.CRASH, at)

    @Test fun noEventsIsNormal() = assertEquals(Verdict.NORMAL, SafetyPolicy.verdict(emptyList(), now))
    @Test fun oneRecentEventIsSafeMode() =
        assertEquals(Verdict.SAFE_MODE, SafetyPolicy.verdict(listOf(ev(now - 1000)), now))
    @Test fun twoEventsWithinTenMinutesIsHandBack() =
        assertEquals(Verdict.HAND_BACK, SafetyPolicy.verdict(listOf(ev(now - 500_000), ev(now - 1000)), now))
    @Test fun twoEventsElevenMinutesApartIsSafeMode() =
        assertEquals(Verdict.SAFE_MODE, SafetyPolicy.verdict(listOf(ev(now - 660_000), ev(now - 1000)), now))
    @Test fun oldEventsAreNormal() =
        assertEquals(Verdict.NORMAL, SafetyPolicy.verdict(listOf(ev(now - 700_000), ev(now - 900_000)), now))
    @Test fun futureTimestampsAreIgnored() =
        assertEquals(Verdict.NORMAL, SafetyPolicy.verdict(listOf(ev(now + 3_600_000)), now))
    @Test fun windowBoundariesAreInclusive() {
        assertEquals(Verdict.HAND_BACK, SafetyPolicy.verdict(listOf(ev(now - SafetyPolicy.WINDOW_MS), ev(now)), now))
        assertEquals(Verdict.NORMAL, SafetyPolicy.verdict(listOf(ev(now - SafetyPolicy.WINDOW_MS - 1)), now))
    }
    @Test fun isFrozen() {
        assertTrue(SafetyPolicy.isFrozen(now - 5_000, now))
        assertFalse(SafetyPolicy.isFrozen(now - 4_999, now))
    }
    @Test fun isFrozenFalseWhenClockJumpsBack() = assertFalse(SafetyPolicy.isFrozen(now + 60_000, now))
}
