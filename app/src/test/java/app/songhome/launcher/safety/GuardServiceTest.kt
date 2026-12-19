package app.songhome.launcher.safety

import android.content.Intent
import android.os.Message
import android.os.Messenger
import org.junit.Assert.*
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
