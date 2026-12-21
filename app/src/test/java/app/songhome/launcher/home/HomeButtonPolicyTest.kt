package app.songhome.launcher.home

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class HomeButtonPolicyTest {
    private val own = "app.songhome.launcher"
    private val byd = "com.byd.launcher"
    private val bydCls = "com.byd.launcher.Launcher"
    private val ok = Conditions(true, true, true, true)
    private lateinit var p: HomeButtonPolicy
    private val no = HomeButtonPolicy.NO_ACTION

    @Before fun setUp() {
        p = HomeButtonPolicy(own)
        p.targets = setOf(HomeTarget(byd, setOf(bydCls)))
        p.transient = setOf("com.android.systemui", "com.ime")
    }

    private fun ev(pkg: String?, cls: String?, t: Long) = p.onWindowStateChanged(pkg, cls, t)
    private fun maps(t: Long) = ev("com.google.android.apps.maps", "com.google.Main", t)
    private fun mine(t: Long) = ev(own, "$own.HomeActivity", t)
    private fun launcher(t: Long) = ev(byd, bydCls, t)

    /** Launcher arrives from maps, confirmed: a redirect is recorded at [t]+400. Returns the redirect time. */
    private fun redirectAt(t: Long): Long {
        maps(t - 10)
        val g = launcher(t)
        assertTrue("scheduled at $t", g >= 0)
        assertTrue(p.shouldRedirect(g, t + 400, ok))
        return t + 400
    }

    @Test fun launcherArrivingFromAnotherAppSchedulesRedirect() {
        maps(0)
        val g = launcher(1000)
        assertTrue(g >= 0)
        assertTrue(p.shouldRedirect(g, 1400, ok))
    }

    @Test fun redirectNeedsEveryCondition() {
        val fields = listOf(
            Conditions(false, true, true, true), Conditions(true, false, true, true),
            Conditions(true, true, false, true), Conditions(true, true, true, false),
        )
        for (c in fields) {
            setUp()
            maps(0)
            val g = launcher(1000)
            assertFalse(c.toString(), c.all)
            assertFalse(c.toString(), p.shouldRedirect(g, 1400, c))
        }
        assertTrue(ok.all)
    }

    @Test fun nonLauncherAppsNeverScheduled() {
        for (pkg in listOf("com.byd.camera", "com.android.dialer", "com.google.android.apps.maps", "com.android.systemui", own, null)) {
            assertEquals(pkg, no, ev(pkg, "x.Y", 100))
        }
    }

    @Test fun launcherOtherActivityIgnored() {
        maps(0)
        assertEquals(no, ev(byd, "com.byd.launcher.AllApps", 1000))
    }

    @Test fun aliasTargetClassMatches() {
        p.targets = setOf(HomeTarget(byd, setOf("com.byd.launcher.Alias", "com.byd.launcher.Real")))
        maps(0)
        assertTrue(ev(byd, "com.byd.launcher.Real", 1000) >= 0)
        maps(2000)
        assertTrue(ev(byd, "com.byd.launcher.Alias", 3000) >= 0)
    }

    @Test fun relaunchWhileInFrontIgnored() {
        maps(0)
        assertTrue(launcher(1000) >= 0)
        assertEquals(no, launcher(1100))
        mine(2000)
        assertTrue(launcher(3000) >= 0)
    }

    @Test fun transientWindowsDontCountAsLeaving() {
        p.noteDeliberate(0)
        assertEquals(no, launcher(1000)) // deliberate session starts
        ev("com.android.systemui", "x.Y", 2000)
        ev("com.ime", "x.Y", 2100)
        assertEquals(no, launcher(2200))
    }

    @Test fun newerEventCancelsPending() {
        maps(0)
        val g = launcher(1000)
        ev("com.byd.camera", "x.Y", 1100)
        assertFalse(p.shouldRedirect(g, 1400, ok))
    }

    @Test fun rateLimitOnePerInterval() {
        val t = redirectAt(0)
        mine(t + 4000)
        assertEquals(no, launcher(t + 4500))
        assertFalse(p.backedOff(t + 4500))
        mine(t + 4800)
        assertTrue(launcher(t + 5100) >= 0)
    }

    @Test fun launcherBackWithinFightWindowBacksOff() {
        val t = redirectAt(0)
        mine(t + 500)
        assertEquals(no, launcher(t + 1500))
        assertTrue(p.backedOff(t + 1500))
        maps(t + 10_000)
        assertEquals(no, launcher(t + 20_000))
        maps(t + 30_000)
        assertEquals(no, launcher(t + 599_000))
        maps(t + 600_000)
        assertTrue(launcher(t + 1500 + 600_000).let { it >= 0 })
        assertFalse(p.backedOff(t + 1500 + 600_000))
    }

    @Test fun burstBacksOff() {
        redirectAt(0)
        mine(500)
        redirectAt(20_000)
        mine(20_500)
        maps(39_000)
        val g = launcher(40_000)
        assertTrue(g >= 0)
        assertFalse(p.shouldRedirect(g, 40_400, ok))
        assertTrue(p.backedOff(40_400))
    }

    @Test fun deliberateOpenSuppressesUntilUserLeaves() {
        p.noteDeliberate(0)
        assertEquals(no, launcher(2000))
        assertEquals(no, launcher(2500))
        ev("com.android.systemui", "x.Y", 3000)
        assertEquals(no, launcher(60_000))
        maps(61_000)
        assertTrue(launcher(62_000) >= 0)
    }

    @Test fun deliberateNoteExpiresAfterGrace() {
        p.noteDeliberate(0)
        maps(9000)
        assertTrue(launcher(10_001) >= 0)
    }

    @Test fun otherWindowInLauncherPackageCancelsPending() {
        maps(0)
        val g = launcher(1000)
        assertEquals(no, ev(byd, "com.byd.launcher.AllApps", 1100))
        assertFalse(p.shouldRedirect(g, 1400, ok))
    }

    @Test fun exactReReportKeepsPendingAndDoesNotRetrigger() {
        maps(0)
        val g = launcher(1000)
        assertEquals(no, launcher(1100))
        assertTrue(p.shouldRedirect(g, 1400, ok))
    }

    @Test fun deliberateSessionSurvivesInLauncherWindows() {
        p.targets = setOf(HomeTarget(byd, setOf(bydCls)), HomeTarget("com.other", setOf("com.other.Home")))
        p.noteDeliberate(0)
        assertEquals(no, launcher(1000))
        assertEquals(no, ev("com.other", "com.other.Home", 2000)) // target-to-target stays deliberate
        assertEquals(no, launcher(3000))
    }

    @Test fun emptyTargetsInert() {
        p.targets = emptySet()
        maps(0)
        assertEquals(no, launcher(1000))
        assertEquals(no, ev("com.android.launcher3", "x.Y", 2000))
    }
}
