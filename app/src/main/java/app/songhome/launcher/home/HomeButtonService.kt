package app.songhome.launcher.home

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import app.songhome.launcher.Background
import app.songhome.launcher.EntryActivity
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.safety.SafetyPolicy
import app.songhome.launcher.safety.Verdict
import app.songhome.launcher.settings.Prefs
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thin accessibility service (main process): learns only which window came to the front. When BYD's launcher
 * comes forward and every condition holds after a short settle, brings Song Home's Home forward once.
 * Never writes settings, never reads screen content, never touches other apps. Off = early return.
 */
class HomeButtonService : AccessibilityService() {
    private val refreshing = AtomicBoolean(false)
    private var pendingGen = HomeButtonPolicy.NO_ACTION

    private val confirm = Runnable { confirm(pendingGen) }

    public override fun onServiceConnected() {
        try {
            HomeButtonGate.connected = true
            Prefs.ensureLoading(applicationContext)
            refreshTargets()
        } catch (t: Throwable) {
            Log.w(HomeButtonGate.LOG_TAG, "connect failed", t)
        }
    }

    /** Off main: BYD's launcher packages and the keyboard package; then in memory on main. */
    private fun refreshTargets() {
        if (!refreshing.compareAndSet(false, true)) return
        val ctx = applicationContext
        Background.run(onError = { refreshing.set(false) }) {
            val found = findTargets(ctx)
            val ime = imePackage(ctx)
            Background.post {
                try {
                    HomeButtonGate.policy.targets = found
                    HomeButtonGate.policy.transient = setOfNotNull("com.android.systemui", ime)
                    HomeButtonGate.targetsAt = clock()
                } finally {
                    refreshing.set(false)
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        try {
            if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
            if (Prefs.get(this)?.homeButtonRedirect != true) return
            val now = clock()
            if (now - HomeButtonGate.targetsAt > HomeButtonPolicy.TARGETS_TTL_MS) refreshTargets()
            val gen = HomeButtonGate.policy.onWindowStateChanged(event.packageName, event.className, now)
            if (gen == HomeButtonPolicy.NO_ACTION) return
            pendingGen = gen
            Background.main.removeCallbacks(confirm)
            Background.main.postDelayed(confirm, HomeButtonPolicy.SETTLE_MS)
        } catch (t: Throwable) {
            Log.w(HomeButtonGate.LOG_TAG, "event failed", t)
        }
    }

    private fun confirm(gen: Int) {
        val ctx = applicationContext
        Background.run(onError = {}) {
            val c = conditions(ctx)
            Background.post {
                try {
                    val before = HomeButtonGate.policy.backedOff(clock())
                    if (HomeButtonGate.policy.shouldRedirect(gen, clock(), c)) {
                        redirect()
                    } else {
                        if (!before && HomeButtonGate.policy.backedOff(clock())) Log.i(HomeButtonGate.LOG_TAG, "back-off: pausing 10 min")
                        Log.i(HomeButtonGate.LOG_TAG, "skip: front=${HomeButtonGate.policy.front} conditions=${c.all}")
                    }
                } catch (t: Throwable) {
                    Log.w(HomeButtonGate.LOG_TAG, "confirm failed", t)
                }
            }
        }
    }

    private fun redirect() {
        try {
            Log.i(HomeButtonGate.LOG_TAG, "redirect from ${HomeButtonGate.policy.front}")
            starter(this, homeIntent(packageName))
        } catch (e: RuntimeException) {
            Log.w(HomeButtonGate.LOG_TAG, "start failed", e)
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        HomeButtonGate.connected = false
        Background.main.removeCallbacks(confirm)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        HomeButtonGate.connected = false
        Background.main.removeCallbacks(confirm)
        super.onDestroy()
    }

    companion object {
        fun homeIntent(pkg: String): Intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(pkg, EntryActivity.ALIAS))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

        @Volatile var conditions: (Context) -> Conditions = ::readConditions
        @Volatile var starter: (Context, Intent) -> Unit = { c, i -> c.startActivity(i) }
        @Volatile var findTargets: (Context) -> Set<HomeTarget> = OtherHomes::find
        val clock: () -> Long get() = HomeButtonGate.clock

        fun resetForTest() {
            conditions = ::readConditions
            starter = { c, i -> c.startActivity(i) }
            findTargets = OtherHomes::find
        }

        /** Background only (binder, disk). Each part is false on any failure. */
        internal fun readConditions(ctx: Context): Conditions {
            fun part(f: () -> Boolean) = try { f() } catch (t: Throwable) { false }
            return Conditions(
                featureOn = part { Prefs.get(ctx)?.homeButtonRedirect == true },
                aliasEnabled = part { HomeSwitch.isOurHomeEnabled(ctx) },
                songHomeIsDefault = part {
                    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    ctx.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
                        ?.activityInfo?.packageName == ctx.packageName
                },
                verdictNormal = part {
                    SafetyPolicy.verdict(SafetyLog.forContext(ctx).events(), System.currentTimeMillis()) == Verdict.NORMAL
                },
            )
        }

        /** Background only: the current keyboard's package (it comes to the front over any app), or null. */
        internal fun imePackage(ctx: Context): String? = try {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.let { ComponentName.unflattenFromString(it)?.packageName }
        } catch (t: Throwable) {
            null
        }
    }
}
