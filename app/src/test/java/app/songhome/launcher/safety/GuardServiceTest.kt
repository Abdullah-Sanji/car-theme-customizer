package app.songhome.launcher.safety

import android.content.Intent
import android.os.Message
import android.os.Messenger
import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowProcess
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class GuardServiceTest {
    @Test fun helloAndHeartbeatReachTheMonitor() {
        val controller = Robolectric.buildService(GuardService::class.java).create()
        val service = controller.get()
        val binder = service.onBind(Intent())
        shadowOf(service.workLooper).idle()
        assertFalse("not armed before HELLO", service.monitorForTest.armedForTest)
        Messenger(binder).send(Message.obtain(null, GuardService.MSG_HELLO, 4242, 0))
        shadowOf(service.workLooper).idle()
        assertEquals(4242, service.monitorForTest.lastPidForTest)
        assertTrue(service.monitorForTest.armedForTest)
        Messenger(binder).send(Message.obtain(null, GuardService.MSG_HEARTBEAT, 4242, 0))
        shadowOf(service.workLooper).idle()
        assertTrue(service.monitorForTest.armedForTest)
        controller.destroy()
    }

    @After fun resetScanner() {
        RescueScanner.factory = { RescueScanner() }
    }

    @Test fun startScanHandsBackWhenFilePresent() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        UsbRescue.resetForTest()
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        val root = java.nio.file.Files.createTempDirectory("storage").toFile()
        try {
            File(root, "ABCD-1234").mkdirs()
            File(root, "ABCD-1234/RESTORE_BYD_HOME.txt").writeText("x")
            RescueScanner.factory = { RescueScanner(root) }
            val controller = Robolectric.buildService(GuardService::class.java).create()
            shadowOf(controller.get().workLooper).idle()
            controller.get().startupScanThread!!.join(5_000)
            assertFalse(HomeSwitch.isOurHomeEnabled(app))
            controller.destroy()
        } finally {
            root.deleteRecursively()
        }
    }

    /** I1: a USB scan that hangs forever (bad stick) must not stop the watchdog's ticks. */
    @Test fun hungStartupScanDoesNotBlindTheWatchdog() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        UsbRescue.resetForTest()
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        val release = CountDownLatch(1)
        val entered = CountDownLatch(1)
        RescueScanner.factory = {
            object : RescueScanner() {
                override fun findRescueFile(): File? {
                    entered.countDown()
                    release.await() // never returns until the test ends
                    return null
                }
            }
        }
        val controller = Robolectric.buildService(GuardService::class.java).create()
        try {
            val service = controller.get()
            assertTrue("scan started", entered.await(5, TimeUnit.SECONDS))
            assertNotSame(service.workLooper.thread, service.startupScanThread)
            val looper = shadowOf(service.workLooper)
            looper.idle()
            ShadowProcess.clearKilledProcesses()
            val binder = Messenger(service.onBind(Intent()))
            binder.send(Message.obtain(null, GuardService.MSG_HELLO, 4242, 0))
            binder.send(Message.obtain(null, GuardService.MSG_HEARTBEAT, 4242, 0))
            looper.idle()
            assertTrue(service.monitorForTest.armedForTest)
            // The UI goes silent: on-time ticks must detect the freeze after 5 s.
            looper.idleFor(Duration.ofMillis(SafetyPolicy.FREEZE_MS + GuardService.TICK_MS))
            assertFalse("freeze detected", service.monitorForTest.armedForTest)
            assertTrue("frozen UI killed", ShadowProcess.wasKilled(4242))
            assertTrue(service.startupScanThread!!.isAlive) // still hung, and it did not matter
        } finally {
            release.countDown()
            controller.destroy()
            ShadowProcess.clearKilledProcesses()
            Thread { SafetyLog.forContext(app).clear() }.apply { start(); join() }
        }
    }

    /** I2(b): crashes recorded by a UI that died early are acted on by the guard at the next HELLO. */
    @Test fun helloWithTwoRecentProblemsHandsBack() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val now = System.currentTimeMillis()
        lateinit var log: SafetyLog
        Thread {
            log = SafetyLog.forContext(app) // filesDir: off the (StrictMode) main thread
            log.record(SafetyEvent(EventKind.CRASH, now - 2_000))
            log.record(SafetyEvent(EventKind.CRASH, now - 1_000))
        }.apply { start(); join() }
        val controller = Robolectric.buildService(GuardService::class.java).create()
        try {
            val service = controller.get()
            shadowOf(service.workLooper).idle()
            assertTrue(HomeSwitch.isOurHomeEnabled(app))
            Messenger(service.onBind(Intent())).send(Message.obtain(null, GuardService.MSG_HELLO, 4242, 0))
            shadowOf(service.workLooper).idle()
            assertFalse(HomeSwitch.isOurHomeEnabled(app))
        } finally {
            controller.destroy()
            Thread { log.clear() }.apply { start(); join() }
        }
    }

    /** R1: alias already off (user is in Settings recovering): a HELLO with old trouble starts nothing. */
    @Test fun helloWithTwoRecentProblemsAndAliasAlreadyDisabledStartsNothing() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val now = System.currentTimeMillis()
        lateinit var log: SafetyLog
        Thread {
            log = SafetyLog.forContext(app)
            log.record(SafetyEvent(EventKind.FREEZE, now - 2_000))
            log.record(SafetyEvent(EventKind.FREEZE, now - 1_000))
        }.apply { start(); join() }
        HomeSwitch.handBackToByd(app, "earlier")
        shadowOf(app).clearNextStartedActivities()
        app.getSystemService(android.app.NotificationManager::class.java).cancelAll()
        val notifications = shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        val controller = Robolectric.buildService(GuardService::class.java).create()
        try {
            val service = controller.get()
            shadowOf(service.workLooper).idle()
            Messenger(service.onBind(Intent())).send(Message.obtain(null, GuardService.MSG_HELLO, 4242, 0))
            shadowOf(service.workLooper).idle()
            assertNull(shadowOf(app).nextStartedActivity)
            assertTrue(notifications.allNotifications.isEmpty())
            assertFalse(HomeSwitch.isOurHomeEnabled(app))
        } finally {
            controller.destroy()
            Thread { log.clear() }.apply { start(); join() }
        }
    }

    @Test fun unknownMessageIsIgnored() {
        val controller = Robolectric.buildService(GuardService::class.java).create()
        val service = controller.get()
        Messenger(service.onBind(Intent())).send(Message.obtain(null, 2, 4242, 0))
        shadowOf(service.workLooper).idle()
        assertFalse(service.monitorForTest.armedForTest)
        controller.destroy()
    }

    @Test fun destroyQuitsWorkThread() {
        val controller = Robolectric.buildService(GuardService::class.java).create()
        val looper = controller.get().workLooper
        controller.destroy()
        looper.thread.join(2_000)
        assertFalse(looper.thread.isAlive)
    }
}
