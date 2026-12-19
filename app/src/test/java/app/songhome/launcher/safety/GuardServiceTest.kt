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
            assertFalse(HomeSwitch.isOurHomeEnabled(app))
            controller.destroy()
        } finally {
            root.deleteRecursively()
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
