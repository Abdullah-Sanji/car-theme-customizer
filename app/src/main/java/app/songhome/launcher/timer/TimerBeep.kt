package app.songhome.launcher.timer

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.annotation.VisibleForTesting
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The timer's beep: three short tones on the notification stream, on its own thread ("songhome-beep") so the 300 ms gaps
 * never block the main thread. Called only by a timer card that sees its timer end while Home is in front. A call while
 * the beep is still playing is ignored.
 */
object TimerBeep {
    private val playing = AtomicBoolean(false)

    @VisibleForTesting
    var executor: Executor = Executors.newSingleThreadExecutor { r -> Thread(r, "songhome-beep").apply { isDaemon = true } }

    @VisibleForTesting
    var player: () -> Unit = ::tones

    fun play() {
        if (!playing.compareAndSet(false, true)) return
        try {
            executor.execute {
                try { player() } catch (t: Throwable) { /* no sound is better than a crash */ } finally { playing.set(false) }
            }
        } catch (t: Throwable) {
            playing.set(false)
        }
    }

    private fun tones() {
        val gen = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) } catch (e: RuntimeException) { return }
        try {
            repeat(3) { i ->
                gen.startTone(ToneGenerator.TONE_PROP_BEEP)
                if (i < 2) Thread.sleep(300)
            }
            Thread.sleep(200) // let the last tone finish before release
        } finally {
            gen.release()
        }
    }

    internal fun resetForTest() {
        playing.set(false)
        player = ::tones
    }
}
