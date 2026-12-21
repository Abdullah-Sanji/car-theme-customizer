package app.songhome.launcher.share

import androidx.annotation.StringRes
import app.songhome.launcher.Background
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * One theme or backup job at a time, on its own thread "songhome-share". The state lives in the process, so a rotated or
 * re-opened screen finds the job still running (or its finished result) and shows it. Listeners are called on the main thread.
 */
object ShareJobs {
    /** [run] does the work off the main thread: it reports percent through its first argument and polls the second to see if the driver stopped it. */
    class Job(@StringRes val label: Int, val run: (progress: (Int) -> Unit, cancelled: () -> Boolean) -> ShareExport.Result)

    sealed class State {
        object Idle : State()
        data class Running(@StringRes val label: Int, val percent: Int) : State()
        data class Done(val result: ShareExport.Result) : State()
    }

    private val lock = Any()
    private val listeners = ArrayList<(State) -> Unit>()

    @Volatile var state: State = State.Idle
        private set

    @Volatile private var cancelFlag = false

    private val thread: Executor = Executors.newSingleThreadExecutor { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "songhome-share").apply { isDaemon = true }
    }

    /** Test seam; restored by [resetForTest]. */
    @Volatile var executor: Executor = thread

    /** Starts [job]; false (nothing started) while another job runs or its result has not been taken yet. Main thread. */
    fun start(job: Job): Boolean {
        synchronized(lock) {
            if (state !is State.Idle) return false
            cancelFlag = false
            state = State.Running(job.label, 0)
        }
        notifyListeners()
        executor.execute {
            var last = 0
            val result = try {
                job.run({ pct ->
                    val p = pct.coerceIn(0, 100)
                    if (p != last) {
                        last = p
                        synchronized(lock) { if (state is State.Running) state = State.Running(job.label, p) }
                        notifyListeners()
                    }
                }, { cancelFlag })
            } catch (t: Throwable) {
                android.util.Log.w("SongHome", "share job failed", t)
                ShareExport.Result.Failed(app.songhome.launcher.R.string.share_write_failed)
            }
            synchronized(lock) { state = State.Done(result) }
            notifyListeners()
        }
        return true
    }

    /** Asks the running job to stop at its next check; it ends as a cancelled result. */
    fun cancel() { cancelFlag = true }

    /** The screen showed the finished result: back to idle. */
    fun consume() {
        synchronized(lock) { if (state is State.Done) state = State.Idle }
        notifyListeners()
    }

    fun addListener(l: (State) -> Unit) { synchronized(lock) { listeners.add(l) } }
    fun removeListener(l: (State) -> Unit) { synchronized(lock) { listeners.remove(l) } }

    private fun notifyListeners() {
        Background.post {
            val s = state
            val copy = synchronized(lock) { ArrayList(listeners) }
            for (l in copy) l(s)
        }
    }

    internal fun resetForTest() {
        synchronized(lock) { state = State.Idle; listeners.clear() }
        cancelFlag = false
        executor = thread
    }
}
