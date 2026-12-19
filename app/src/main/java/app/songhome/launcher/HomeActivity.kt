package app.songhome.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.safety.SafetyPolicy
import app.songhome.launcher.safety.UsbRescue
import app.songhome.launcher.safety.Verdict
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * The home screen. On every start it first decides whether it is safe to show itself:
 * alias disabled -> hand to HOME; too many recent problems -> hand back to BYD; one -> safe mode.
 * The guard binding and heartbeat are owned by [SongHomeApp], not by this activity.
 */
class HomeActivity : Activity() {
    /** True while the red banner is up; Task 7's cards use it to stay minimal. */
    var safeMode: Boolean = false
        private set

    private var banner: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = applicationContext
        // Start the verdict read first so it overlaps with the alias check below.
        val verdictTask = startVerdictRead(ctx)

        // (a) Never show Song Home while our HOME entry is disabled.
        if (!HomeSwitch.isOurHomeEnabled(this)) {
            try {
                startActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (t: Throwable) {
                // nothing more we can do
            }
            finish()
            return
        }

        // (b) The one bounded wait on the main thread: the verdict, 300 ms at most.
        val verdict = awaitVerdict(verdictTask)
        if (verdict == Verdict.HAND_BACK) {
            HomeSwitch.handBackToByd(this, "Song Home had repeated problems")
            finish()
            return
        }
        safeMode = verdict == Verdict.SAFE_MODE

        // (c) Light shell.
        setContentView(R.layout.activity_home)
        banner = findViewById<View>(R.id.safe_banner).also { b ->
            if (safeMode) {
                b.visibility = View.VISIBLE
                b.setOnClickListener { leaveSafeMode(ctx) }
            }
        }

        // (d) USB rescue scan, off the main thread.
        background {
            if (UsbRescue.scanAndHandBack(ctx, RescueScanner.factory())) {
                runOnUiThread { finish() }
            }
        }
    }

    private fun leaveSafeMode(ctx: Context) {
        safeMode = false
        banner?.visibility = View.GONE
        background { SafetyLog.forContext(ctx).clear() }
    }

    @Deprecated("Home screen: back does nothing")
    override fun onBackPressed() {
        // launcher convention: back on home does nothing
    }

    private fun startVerdictRead(ctx: Context): FutureTask<Verdict> {
        val task = FutureTask { verdictProvider(ctx) }
        Thread(task, "songhome-verdict").apply { isDaemon = true }.start()
        return task
    }

    private fun awaitVerdict(task: FutureTask<Verdict>): Verdict {
        return try {
            task.get(VERDICT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            task.cancel(true)
            Verdict.SAFE_MODE // timeout or any failure: be careful
        }
    }

    companion object {
        const val VERDICT_TIMEOUT_MS = 300L

        /** Test seams; tests must restore them. */
        @Volatile
        var verdictProvider: (Context) -> Verdict = { ctx ->
            SafetyPolicy.verdict(SafetyLog.forContext(ctx).events(), System.currentTimeMillis())
        }

        @Volatile
        var background: (() -> Unit) -> Unit = { task ->
            Thread(task, "songhome-bg").apply { isDaemon = true }.start()
        }
    }
}
