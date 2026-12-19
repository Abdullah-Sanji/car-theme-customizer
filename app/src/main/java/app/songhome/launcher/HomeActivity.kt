package app.songhome.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.safety.SafetyPolicy
import app.songhome.launcher.safety.UsbRescue
import app.songhome.launcher.safety.Verdict
import java.lang.ref.WeakReference

enum class StartupState { PENDING, NORMAL, SAFE_MODE }

/**
 * The home screen. It never blocks the main thread: the shell shows at once in [StartupState.PENDING]
 * and the safety verdict and USB rescue scan arrive later from a background thread. Results are applied
 * to whichever HomeActivity is current at that moment (rotation can replace the instance meanwhile).
 * The guard binding and heartbeat are owned by [SongHomeApp], not by this activity.
 */
class HomeActivity : Activity() {
    var startupState: StartupState = StartupState.PENDING
        private set

    /** True while the red banner is up. */
    val safeMode: Boolean get() = startupState == StartupState.SAFE_MODE

    private var banner: View? = null
    private val listeners = ArrayList<(StartupState) -> Unit>()

    /** Calls [listener] once when the startup state is decided; immediately if it already is. */
    fun onStartupDecided(listener: (StartupState) -> Unit) {
        if (startupState != StartupState.PENDING) listener(startupState) else listeners.add(listener)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        val ctx = applicationContext

        // Never show Song Home while our HOME entry is disabled.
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

        setContentView(R.layout.activity_home)
        banner = findViewById(R.id.safe_banner)
        banner?.setOnClickListener { onBannerTap(ctx) }

        val cached = cachedDecision
        if (cached != null) applyDecision(cached) else requestVerdict(ctx)

        background {
            if (UsbRescue.scanAndHandBack(ctx, RescueScanner.factory())) {
                post { alive()?.finish() }
            }
        }
    }

    override fun onDestroy() {
        listeners.clear()
        if (current.get() === this) current = WeakReference(null)
        super.onDestroy()
    }

    @Deprecated("Home screen: back does nothing")
    override fun onBackPressed() {
        // launcher convention: back on home does nothing
    }

    private fun applyDecision(state: StartupState) {
        if (startupState == state) return
        startupState = state
        banner?.visibility = if (state == StartupState.SAFE_MODE) View.VISIBLE else View.GONE
        val pending = ArrayList(listeners)
        listeners.clear()
        pending.forEach { it(state) }
    }

    private fun onBannerTap(ctx: Context) {
        cachedDecision = StartupState.NORMAL
        startupState = StartupState.NORMAL
        banner?.visibility = View.GONE
        background {
            val verdict = try { verdictProvider(ctx) } catch (t: Throwable) { Verdict.NORMAL }
            if (verdict == Verdict.HAND_BACK) {
                // Another problem arrived while the banner was up: keep the log, hand back.
                cachedDecision = null
                HomeSwitch.handBackToByd(ctx, "Song Home had repeated problems")
                post { alive()?.finish() }
            } else {
                SafetyLog.forContext(ctx).clear()
            }
        }
    }

    companion object {
        /** Per-process decision, so a recreate (rotation) does not recompute. */
        @Volatile
        var cachedDecision: StartupState? = null

        private var current: WeakReference<HomeActivity> = WeakReference(null)
        private var inFlight = false
        private val mainHandler = Handler(Looper.getMainLooper())

        /** Test seams; tests must restore them. */
        @Volatile
        var verdictProvider: (Context) -> Verdict = { ctx ->
            SafetyPolicy.verdict(SafetyLog.forContext(ctx).events(), System.currentTimeMillis())
        }

        @Volatile
        var background: (() -> Unit) -> Unit = { task ->
            Thread(task, "songhome-bg").apply { isDaemon = true }.start()
        }

        internal fun resetForTest() {
            cachedDecision = null
            current = WeakReference(null)
            inFlight = false
        }

        private fun post(r: () -> Unit) { mainHandler.post(r) }

        /** The current instance, unless it is gone or going. Main thread only. */
        private fun alive(): HomeActivity? =
            current.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

        /** At most one verdict computation per process; its result goes to the then-current instance. */
        private fun requestVerdict(ctx: Context) {
            if (inFlight) return // main thread only
            inFlight = true
            background {
                val v = try { verdictProvider(ctx) } catch (t: Throwable) { Verdict.SAFE_MODE }
                if (v == Verdict.HAND_BACK) HomeSwitch.handBackToByd(ctx, "Song Home had repeated problems")
                post {
                    inFlight = false
                    deliver(v)
                }
            }
        }

        private fun deliver(v: Verdict) {
            when (v) {
                Verdict.HAND_BACK -> alive()?.finish() // already handed back off the main thread
                Verdict.SAFE_MODE -> {
                    cachedDecision = StartupState.SAFE_MODE
                    alive()?.applyDecision(StartupState.SAFE_MODE)
                }
                Verdict.NORMAL -> {
                    cachedDecision = StartupState.NORMAL
                    alive()?.applyDecision(StartupState.NORMAL)
                }
            }
        }
    }
}
