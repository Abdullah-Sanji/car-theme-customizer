package app.songhome.launcher.home

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.IntentFilter
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.EntryActivity
import app.songhome.launcher.TestSupport
import app.songhome.launcher.safety.EventKind
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.SafetyEvent
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.settings.Prefs
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class HomeButtonServiceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val l3 = "com.android.launcher3"
    private val l3Cls = "com.android.launcher3.Launcher"
    private val targets = setOf(HomeTarget(l3, setOf(l3Cls)))
    private var now = 1_000_000L
    private val started = ArrayList<Intent>()
    private lateinit var svc: HomeButtonService

    private val allTrue = Conditions(true, true, true, true)

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        HomeButtonGate.clock = { now }
        HomeButtonService.findTargets = { targets }
        HomeButtonService.conditions = { allTrue }
        HomeButtonService.starter = { _, i -> started.add(i) }
        TestSupport.awaitPrefs(app)
        setSwitch(true)
        svc = Robolectric.setupService(HomeButtonService::class.java)
        svc.onServiceConnected() // Robolectric does not bind the service as the system would
        TestSupport.idleMain()
    }

    @After fun tearDown() {
        TestSupport.reset()
        HomeButtonService.resetForTest()
    }

    private fun setSwitch(on: Boolean) {
        Prefs.get(app)!!.homeButtonRedirect = on
    }

    private fun event(pkg: String?, cls: String?, type: Int = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
        val e = AccessibilityEvent.obtain(type)
        e.packageName = pkg
        e.className = cls
        svc.onAccessibilityEvent(e)
    }

    private fun settle() {
        now += 500
        ShadowLooper.idleMainLooper(HomeButtonPolicy.SETTLE_MS + 50, java.util.concurrent.TimeUnit.MILLISECONDS)
        TestSupport.idleMain()
    }

    private fun toLauncher() {
        event("com.waze", "com.waze.Main")
        event(l3, l3Cls)
        settle()
    }

    @Test fun redirectsWithV031HomeIntent() {
        toLauncher()
        assertEquals(1, started.size)
        val i = started.single()
        assertEquals(ComponentName("app.songhome.launcher", EntryActivity.ALIAS), i.component)
        assertEquals(Intent.ACTION_MAIN, i.action)
        assertEquals(setOf(Intent.CATEGORY_LAUNCHER), i.categories)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED != 0)
        assertEquals(HomeButtonService.homeIntent("app.songhome.launcher").toUri(0), i.toUri(0))
    }

    @Test fun inertWhenFeatureOff() {
        setSwitch(false)
        var called = false
        HomeButtonService.conditions = { called = true; allTrue }
        toLauncher()
        assertTrue(started.isEmpty())
        assertFalse(called)
    }

    @Test fun inertWhenPrefsNotLoaded() {
        Prefs.resetForTest()
        var called = false
        HomeButtonService.conditions = { called = true; allTrue }
        toLauncher()
        assertTrue(started.isEmpty())
        assertFalse(called)
    }

    @Test fun noRedirectAfterHandBack() {
        HomeButtonService.conditions = { HomeButtonService.readConditions(it) }
        HomeSwitch.handBackToByd(app, "test")
        started.clear()
        toLauncher()
        assertTrue(started.none { it.component?.className == EntryActivity.ALIAS })
        assertTrue(started.isEmpty())
    }

    /** Our manifest HomeAlias is the only HOME activity, so it resolves as the default home. */
    private fun songHomeDefault() = Unit

    @Test fun noRedirectInSafeMode() {
        HomeButtonService.conditions = { HomeButtonService.readConditions(it) }
        songHomeDefault()
        val log = SafetyLog.forContext(app)
        val t = System.currentTimeMillis()
        TestSupport.offMain { log.record(SafetyEvent(EventKind.FREEZE, t)) }
        toLauncher()
        assertTrue(started.isEmpty())
        TestSupport.offMain { log.record(SafetyEvent(EventKind.FREEZE, t)) }
        now += 100_000
        toLauncher()
        assertTrue(started.isEmpty())
    }

    @Test fun readConditionsAllTrueWhenNormalAndDefault() {
        songHomeDefault()
        var c: Conditions? = null
        TestSupport.offMain { c = HomeButtonService.readConditions(app) }
        assertEquals(Conditions(true, true, true, true), c)
    }

    @Test fun noRedirectWhenSongHomeNotDefault() {
        HomeButtonService.conditions = { HomeButtonService.readConditions(it) }
        val spm = shadowOf(app.packageManager)
        TestSupport.installApp(app, l3, l3Cls)
        spm.addIntentFilterForActivity(ComponentName(l3, l3Cls), IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT)
        })
        app.packageManager.addPreferredActivity(
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT) },
            0x100000, null, ComponentName(l3, l3Cls),
        )
        toLauncher()
        assertTrue(started.isEmpty())
    }

    @Test fun noRedirectWhileAnotherAppInFront() {
        event(l3, l3Cls)
        now += 100
        event("com.android.dialer", "com.android.dialer.Main")
        settle()
        assertTrue(started.isEmpty())
        event("com.android.dialer", "com.android.dialer.Other")
        settle()
        assertTrue(started.isEmpty())
    }

    @Test fun conditionsReadOffMainThread() {
        var off: Boolean? = null
        HomeButtonService.conditions = { off = Looper.myLooper() != Looper.getMainLooper(); allTrue }
        toLauncher()
        assertEquals(true, off)
    }

    @Test fun startFailureIsSwallowed() {
        HomeButtonService.starter = { _, i -> started.add(i); throw ActivityNotFoundException("x") }
        toLauncher()
        assertEquals(1, started.size) // the one attempt; no Settings fallback
    }

    @Test fun exceptionsNeverEscape() {
        HomeButtonService.findTargets = { throw IllegalStateException("x") }
        HomeButtonService.conditions = { throw IllegalStateException("y") }
        svc.onAccessibilityEvent(null)
        event(null, null)
        event(l3, null)
        toLauncher()
        assertTrue(started.isEmpty())
    }

    @Test fun neverWritesSafetyLog() {
        toLauncher()
        now += 6_000
        toLauncher() // second redirect
        now += 1_000
        toLauncher() // fight: back-off
        assertTrue(started.isNotEmpty())
        var events: List<SafetyEvent>? = null
        TestSupport.offMain { events = SafetyLog.forContext(app).events() }
        assertEquals(emptyList<SafetyEvent>(), events)
    }

    @Test fun nonWindowEventsIgnored() {
        event(l3, l3Cls, AccessibilityEvent.TYPE_VIEW_CLICKED)
        settle()
        assertTrue(started.isEmpty())
    }

    @Test fun connectedFlagFollowsLifecycle() {
        assertTrue(HomeButtonGate.connected)
        svc.onUnbind(Intent())
        assertFalse(HomeButtonGate.connected)
    }
}
