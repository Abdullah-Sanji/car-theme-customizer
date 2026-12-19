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

    val main: Handler = Handler(Looper.getMainLooper())

    fun run(task: () -> Unit) {
        executor.execute {
            try {
                task()
            } catch (t: Throwable) {
                android.util.Log.w("SongHome", "background task failed", t)
            }
        }
    }

    fun post(r: () -> Unit) { main.post(r) }

    fun resetForTest() { executor = pool }
}
