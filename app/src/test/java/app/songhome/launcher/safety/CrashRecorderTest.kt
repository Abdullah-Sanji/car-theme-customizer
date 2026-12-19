package app.songhome.launcher.safety

import android.app.Application
import android.app.NotificationManager
import android.os.StrictMode
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class CrashRecorderTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val original = Thread.getDefaultUncaughtExceptionHandler()
    private val seen = mutableListOf<String>()
    private val policy = StrictMode.getThreadPolicy()

    @Before fun setUp() {
        // The app's debug StrictMode forbids disk on this (main) thread; the test's own log reads need it.
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.LAX)
        SafetyLog.forContext(app).clear()
        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            // The previous handler must run AFTER the event is on disk.
            seen += "previous:${e.message}:events=${SafetyLog.forContext(app).events().map { it.kind }}"
        }
    }

    @After fun tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(original)
        StrictMode.setThreadPolicy(policy)
    }

    @Test fun recordsCrashThenCallsPreviousHandler() {
        CrashRecorder.install(app)
        val before = System.currentTimeMillis()
        Thread.getDefaultUncaughtExceptionHandler()!!
            .uncaughtException(Thread.currentThread(), IllegalStateException("boom"))
        assertEquals(listOf("previous:boom:events=[CRASH]"), seen)
        val ev = SafetyLog.forContext(app).events().single()
        assertEquals(EventKind.CRASH, ev.kind)
        assertTrue(ev.atMillis >= before)
    }

    @Test fun installTwiceRecordsOnce() {
        CrashRecorder.install(app)
        CrashRecorder.install(app)
        Thread.getDefaultUncaughtExceptionHandler()!!
            .uncaughtException(Thread.currentThread(), IllegalStateException("boom"))
        assertEquals(1, SafetyLog.forContext(app).events().size)
        assertEquals(1, seen.size)
    }

    /**
     * Debug builds run StrictMode penaltyDeath on the main thread; on a device the log write would then
     * be aborted (and swallowed). Robolectric only flags filesDir creation, so check the policy directly.
     */
    @Test fun diskIsAllowedWhileRecordingUnderDebugStrictMode() {
        var policyInPrevious = ""
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> policyInPrevious = StrictMode.getThreadPolicy().toString() }
        CrashRecorder.install(app)
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyDeath().build())
        Thread.getDefaultUncaughtExceptionHandler()!!
            .uncaughtException(Thread.currentThread(), IllegalStateException("boom"))
        assertEquals(StrictMode.ThreadPolicy.LAX.toString(), policyInPrevious)
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.LAX)
        assertEquals(EventKind.CRASH, SafetyLog.forContext(app).events().single().kind)
    }

    @Test fun worksWithNoPreviousHandler() {
        Thread.setDefaultUncaughtExceptionHandler(null)
        CrashRecorder.install(app)
        Thread.getDefaultUncaughtExceptionHandler()!!
            .uncaughtException(Thread.currentThread(), IllegalStateException("boom"))
        assertEquals(EventKind.CRASH, SafetyLog.forContext(app).events().single().kind)
    }

    @Test fun singleCrashDoesNotHandBack() {
        CrashRecorder.install(app)
        Thread.getDefaultUncaughtExceptionHandler()!!
            .uncaughtException(Thread.currentThread(), IllegalStateException("boom"))
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
    }

    /** I2(a): a crash loop hands back from the crash handler itself, before the process dies. */
    @Test fun secondRecentCrashHandsBackBeforePreviousHandler() {
        SafetyLog.forContext(app).record(SafetyEvent(EventKind.CRASH, System.currentTimeMillis() - 1_000))
        var enabledInPrevious: Boolean? = null
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> enabledInPrevious = HomeSwitch.isOurHomeEnabled(app) }
        CrashRecorder.install(app)
        Thread.getDefaultUncaughtExceptionHandler()!!
            .uncaughtException(Thread.currentThread(), IllegalStateException("boom"))
        assertEquals(false, enabledInPrevious)
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
        val n = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertEquals(
            "Song Home switched you back to the BYD home screen: Song Home crashed repeatedly",
            n.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString()
        )
        assertEquals(2, SafetyLog.forContext(app).events().size)
    }

    @Test fun oldCrashOutsideWindowDoesNotHandBack() {
        SafetyLog.forContext(app).record(
            SafetyEvent(EventKind.CRASH, System.currentTimeMillis() - SafetyPolicy.WINDOW_MS - 60_000)
        )
        CrashRecorder.install(app)
        Thread.getDefaultUncaughtExceptionHandler()!!
            .uncaughtException(Thread.currentThread(), IllegalStateException("boom"))
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
    }

    /** R1: a crash while already handed back (e.g. in Settings) starts no activity and posts nothing. */
    @Test fun crashLoopWithAliasAlreadyDisabledStartsNothing() {
        SafetyLog.forContext(app).record(SafetyEvent(EventKind.CRASH, System.currentTimeMillis() - 1_000))
        HomeSwitch.handBackToByd(app, "earlier")
        shadowOf(app).clearNextStartedActivities()
        app.getSystemService(NotificationManager::class.java).cancelAll()
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        CrashRecorder.install(app)
        Thread.getDefaultUncaughtExceptionHandler()!!
            .uncaughtException(Thread.currentThread(), IllegalStateException("boom"))
        assertNull(shadowOf(app).nextStartedActivity)
        assertTrue(nm.allNotifications.isEmpty())
        assertEquals(listOf("previous:boom:events=[CRASH, CRASH]"), seen)
    }
}
