package app.songhome.launcher

import android.os.Handler
import android.os.Looper
import android.os.Process
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

/**
 * Off-main work for the UI (layout loading, PackageManager queries, icon decoding). Results come back
 * with [post]. Callers must check that their view/activity still wants the result when it arrives.
 */
object Background {
    private val count = AtomicInteger()

    private val pool: Executor = Executors.newFixedThreadPool(2, ThreadFactory { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "songhome-ui-bg-${count.incrementAndGet()}").apply { isDaemon = true }
    })

    /** Test seam; tests must restore it with [resetForTest]. */
    @Volatile
    var executor: Executor = pool

    private val switchPool: Executor = Executors.newSingleThreadExecutor { r ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "songhome-switch").apply { isDaemon = true }
    }

    /**
     * Home switching ("Use BYD home screen" / "Use Song Home"): its own serial thread, so the way back to BYD's
     * launcher never queues behind layout loads, icon work or wallpaper file work. Test seam; see [resetForTest].
     */
    @Volatile
    var switchExecutor: Executor = switchPool

    val main: Handler = Handler(Looper.getMainLooper())

    /** Runs [task] off the main thread; if it throws, [onError] (if any) runs on the main thread. */
    fun run(onError: ((Throwable) -> Unit)? = null, task: () -> Unit) {
        executor.execute {
            try {
                task()
            } catch (t: Throwable) {
                android.util.Log.w("SongHome", "background task failed", t)
                if (onError != null) post { onError(t) }
            }
        }
    }

    /** Like [run], on [switchExecutor]. */
    fun runSwitch(onError: ((Throwable) -> Unit)? = null, task: () -> Unit) {
        switchExecutor.execute {
            try {
                task()
            } catch (t: Throwable) {
                android.util.Log.w("SongHome", "switch task failed", t)
                if (onError != null) post { onError(t) }
            }
        }
    }

    fun post(r: () -> Unit) { main.post(r) }

    fun resetForTest() { executor = pool; switchExecutor = switchPool }
}
