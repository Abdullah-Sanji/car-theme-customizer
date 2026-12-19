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
    private val pid = Process.myPid()
    private val hello = GuardService.MSG_HELLO to pid
    private val beat = GuardService.MSG_HEARTBEAT to pid

    @After fun tearDown() { heartbeat.stop(); thread.quit() }

    private fun drain() = shadowOf(thread.looper).idle()
    private fun mainIdle() = shadowOf(Looper.getMainLooper()).idle()
    private fun mainFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun nothingIsSentBeforeStart() {
        mainFor(5_000)
        drain()
        assertEquals(emptyList<Pair<Int, Int>>(), received)
    }

    @Test fun startSaysHelloThenBeatsEverySecondWithPid() {
        heartbeat.start(guard.binder)
        drain()
        assertEquals("HELLO goes out at once, from the caller's thread", listOf(hello), received)
        mainIdle()
        drain()
        assertEquals(listOf(hello, beat), received)
        mainFor(3_000)
        drain()
        assertEquals(listOf(hello, beat, beat, beat, beat), received)
    }

    @Test fun startFromBackgroundThreadWorks() {
        val t = Thread { heartbeat.start(guard.binder) }.apply { start(); join() }
        assertFalse(t.isAlive)
        mainFor(1_000)
        drain()
        assertEquals(listOf(hello, beat, beat), received)
    }

    @Test fun stopHaltsBeatsWithoutAnyStopMessage() {
        heartbeat.start(guard.binder)
        mainIdle()
        heartbeat.stop()
        mainFor(5_000)
        drain()
        assertEquals(listOf(hello, beat), received)
    }

    @Test fun reconnectSaysHelloAgainAndDoesNotDoubleBeat() {
        heartbeat.start(guard.binder)
        mainIdle()
        heartbeat.start(guard.binder) // guard restarted
        mainIdle()
        mainFor(2_000)
        drain()
        assertEquals(listOf(hello, beat, hello, beat, beat, beat), received)
    }

    @Test fun stopWithoutStartIsHarmless() {
        heartbeat.stop()
        drain()
        assertEquals(emptyList<Pair<Int, Int>>(), received)
    }
}
