package app.songhome.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageView
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.DefaultLayouts
import app.songhome.launcher.layout.GridSpec
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.safety.SafetyPolicy
import app.songhome.launcher.safety.UsbRescue
import app.songhome.launcher.safety.Verdict
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.WallpaperFiles
import app.songhome.launcher.ui.CardGridView
import app.songhome.launcher.ui.DockView
import app.songhome.launcher.ui.EditController
import app.songhome.launcher.ui.EditOverlay
import app.songhome.launcher.ui.LayoutSaves
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.cards.ClockCardView
import app.songhome.launcher.ui.cards.MusicCardView
import app.songhome.launcher.ui.cards.ShortcutsCardView
import java.io.File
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

    /** Prefs state this instance was built with; a change (Settings) recreates the activity in onResume. */
    private var appliedVersion = 0
    private var appliedAccent = Palette.accent
    private var shownWallpaper: String? = null
    private var packageReceiver: BroadcastReceiver? = null
    private val listeners = ArrayList<(StartupState) -> Unit>()

    /** Edit mode for this instance; null until the home views exist. */
    var editController: EditController? = null
        private set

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

        appliedVersion = Prefs.version
        appliedAccent = Palette.accent
        setUpHome(ctx)
        Prefs.whenLoaded(ctx) { onPrefsLoaded(ctx) }

        val cached = cachedDecision
        if (cached != null) applyDecision(cached) else requestVerdict(ctx)

        background {
            if (UsbRescue.scanAndHandBack(ctx, RescueScanner.factory())) {
                post { alive()?.finish() }
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        editController?.onNewIntent() // HOME while already home
    }

    override fun onResume() {
        super.onResume()
        // Accent or wallpaper changed in Settings: rebuild with the new look.
        if (Prefs.version != appliedVersion && !isFinishing) {
            recreate()
            return
        }
        editController?.onResume()
    }

    override fun onStop() {
        editController?.onStop()
        super.onStop()
    }

    @Deprecated("Activity result API (androidx.activity) is not on the classpath")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (editController?.onActivityResult(requestCode, resultCode, data) != true) {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    override fun onDestroy() {
        editController?.onDestroy()
        packageReceiver?.let { try { unregisterReceiver(it) } catch (e: IllegalArgumentException) { } }
        packageReceiver = null
        listeners.clear()
        if (current.get() === this) current = WeakReference(null)
        super.onDestroy()
    }

    @Deprecated("Home screen: back only leaves edit mode")
    override fun onBackPressed() {
        // launcher convention: back on home does nothing (except leave edit mode)
        editController?.onBackPressed()
    }

    /** The orientation this instance was created for (rotation recreates the activity). */
    val orientation: Orientation
        get() = if (resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) Orientation.PORTRAIT
        else Orientation.LANDSCAPE

    /**
     * Cards and dock show without waiting for the startup verdict (they are light). The layout file is
     * read off the main thread; the grid stays empty for those few ms. A layout committed earlier in this
     * process wins over the file (its write may still be queued).
     */
    private fun setUpHome(ctx: Context) {
        val grid = findViewById<CardGridView>(R.id.card_area)
        val dock = findViewById<DockView>(R.id.dock)
        val o = orientation
        grid.grid = GridSpec.forOrientation(o)
        val edit = EditController(this, grid, findViewById<EditOverlay>(R.id.edit_overlay), dock, o, ::createCard)
        editController = edit
        Background.run {
            val layout = LayoutSaves.latest(o)
                ?: try { layoutLoader(ctx, o) } catch (t: Throwable) { DefaultLayouts.forOrientation(o) }
            Background.post {
                if (isFinishing || isDestroyed) return@post
                edit.bind(layout)
            }
        }
        registerPackageReceiver(grid, dock)
    }

    /**
     * Prefs are loaded (they load off the main thread at app start): rebuild if the accent they held was
     * not yet in the palette when this instance was built, show the wallpaper, and run first-time setup.
     */
    private fun onPrefsLoaded(ctx: Context) {
        if (isFinishing || isDestroyed) return
        val prefs = Prefs.get(ctx) ?: return
        if (Palette.accent != appliedAccent) {
            recreate()
            return
        }
        wantedWallpaper = prefs.wallpaperPath
        updateWallpaper()
        if (!prefs.firstRunDone) {
            // Marked done here, not only in Settings, so a rotation before Settings shows cannot open it twice.
            prefs.firstRunDone = true
            try {
                startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_FIRST_RUN, true))
            } catch (t: Throwable) {
                android.util.Log.w("SongHome", "cannot open first-run settings", t)
            }
        }
    }

    private var wantedWallpaper: String? = null

    /** Wallpaper only once the startup decision is NORMAL: never in safe mode, nothing extra while pending. */
    private fun updateWallpaper() {
        when (startupState) {
            StartupState.NORMAL -> showWallpaper(wantedWallpaper)
            StartupState.SAFE_MODE -> showWallpaper(null)
            StartupState.PENDING -> {}
        }
    }

    /** Decodes off the main thread (capped, see [WallpaperFiles.plan]); any failure leaves the plain background. */
    private fun showWallpaper(path: String?) {
        val view = findViewById<ImageView>(R.id.wallpaper) ?: return
        if (path == null) {
            view.visibility = View.GONE
            shownWallpaper = null
            return
        }
        if (path == shownWallpaper) return
        shownWallpaper = path
        val dm = resources.displayMetrics
        Background.run {
            val bmp = WallpaperFiles.decode(path, dm.widthPixels, dm.heightPixels)
            Background.post {
                if (isFinishing || isDestroyed || shownWallpaper != path || safeMode) return@post
                if (bmp == null) {
                    view.visibility = View.GONE
                } else {
                    view.setImageBitmap(bmp)
                    view.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun createCard(card: Card): View = when (card.type) {
        CardType.CLOCK -> ClockCardView(this)
        CardType.MUSIC -> MusicCardView(this)
        CardType.SHORTCUTS -> ShortcutsCardView(this, card.apps)
    }

    /** Install/uninstall/update: re-resolve the dock and shortcut cards so a removed app's tile disappears. */
    // Export flags don't exist on API 29; package broadcasts come from the system.
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerPackageReceiver(grid: CardGridView, dock: DockView) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                AppCatalog.get(c).invalidate(i.data?.schemeSpecificPart)
                dock.refresh()
                for (k in 0 until grid.childCount) (grid.getChildAt(k) as? ShortcutsCardView)?.refresh()
            }
        }
        registerReceiver(r, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        })
        packageReceiver = r
    }

    private fun applyDecision(state: StartupState) {
        if (startupState == state) return
        startupState = state
        banner?.visibility = if (state == StartupState.SAFE_MODE) View.VISIBLE else View.GONE
        updateWallpaper()
        val pending = ArrayList(listeners)
        listeners.clear()
        pending.forEach { it(state) }
    }

    private fun onBannerTap(ctx: Context) {
        cachedDecision = StartupState.NORMAL
        startupState = StartupState.NORMAL
        banner?.visibility = View.GONE
        updateWallpaper()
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

        /** Reads the saved layout; runs on a background thread. Test seam. */
        @Volatile
        var layoutLoader: (Context, Orientation) -> HomeLayout = { ctx, o ->
            LayoutStore(File(ctx.filesDir, "layouts")).load(o)
        }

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
