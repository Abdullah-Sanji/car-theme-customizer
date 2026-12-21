package app.songhome.launcher

import app.songhome.launcher.ui.applyLanguageDirection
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
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.IconPacks
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.DefaultLayouts
import app.songhome.launcher.layout.GridSpec
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.PageRef
import app.songhome.launcher.layout.PageSet
import app.songhome.launcher.layout.PageStore
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.look.DayNight
import app.songhome.launcher.safety.EventKind
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.safety.SafetyPolicy
import app.songhome.launcher.safety.Verdict
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.WallpaperFiles
import app.songhome.launcher.apps.AppLauncher
import app.songhome.launcher.settings.Valet
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.roundRect
import android.widget.TextView
import app.songhome.launcher.ui.AppDrawerActivity
import app.songhome.launcher.ui.CardGridView
import app.songhome.launcher.ui.HomeGestures
import app.songhome.launcher.ui.DockView
import app.songhome.launcher.ui.EditController
import app.songhome.launcher.ui.HomePager
import app.songhome.launcher.ui.IdleClock
import app.songhome.launcher.ui.PageDots
import app.songhome.launcher.ui.EditOverlay
import app.songhome.launcher.ui.LayoutSaves
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.cards.CardView
import app.songhome.launcher.ui.VideoBackgroundView
import app.songhome.launcher.ui.HomeBackground
import app.songhome.launcher.ui.scenes.SceneView
import app.songhome.launcher.settings.BackgroundChoice
import app.songhome.launcher.settings.BackgroundResolver
import app.songhome.launcher.ui.cards.ClockCardView
import app.songhome.launcher.ui.cards.ClockFace
import app.songhome.launcher.ui.cards.HijriSetting
import app.songhome.launcher.ui.cards.MusicCardView
import app.songhome.launcher.ui.cards.ShortcutsCardView
import java.io.File
import java.lang.ref.WeakReference

enum class StartupState { PENDING, NORMAL, SAFE_MODE }

/**
 * The home screen. It never blocks the main thread: the shell shows at once in [StartupState.PENDING]
 * and the safety verdict arrives later from a background thread. Results are applied to whichever
 * HomeActivity is current at that moment (rotation can replace the instance meanwhile).
 * The guard binding and heartbeat are owned by [SongHomeApp], not by this activity; the USB rescue scan
 * belongs to the guard (start-up scan) and its manifest receiver. Whenever our HOME entry turns out to be
 * disabled (start, resume, our own package changed, hand-back verdict) this activity leaves at once.
 */
class HomeActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))

    var startupState: StartupState = StartupState.PENDING
        private set

    /** True while the red banner is up. */
    val safeMode: Boolean get() = startupState == StartupState.SAFE_MODE

    private var banner: View? = null
    /** Null when this instance left without showing (HOME entry disabled). */
    private var videoView: VideoBackgroundView? = null
    private var homeBackground: HomeBackground? = null
    /** Between onStart and onStop: scenes run only then. */
    private var onScreen = false

    /** Prefs state this instance was built with; a change (Settings) recreates the activity in onResume. */
    private var appliedVersion = 0
    private var appliedAccent = Palette.accent
    private var appliedCardAlpha = Palette.cardAlpha
    private var appliedStyle = Style.signature()
    private var shownWallpaper: String? = null
    private var packageReceiver: BroadcastReceiver? = null
    private var timeReceiver: BroadcastReceiver? = null

    /** Day or night as this instance was built (always DAY while "change look at sunset" is off). */
    private var appliedPhase = DayNight.Phase.DAY
    private var resumed = false
    private val phaseCheck = Runnable { checkPhase() }

    /** True while the sunrise/sunset check is scheduled (only while resumed with day/night on). */
    internal var phaseTimerArmed = false
        private set
    private val listeners = ArrayList<(StartupState) -> Unit>()

    /** Edit mode for this instance; null until the home views exist. */
    var editController: EditController? = null
        private set

    /** The dim idle clock (Settings → Personal); null until the home views exist. */
    private var idle: IdleClock? = null

    /** The idle clock is up (tests). */
    internal val idleShowing: Boolean get() = idle?.showing == true

    /** Home is the screen in front (between onResume and onPause): the only time a timer may flash or beep. */
    internal val isForeground: Boolean get() = resumed

    private val timers = app.songhome.launcher.timer.Timers { Prefs.get(applicationContext) }

    /** Widget listening and widget cards' startup state; null until the home views exist. */
    private var homeWidgets: app.songhome.launcher.widgets.HomeWidgets? = null

    /** Calls [listener] once when the startup state is decided; immediately if it already is. */
    fun onStartupDecided(listener: (StartupState) -> Unit) {
        if (startupState != StartupState.PENDING) listener(startupState) else listeners.add(listener)
    }

    private class GateReg(val onAllowed: () -> Unit, val onDenied: () -> Unit) {
        var timeout: Runnable? = null
        var denied = false
    }

    private val gateRegs = ArrayList<GateReg>()
    private var stopped = false

    private fun gateUsable() = !stopped && !isFinishing && !isDestroyed

    /**
     * Heavy-feature gate (video wallpaper): NORMAL -> [onAllowed] now; SAFE_MODE -> [onDenied] now;
     * PENDING -> wait up to [HEAVY_GATE_TIMEOUT_MS], then [onDenied]. A denied registration gets [onAllowed]
     * once if NORMAL arrives later (late verdict, banner tap). Register while started; registrations are
     * dropped in onStop/onDestroy. Callbacks run on the main thread only, never on a stopped or finishing instance.
     */
    fun whenHeavyFeaturesAllowed(onAllowed: () -> Unit, onDenied: () -> Unit): Any? =
        registerGate(onAllowed, onDenied)

    /** Cancels a registration [whenHeavyFeaturesAllowed] returned (null and finished ones are ignored). */
    fun cancelHeavyFeatureGate(registration: Any?) {
        (registration as? GateReg)?.let { cancelGate(it) }
    }

    /** As [whenHeavyFeaturesAllowed]; returns the registration still outstanding, if any, so it can be cancelled. */
    private fun registerGate(onAllowed: () -> Unit, onDenied: () -> Unit): GateReg? {
        if (!gateUsable()) return null
        return when (startupState) {
            StartupState.NORMAL -> { onAllowed(); null }
            StartupState.SAFE_MODE -> {
                val reg = GateReg(onAllowed, onDenied).also { it.denied = true }
                gateRegs.add(reg)
                onDenied()
                reg
            }
            StartupState.PENDING -> {
                val reg = GateReg(onAllowed, onDenied)
                val t = Runnable {
                    reg.timeout = null
                    if (reg in gateRegs && !reg.denied && gateUsable()) {
                        reg.denied = true
                        reg.onDenied()
                    }
                }
                reg.timeout = t
                gateRegs.add(reg)
                gateHandler.postDelayed(t, HEAVY_GATE_TIMEOUT_MS)
                reg
            }
        }
    }

    private fun cancelGate(reg: GateReg) {
        reg.timeout?.let { gateHandler.removeCallbacks(it) }
        reg.timeout = null
        gateRegs.remove(reg)
    }

    private fun clearGate() {
        for (r in gateRegs) r.timeout?.let { gateHandler.removeCallbacks(it) }
        gateRegs.clear()
    }

    /** The startup state changed to [state]; settle registrations still waiting or denied. */
    private fun gateStateChanged(state: StartupState) {
        if (gateRegs.isEmpty() || !gateUsable()) return
        val regs = ArrayList(gateRegs)
        when (state) {
            StartupState.NORMAL -> {
                gateRegs.clear()
                for (r in regs) {
                    r.timeout?.let { gateHandler.removeCallbacks(it) }
                    r.timeout = null
                    if (gateUsable()) r.onAllowed()
                }
            }
            StartupState.SAFE_MODE -> for (r in regs) {
                r.timeout?.let { gateHandler.removeCallbacks(it) }
                r.timeout = null
                if (!r.denied && r in gateRegs && gateUsable()) {
                    r.denied = true
                    r.onDenied()
                }
            }
            StartupState.PENDING -> {}
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        val ctx = applicationContext

        // Never show Song Home while our HOME entry is disabled.
        if (!HomeSwitch.isOurHomeEnabled(this)) {
            leaveHome()
            return
        }

        // PIN recovery: `pm enable …/.PinReset` from Remote ADB Shell clears the lock (off the main thread).
        Background.run { app.songhome.launcher.settings.Lock.checkResetBlocking(ctx) }

        setContentView(R.layout.activity_home)

        applyLanguageDirection()
        banner = findViewById(R.id.safe_banner)
        videoView = findViewById(R.id.video_wallpaper)
        homeBackground = findViewById<SceneView>(R.id.scene_wallpaper)?.let {
            HomeBackground(this, it, findViewById(R.id.wallpaper), findViewById(R.id.wallpaper_next))
        }
        banner?.setOnClickListener { onBannerTap(ctx) }

        // The accent of this moment (the night accent after sunset), before the views take their colours from it.
        val loaded = Prefs.get(ctx)
        if (loaded != null) Palette.accent = loaded.effectiveAccent(clock())
        appliedPhase = phaseNow(loaded)
        appliedVersion = Prefs.version
        appliedAccent = Palette.accent
        appliedCardAlpha = Palette.cardAlpha
        appliedStyle = Style.signature()
        idle = IdleClock(
            findViewById(R.id.idle_clock),
            listOfNotNull(findViewById<View>(R.id.home_pager), findViewById<View>(R.id.dock)),
            { Prefs.get(ctx)?.idleMinutes ?: 0 },
            ::canArmIdle,
            SystemClock::uptimeMillis,
        ).also { it.wall = { clock() } }
        setUpHome(ctx, savedInstanceState?.getInt(KEY_PAGE, 0) ?: 0)
        findViewById<TextView>(R.id.valet_badge)?.setOnClickListener {
            AppLauncher.start(this, Intent(this, app.songhome.launcher.settings.PersonalActivity::class.java))
        }
        updateValetBadge()
        Prefs.whenLoaded(ctx) { onPrefsLoaded(ctx) }

        val cached = cachedDecision
        if (cached != null) applyDecision(cached) else requestVerdict(ctx)
    }

    /** Sends HOME (which now resolves to BYD's launcher) and finishes. Never throws. */
    private fun leaveHome() {
        if (isFinishing) return
        try {
            startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (t: Throwable) {
            // nothing more we can do; finishing still lets the system pick the next HOME
        }
        finish()
    }

    private fun dimLayer(): View? = findViewById(R.id.dim_layer)

    /** The double-tap dim layer is showing. */
    fun dimShown(): Boolean = dimLayer()?.visibility == View.VISIBLE

    private fun showDim() {
        val d = dimLayer() ?: return
        d.alpha = DIM_ALPHA
        d.setOnClickListener { hideDim() }
        d.visibility = View.VISIBLE
    }

    private fun hideDim() {
        dimLayer()?.visibility = View.GONE
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        hideDim()
        idle?.wake() // HOME wakes the idle clock like a touch
        editController?.onNewIntent() // HOME while already home
        findViewById<HomePager>(R.id.home_pager)?.goTo(0, true) // HOME always lands on page 1
    }

    override fun onResume() {
        super.onResume()
        // Accent or wallpaper changed in Settings: rebuild with the new look.
        if (Prefs.version != appliedVersion && !isFinishing) {
            recreate()
            return
        }
        resumed = true
        idle?.arm()
        if (checkPhase()) return // sunrise or sunset passed while we were away: rebuilding (after edit mode, if editing)
        val ctx = applicationContext
        // The safety log was cleared (Settings) while this instance showed the banner: decide again.
        if (cachedDecision == null && startupState == StartupState.SAFE_MODE) requestVerdict(ctx)
        // Handed back while we were in the background (guard, USB, Settings): don't stay on screen.
        checkStillHome(ctx)
        editController?.onResume()
        if (app.songhome.launcher.apps.Folders.version != foldersSeen) { // a folder changed in the app list
            foldersSeen = app.songhome.launcher.apps.Folders.version
            findViewById<DockView>(R.id.dock)?.refresh()
            for (grid in allGrids()) for (k in 0 until grid.childCount) refreshAppCards(grid.getChildAt(k))
        }
    }

    private var foldersSeen = app.songhome.launcher.apps.Folders.version

    override fun onPause() {
        resumed = false
        idle?.disarm()
        disarmPhaseTimer()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        stopped = false
        onScreen = true
        registerTimeReceiver()
        updateScene()
        considerVideo()
        homeWidgets?.onStart()
    }

    override fun onStop() {
        stopped = true
        idle?.disarm()
        hideDim()
        app.songhome.launcher.ui.FolderPanel.dismissAll()
        unregisterTimeReceiver()
        clearGate()
        onScreen = false
        homeBackground?.onStop()
        stopVideo()
        editController?.onStop()
        homeWidgets?.onStop()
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
        // The shared widget host keeps every view it created: forget this instance's (a newer instance, if one
        // already exists, keeps its own). Config changes destroy before the next instance creates its views.
        if (homeWidgets != null && (current.get() === this || current.get() == null)) {
            app.songhome.launcher.widgets.Widgets.backend?.clearViews()
        }
        packageReceiver?.let { try { unregisterReceiver(it) } catch (e: IllegalArgumentException) { } }
        packageReceiver = null
        unregisterTimeReceiver()
        disarmPhaseTimer()
        idle?.disarm()
        listeners.clear()
        stopped = true
        clearGate()
        onScreen = false
        homeBackground?.onStop()
        stopVideo()
        if (current.get() === this) current = WeakReference(null)
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) idle?.arm() else idle?.disarm()
    }

    /** Only while Home is resumed, focused, not editing and nothing of ours is open on top, and the clock is on. */
    private fun canArmIdle(): Boolean =
        resumed && !isFinishing && !isDestroyed && hasWindowFocus() && editController?.isBusy() != true &&
            !app.songhome.launcher.ui.FolderPanel.isOpen() && (Prefs.get(applicationContext)?.idleMinutes ?: 0) > 0

    /**
     * Every touch restarts the idle time; one that arrives while the idle clock is up (and the rest of that gesture) only
     * wakes it and goes no further.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val c = idle
        if (c != null) {
            c.poke()
            if (c.consume(ev)) return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val c = idle
        if (c != null) {
            c.poke()
            if (c.showing) { c.wake(); return true }
        }
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Home screen: back only leaves edit mode")
    override fun onBackPressed() {
        // launcher convention: back on home does nothing (except leave edit mode, or undo the dim)
        if (dimShown()) { hideDim(); return }
        editController?.onBackPressed()
    }

    /** The orientation this instance was created for (rotation recreates the activity). */
    val orientation: Orientation
        get() = if (resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) Orientation.PORTRAIT
        else Orientation.LANDSCAPE

    /** Page 1 and the extra pages as loaded at start-up (only page 1 is shown until the pager arrives). */
    internal var pageSet: PageSet? = null
        private set

    /**
     * Cards and dock show without waiting for the startup verdict (they are light). The layout file is
     * read off the main thread; the grid stays empty for those few ms. A layout committed earlier in this
     * process wins over the file (its write may still be queued).
     */
    private fun setUpHome(ctx: Context, startPage: Int) {
        val pager = findViewById<HomePager>(R.id.home_pager)
        val dots = findViewById<PageDots>(R.id.page_dots)
        val dock = findViewById<DockView>(R.id.dock)
        val o = orientation
        pager.grids[0].grid = GridSpec.forOrientation(o)
        val edit = EditController(this, pager, findViewById<EditOverlay>(R.id.edit_overlay), dock, o, ::createCard)
        editController = edit
        edit.onExit = { checkPhase(); idle?.arm() }
        edit.onEnter = { hideDim(); idle?.disarm() }
        edit.isLocked = { app.songhome.launcher.settings.Lock.isLocked(ctx) }
        edit.hideCard = { app.songhome.launcher.settings.Valet.hidesCard(ctx, it) }
        edit.quickOptionsEnabled = { Prefs.get(ctx)?.cardQuickOptions == true }
        // Opt-in gestures, chained after the edit long-press on every grid (see EditController.newGrid).
        val gestures = HomeGestures(
            this, pager, { Prefs.get(ctx) }, { edit.editing || edit.quickMenu != null },
            onSwipeUp = { AppLauncher.start(this, Intent(this, AppDrawerActivity::class.java)) },
            onDim = { showDim() },
        )
        edit.extraTouch = gestures
        edit.onPagesChanged = { dots.set(pager.grids.size, pager.currentPage) }
        dots.onDot = { edit.goToPage(it) }
        // A page swipe never starts on a widget: those views keep every touch of their gesture.
        pager.blockSwipeAt = { x, y ->
            val g = pager.grids.getOrNull(pager.currentPage)
            g != null && (0 until g.childCount).any {
                val v = g.getChildAt(it)
                v is app.songhome.launcher.ui.cards.WidgetCardView && x >= v.left && x < v.right && y >= v.top && y < v.bottom
            }
        }
        homeWidgets = app.songhome.launcher.widgets.HomeWidgets(this, pager) { app.songhome.launcher.widgets.Widgets.get(this) }
        Background.run {
            val layout = LayoutSaves.latest(o)
                ?: try { layoutLoader(ctx, o) } catch (t: Throwable) { DefaultLayouts.forOrientation(o) }
            val extras = try { pageLoader(ctx, o) } catch (t: Throwable) { PageSet(emptyList(), false) }
            // What this process committed wins over the files (their writes may still be queued).
            val listed = LayoutSaves.latestPages(o)
            val onDisk = extras.pages.associate { it.id to it.layout }
            val pages = (listed ?: extras.pages.map { it.id }).map { id ->
                PageRef(id, LayoutSaves.latest(o, id) ?: onDisk[id] ?: HomeLayout(emptyList(), emptyList()))
            }
            Background.post {
                if (isFinishing || isDestroyed) return@post
                pageSet = PageSet(listOf(PageRef(PageStore.MAIN, layout)) + pages, extras.manifestOk || listed != null)
                edit.bindPages(pageSet!!, startPage)
            }
        }
        registerPackageReceiver(dock)
        Prefs.get(ctx)?.let { applyDockPrefs(it) } // not loaded yet: defaults now, applied again in onPrefsLoaded
    }

    private fun updateValetBadge() {
        val badge = findViewById<TextView>(R.id.valet_badge) ?: return
        if (Valet.active(this)) {
            badge.text = getString(R.string.valet_badge)
            badge.background = roundRect(Palette.accent, dp(24f))
            badge.visibility = View.VISIBLE
        } else badge.visibility = View.GONE
    }

    /** The "Valet" badge is showing (tests). */
    fun valetBadgeShown(): Boolean = findViewById<View>(R.id.valet_badge)?.visibility == View.VISIBLE

    /** Dock slot count, labels and the portrait side dock (the dock and frame re-lay themselves out). */
    private fun applyDockPrefs(prefs: Prefs) {
        val dock = findViewById<DockView>(R.id.dock) ?: return
        val frame = findViewById<app.songhome.launcher.ui.HomeFrame>(R.id.home_frame) ?: return
        val left = orientation == Orientation.PORTRAIT && prefs.dockPortraitPosition == Prefs.DOCK_LEFT
        dock.maxApps = prefs.dockSlots
        dock.showLabels = prefs.dockLabels
        dock.vertical = left
        frame.dockLeft = left
    }

    /** Every home page's grid (page 1 first). */
    private fun allGrids(): List<CardGridView> = findViewById<HomePager>(R.id.home_pager)?.grids.orEmpty()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        findViewById<HomePager>(R.id.home_pager)?.let { outState.putInt(KEY_PAGE, it.currentPage) }
    }

    /**
     * Prefs are loaded (they load off the main thread at app start): rebuild if the accent they held was
     * not yet in the palette when this instance was built, show the wallpaper, and run first-time setup.
     */
    private fun onPrefsLoaded(ctx: Context) {
        if (isFinishing || isDestroyed) return
        val prefs = Prefs.get(ctx) ?: return
        applyDockPrefs(prefs)
        if (prefs.valetOn) { // the cards may have been built before the prefs were known
            editController?.rebindForValet()
            findViewById<DockView>(R.id.dock)?.refresh()
        }
        updateValetBadge()
        idle?.arm()
        val hijri = HijriSetting(prefs.showHijri, prefs.hijriAdjust)
        for (grid in allGrids()) for (i in 0 until grid.childCount) (grid.getChildAt(i) as? ClockCardView)?.setHijri(hijri)
        for (grid in allGrids()) for (i in 0 until grid.childCount) when (val v = grid.getChildAt(i)) { // prefs finished loading after the cards were built
            is app.songhome.launcher.ui.cards.GreetingCardView -> v.configure(prefs.greetingName, prefs.greetingLine)
            is app.songhome.launcher.ui.cards.QuoteCardView -> v.setSet(prefs.quoteSet)
            is app.songhome.launcher.ui.cards.TimerCardView -> v.refresh()
        }
        // Also a version change while the prefs loaded (a theme or restore that a crash interrupted was finished or undone).
        if (Palette.accent != appliedAccent || Palette.cardAlpha != appliedCardAlpha || Style.signature() != appliedStyle || Prefs.version != appliedVersion) {
            recreate()
            return
        }
        if (!safeMode) IconPacks.ensureLoaded(ctx, prefs.iconPack) { if (!isFinishing && !isDestroyed) refreshIcons() }
        // What to show behind the cards is worked out off the main thread (it looks at files); the result arrives in
        // [applyChoice], which shows the picture, runs a scene or the slideshow, and asks for the video.
        updateScene()
        checkPhase()
        considerVideo()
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
    private var choice: BackgroundChoice? = null
    private var bgToken = 0

    /**
     * Works out what to show behind the cards (night picture, slideshow, scene, picture, video or plain) off the main
     * thread, since it looks at files, then applies it. Only the newest request is applied.
     */
    private fun updateScene() {
        val prefs = Prefs.get(applicationContext) ?: return
        val token = ++bgToken
        val safe = safeMode
        val now = clock()
        val dir = File(applicationInfo.dataDir, "files")
        Background.run {
            val c = BackgroundResolver.resolve(prefs, now, safe, dir)
            Background.post { if (!isFinishing && !isDestroyed && token == bgToken) applyChoice(c) }
        }
    }

    private fun applyChoice(c: BackgroundChoice) {
        choice = c
        // A video is never decoded as a picture; a scene or slideshow draws itself.
        wantedWallpaper = (c as? BackgroundChoice.Picture)?.path
        updateWallpaper()
        homeBackground?.apply(c, onScreen)
        if (c !is BackgroundChoice.Video) stopVideo()
        considerVideo()
    }

    /** Wallpaper only once the startup decision is NORMAL: never in safe mode, nothing extra while pending. */
    private fun updateWallpaper() {
        when (startupState) {
            StartupState.NORMAL -> if (choice !is BackgroundChoice.Slideshow) showWallpaper(wantedWallpaper)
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

    // ---- Video wallpaper -------------------------------------------------------------------------------
    // Plays only while this instance is started and the heavy-feature gate allows it. The gate cannot take
    // an allowed feature back, so onStop/onDestroy (and safe mode) tear the video down here. Stop releases
    // the player rather than pausing it: fewer decoder/memory resources held on the head unit while Home is
    // hidden; the next start plays afresh.

    /** A gate registration for the video is outstanding or the video is set up, for this start. */
    private var videoRequested = false
    /** This instance set videoAttemptInFlight and has not cleared it yet. */
    private var videoAttemptOpen = false
    /** This instance set videoOnScreen and has not cleared it yet. */
    private var videoShown = false
    private var videoSuccess: Runnable? = null
    private var videoGateReg: GateReg? = null

    /** Called on start and when prefs load: asks the gate for the video if the wallpaper is a playable one. */
    private fun considerVideo() {
        if (videoRequested || deathCheckPending || !gateUsable() || Prefs.version != appliedVersion) return
        val prefs = Prefs.get(applicationContext) ?: return // onPrefsLoaded calls again
        if (!inFlightChecked) {
            inFlightChecked = true
            if (prefs.videoOnScreen) {
                // The process died while the video was showing. This also covers a death between the first
                // frame and the 3-s success (in-flight still set): count only the death, not a start failure.
                // But only a watchdog kill or crash is the video's fault: car power-off, suspend, an adb
                // reinstall or a low-memory kill look the same, and only the safety log tells them apart. It
                // is a file read, so the decision runs on a background thread (the same pool as the other
                // startup file work; the flag thread is reserved for flag commits) and the video waits for it.
                val since = prefs.videoOnScreenSince
                prefs.videoAttemptInFlight = false
                deathCheckPending = true
                judgeStaleMark(applicationContext, prefs, since, firstTry = true)
                return
            } else if (prefs.videoAttemptInFlight) {
                // Still set from a process that died mid-attempt: that attempt failed.
                prefs.videoAttemptInFlight = false
                recordVideoFailure(prefs)
            }
        }
        if (!prefs.wallpaperIsVideo || prefs.wallpaperPath == null || prefs.videoDisabled || prefs.wallpaperMode.startsWith("scene:")) return
        // "Smoother video" is read here, at start, before the gate is asked: no video is set up yet (the
        // view ignores a change while one is), so toggling it never interrupts a playing video.
        videoView?.setDisplayMode(
            if (prefs.smootherVideo) VideoBackgroundView.DisplayMode.SURFACE else VideoBackgroundView.DisplayMode.TEXTURE
        )
        // Not before the background has been worked out (applyChoice asks again), and not when something wins over it
        // (the night picture, safe mode).
        if (choice !is BackgroundChoice.Video) return
        videoRequested = true
        videoGateReg = registerGate(onAllowed = ::startVideo, onDenied = {})
    }

    private fun startVideo() {
        if (!gateUsable() || safeMode || Prefs.version != appliedVersion) return
        val prefs = Prefs.get(applicationContext) ?: return
        val path = prefs.wallpaperPath
        if (!prefs.wallpaperIsVideo || path == null || prefs.videoDisabled) return
        val view = videoView ?: return
        prefs.videoAttemptInFlight = true
        videoAttemptOpen = true
        view.play(File(path), object : VideoBackgroundView.Listener {
            override fun onPlaying() {
                if (videoAttemptOpen) { videoShown = true; prefs.videoOnScreen = true }
                val ok = Runnable {
                    videoSuccess = null
                    if (!videoAttemptOpen) return@Runnable
                    videoAttemptOpen = false
                    prefs.videoFailures = 0
                    prefs.videoAttemptInFlight = false
                }
                videoSuccess = ok
                mainHandler.postDelayed(ok, VIDEO_SUCCESS_MS)
            }

            override fun onFailed(reason: String) {
                cancelVideoSuccess()
                videoAttemptOpen = false
                videoShown = false
                prefs.videoOnScreen = false
                prefs.videoAttemptInFlight = false
                recordVideoFailure(prefs)
            }

            override fun onEnded() = endVideoAttempt()
        })
    }

    private fun recordVideoFailure(prefs: Prefs) {
        val n = prefs.videoFailures + 1
        prefs.videoFailures = n
        if (n >= VIDEO_MAX_FAILURES) prefs.videoDisabled = true
    }

    private fun cancelVideoSuccess() {
        videoSuccess?.let { mainHandler.removeCallbacks(it) }
        videoSuccess = null
    }

    /**
     * Hidden, destroyed or safe mode: release the player. An attempt cut short this way did not fail, so
     * its in-flight mark is cleared (it exists to catch a process dying mid-attempt).
     */
    private fun stopVideo() {
        videoView?.release()
        endVideoAttempt()
    }

    /** Resets this start's video state (also when the view lost its surface), so the next start plays again. */
    private fun endVideoAttempt() {
        videoRequested = false
        videoGateReg?.let { cancelGate(it) }
        videoGateReg = null
        cancelVideoSuccess()
        // The success timer may already have closed the attempt while the video is still on screen.
        Prefs.get(applicationContext)?.let { p ->
            if (videoAttemptOpen) p.videoAttemptInFlight = false
            if (videoShown) p.videoOnScreen = false
        }
        videoAttemptOpen = false
        videoShown = false
    }

    /** Re-resolves the apps of a shortcuts or music-apps card (an install, update, uninstall, icon pack or folder change). */
    private fun refreshAppCards(v: View?) {
        (v as? ShortcutsCardView)?.refresh()
        (v as? app.songhome.launcher.ui.cards.SourcesCardView)?.refresh()
    }

    private fun createCard(card: Card): View = buildCard(card).also { (it as? CardView)?.applyStyle(card) }

    private fun buildCard(card: Card): View = when (card.type) {
        CardType.CLOCK -> ClockCardView(this, hijri = hijriSetting(), face = ClockFace.of(card.face), zone2 = card.zone2)
        CardType.MUSIC -> MusicCardView(this)
        CardType.SHORTCUTS -> ShortcutsCardView(this, card.apps)
        CardType.PLACES -> app.songhome.launcher.ui.cards.PlacesCardView(this, card.places)
        CardType.PRAYER -> app.songhome.launcher.ui.cards.PrayerCardView(this)
        CardType.WIDGET -> app.songhome.launcher.ui.cards.WidgetCardView(this, card, startupState)
        CardType.NOTE -> app.songhome.launcher.ui.cards.NoteCardView(this, card.text)
        CardType.GREETING -> Prefs.get(this).let { app.songhome.launcher.ui.cards.GreetingCardView(this, it?.greetingName ?: "", it?.greetingLine ?: Prefs.LINE_DATE) }
        CardType.QUOTE -> app.songhome.launcher.ui.cards.QuoteCardView(this, Prefs.get(this)?.quoteSet ?: Prefs.QUOTES_ALL)
        CardType.CONTACTS -> app.songhome.launcher.ui.cards.ContactsCardView(this, card.contacts)
        CardType.TIMER -> app.songhome.launcher.ui.cards.TimerCardView(
            this, card.id, timers, { clock() }, { isForeground }, { Prefs.get(this)?.timerBeep ?: true }, { idle?.let { it.poke(); it.wake() } }, // a timer ending counts as activity and takes the idle clock away
        )
        CardType.PHOTOS -> app.songhome.launcher.ui.cards.PhotoFrameCardView(
            this,
            card.frame.takeIf { app.songhome.launcher.layout.Card.FRAME_NAME.matches(it) }?.let { app.songhome.launcher.photos.PhotoFrames.dirNoIo(applicationContext, it) },
            card.frameSeconds(), startupState, { clock() },
        )
        CardType.SOURCES -> app.songhome.launcher.ui.cards.SourcesCardView(this, card.apps)
    }

    private fun hijriSetting(): HijriSetting =
        Prefs.get(this)?.let { HijriSetting(it.showHijri, it.hijriAdjust) } ?: HijriSetting()

    /** The icon pack finished loading: drop every cached icon and rebind the dock and shortcut tiles. */
    private fun refreshIcons() {
        AppCatalog.get(this).invalidate(null)
        findViewById<DockView>(R.id.dock)?.refresh()
        for (grid in allGrids()) for (k in 0 until grid.childCount) refreshAppCards(grid.getChildAt(k))
    }

    // ---- day and night ------------------------------------------------------------------------------------

    private fun phaseNow(prefs: Prefs?): DayNight.Phase =
        if (prefs?.dayNight == true) DayNight.phase(clock()) else DayNight.Phase.DAY

    /**
     * Sunrise or sunset passed (or the clock was set): rebuild with the other look, but never while the driver is
     * editing (leaving edit mode calls this again). While resumed with day/night on, schedules itself for the next
     * change. Pure arithmetic on the main thread: no disk, no binder.
     */
    private fun checkPhase(): Boolean {
        disarmPhaseTimer()
        if (isFinishing || isDestroyed) return false
        val prefs = Prefs.get(applicationContext)
        if (phaseNow(prefs) != appliedPhase) {
            if (editController?.editing == true || stopped) return false // onResume checks again
            recreate()
            return true
        }
        if (resumed && prefs?.dayNight == true) {
            val now = clock()
            mainHandler.postDelayed(phaseCheck, DayNight.nextChange(now) - now + PHASE_SLACK_MS)
            phaseTimerArmed = true
        }
        return false
    }

    private fun disarmPhaseTimer() {
        mainHandler.removeCallbacks(phaseCheck)
        phaseTimerArmed = false
    }

    // Plain registerReceiver: the system sends these; export flags don't exist on API 29.
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerTimeReceiver() {
        if (timeReceiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { checkPhase() }
        }
        registerReceiver(r, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        timeReceiver = r
    }

    private fun unregisterTimeReceiver() {
        timeReceiver?.let { try { unregisterReceiver(it) } catch (e: IllegalArgumentException) { } }
        timeReceiver = null
    }

    /** Install/uninstall/update: re-resolve the dock and shortcut cards so a removed app's tile disappears. */
    // Export flags don't exist on API 29; package broadcasts come from the system.
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerPackageReceiver(dock: DockView) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val pkg = i.data?.schemeSpecificPart
                // Our own component changed: the guard (another process) may have disabled HomeAlias.
                if (pkg == c.packageName) checkStillHome(c.applicationContext ?: c)
                val packChanged = pkg != null && pkg == Style.iconPack
                if (packChanged) IconPacks.drop(pkg!!) // before the refresh, so no pack icon is reused
                AppCatalog.get(c).invalidate(if (packChanged) null else pkg)
                dock.refresh()
                for (grid in allGrids()) for (k in 0 until grid.childCount) refreshAppCards(grid.getChildAt(k))
                homeWidgets?.onPackageChanged(pkg)
                if (packChanged && !safeMode) IconPacks.ensureLoaded(c, pkg!!) { if (!isFinishing && !isDestroyed) refreshIcons() }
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
        if (state == StartupState.SAFE_MODE) stopVideo()
        updateScene()
        homeWidgets?.onDecision(state)
        val pending = ArrayList(listeners)
        listeners.clear()
        pending.forEach { it(state) }
        gateStateChanged(state)
    }

    private fun onBannerTap(ctx: Context) {
        cachedDecision = StartupState.NORMAL
        startupState = StartupState.NORMAL
        banner?.visibility = View.GONE
        updateWallpaper()
        gateStateChanged(StartupState.NORMAL)
        homeWidgets?.onDecision(StartupState.NORMAL) // the user asked for normal: widgets show again
        updateScene()
        considerVideo() // safe mode dropped the video's gate registration; ask again (starts it once)
        background {
            val verdict = try { verdictProvider(ctx) } catch (t: Throwable) { Verdict.NORMAL }
            if (verdict == Verdict.HAND_BACK) {
                // Another problem arrived while the banner was up: keep the log, hand back.
                cachedDecision = null
                HomeSwitch.handBackToByd(ctx, "Song Home had repeated problems")
                checkStillHome(ctx)
            } else {
                clearSafetyLog(ctx)
            }
        }
    }

    private val gateHandler get() = mainHandler

    companion object {
        const val HEAVY_GATE_TIMEOUT_MS = 2_000L
        const val KEY_PAGE = "page"
        /** How dark the double-tap dim makes the screen. */
        const val DIM_ALPHA = 0.8f
        /** The day/night check runs this long after sunrise or sunset. */
        private const val PHASE_SLACK_MS = 1_000L

        /** The time Home uses for day and night; a test seam, restored by [resetForTest]. */
        @Volatile
        var clock: () -> Long = System::currentTimeMillis
        /** Playing this long after the first frame resets the video failure count. */
        const val VIDEO_SUCCESS_MS = 3_000L
        /** Consecutive failures that disable the video until a new wallpaper is picked. */
        const val VIDEO_MAX_FAILURES = 2
        /** Process deaths while the video was on screen that disable it until a new wallpaper is picked. */
        const val VIDEO_MAX_DEATHS = 2

        /** The in-flight mark from a previous process is checked once per process. */
        private var inFlightChecked = false

        /** The stale on-screen mark is being judged off the main thread; no video starts until it is done. */
        private var deathCheckPending = false

        /** A FREEZE/CRASH counts for a stale mark if recorded this long before the mark's own time. */
        private const val DEATH_LOG_SLACK_MS = 1_000L

        /** The guard kills Home before it records the FREEZE, so a first read can be too early: read again. */
        const val DEATH_RECHECK_MS = 2_000L

        /**
         * Decides a stale on-screen mark, off the main thread. Nothing qualifying on the first read: the mark
         * and [deathCheckPending] stay and one more read follows after [DEATH_RECHECK_MS] (a main-thread
         * delay, never a sleep on the pool). The mark is cleared only when the decision is made, so if the
         * process dies first the next process repeats the check; static state, so a recreated Home neither
         * repeats nor drops it.
         */
        private fun judgeStaleMark(app: Context, prefs: Prefs, since: Long, firstTry: Boolean) {
            fun finish() = post { deathCheckPending = false; alive()?.considerVideo() }
            Background.run(onError = { prefs.videoOnScreen = false; deathCheckPending = false; alive()?.considerVideo() }) {
                val now = System.currentTimeMillis()
                val found = since > 0 && SafetyLog.forContext(app).events().any {
                    (it.kind == EventKind.FREEZE || it.kind == EventKind.CRASH) &&
                        it.atMillis >= since - DEATH_LOG_SLACK_MS && it.atMillis <= now + DEATH_LOG_SLACK_MS
                }
                if (!found && since > 0 && firstTry) {
                    mainHandler.postDelayed({ judgeStaleMark(app, prefs, since, firstTry = false) }, DEATH_RECHECK_MS)
                    return@run
                }
                // A wallpaper change during the recheck clears the mark (or sets a newer one): the death
                // belongs to the old video, so it must not be charged to the new wallpaper.
                val stillThisMark = prefs.videoOnScreen && prefs.videoOnScreenSince == since
                if (found && stillThisMark) {
                    val d = prefs.videoDeaths + 1
                    prefs.videoDeaths = d
                    if (d >= VIDEO_MAX_DEATHS) prefs.videoDisabled = true
                }
                prefs.videoOnScreen = false // also removes its time
                finish()
            }
        }

        /** Per-process decision, so a recreate (rotation) does not recompute. */
        @Volatile
        var cachedDecision: StartupState? = null

        private var current: WeakReference<HomeActivity> = WeakReference(null)
        private var inFlight = false
        /** Bumped by [clearSafetyLog]; a verdict computed before a clear is stale and recomputed. */
        private val logGeneration = java.util.concurrent.atomic.AtomicInteger()
        private val mainHandler = Handler(Looper.getMainLooper())

        /** Reads the saved layout; runs on a background thread. Test seam. */
        @Volatile
        var layoutLoader: (Context, Orientation) -> HomeLayout = { ctx, o ->
            LayoutStore(File(ctx.filesDir, "layouts"), app.songhome.launcher.apps.AppCatalog.get(ctx)).load(o)
        }

        /** Reads the extra pages (not page 1); runs on a background thread. Test seam. */
        @Volatile
        var pageLoader: (Context, Orientation) -> PageSet = { ctx, o ->
            PageStore(File(ctx.filesDir, "layouts"), app.songhome.launcher.apps.AppCatalog.get(ctx)).loadExtras(o)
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

        /**
         * The one way the UI process clears the safety log (Settings Clear, Use Song Home, banner tap).
         * Also forgets the cached decision, so the next Home does not show a stale banner. Off the main thread.
         */
        fun clearSafetyLog(ctx: Context) {
            SafetyLog.forContext(ctx).clear()
            logGeneration.incrementAndGet()
            cachedDecision = null
        }

        /** Off the main thread: if our HOME entry is disabled, the current instance leaves. */
        private fun checkStillHome(ctx: Context) {
            background {
                val enabled = try { HomeSwitch.isOurHomeEnabled(ctx) } catch (t: Throwable) { true }
                if (!enabled) post { alive()?.leaveHome() }
            }
        }

        internal fun resetForTest() {
            cachedDecision = null
            current = WeakReference(null)
            inFlight = false
            inFlightChecked = false
            deathCheckPending = false
            clock = System::currentTimeMillis
        }

        private fun post(r: () -> Unit) { mainHandler.post(r) }

        /** The current instance, unless it is gone or going. Main thread only. */
        private fun alive(): HomeActivity? =
            current.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

        /** At most one verdict computation per process; its result goes to the then-current instance. */
        private fun requestVerdict(ctx: Context) {
            if (inFlight) return // main thread only
            inFlight = true
            val generation = logGeneration.get()
            background {
                val v = try { verdictProvider(ctx) } catch (t: Throwable) { Verdict.SAFE_MODE }
                var stillHome = true
                if (v == Verdict.HAND_BACK) {
                    HomeSwitch.handBackToByd(ctx, "Song Home had repeated problems")
                    stillHome = try { HomeSwitch.isOurHomeEnabled(ctx) } catch (t: Throwable) { true }
                }
                post {
                    inFlight = false
                    if (generation != logGeneration.get() && v != Verdict.HAND_BACK) {
                        requestVerdict(ctx) // the log was cleared meanwhile: this answer is stale
                    } else {
                        deliver(v, stillHome)
                    }
                }
            }
        }

        private fun deliver(v: Verdict, stillHome: Boolean) {
            when (v) {
                // Already handed back off the main thread. If the switch-off failed, leaving would only
                // relaunch us in a loop: stay in safe mode so Settings stays one tap away.
                Verdict.HAND_BACK -> if (!stillHome) alive()?.leaveHome() else {
                    cachedDecision = StartupState.SAFE_MODE
                    alive()?.applyDecision(StartupState.SAFE_MODE)
                }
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
