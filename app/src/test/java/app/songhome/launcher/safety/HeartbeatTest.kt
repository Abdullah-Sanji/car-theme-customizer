package app.songhome.launcher.safety

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class HeartbeatTest {
    private val received = mutableListOf<Pair<Int, Int>>()
    private val thread = HandlerThread("fake-guard").apply { start() }
    private val guard = Messenger(object : Handler(thread.looper) {
        override fun handleMessage(msg: Message) { received += msg.what to msg.arg1 }
    })
    private val heartbeat = Heartbeat(Looper.getMainLooper())

    @After fun tearDown() { heartbeat.stop(); thread.quit() }

    private fun drain() = shadowOf(thread.looper).idle()
    private fun mainFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun sendsImmediatelyThenEverySecondWithPid() {
        heartbeat.start(guard.binder)
        shadowOf(Looper.getMainLooper()).idle()
        drain()
        assertEquals(listOf(GuardService.MSG_HEARTBEAT to Process.myPid()), received)
        mainFor(3_000)
        drain()
        assertEquals(4, received.size)
        assertTrue(received.all { it == GuardService.MSG_HEARTBEAT to Process.myPid() })
    }

    @Test fun stopSendsStopAndHaltsBeats() {
        heartbeat.start(guard.binder)
        shadowOf(Looper.getMainLooper()).idle()
        heartbeat.stop()
        mainFor(5_000)
        drain()
        assertEquals(
            listOf(GuardService.MSG_HEARTBEAT to Process.myPid(), GuardService.MSG_STOP to Process.myPid()),
            received
        )
    }

    @Test fun restartWithNewBinderDoesNotDoubleBeat() {
        heartbeat.start(guard.binder)
        heartbeat.start(guard.binder)
        shadowOf(Looper.getMainLooper()).idle()
        mainFor(2_000)
        drain()
        assertEquals(3, received.size) // t=0, 1 s, 2 s: one loop only
    }

    @Test fun stopWithoutStartIsHarmless() {
        heartbeat.stop()
        drain()
        assertEquals(emptyList<Pair<Int, Int>>(), received)
    }
}
