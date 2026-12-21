package app.songhome.launcher

import app.songhome.launcher.apps.FakeIconPackSource
import app.songhome.launcher.apps.IconPackInfo
import app.songhome.launcher.apps.IconPacks
import app.songhome.launcher.apps.AppFilterParser
import app.songhome.launcher.ui.IconSize
import app.songhome.launcher.ui.IconShape
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.cards.WidgetCardView
import app.songhome.launcher.widgets.Widgets
import app.songhome.launcher.widgets.FakeWidgetBackend
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.settings.PersonalActivity
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.Card
import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.res.Configuration
import android.os.Looper
import android.os.StrictMode
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.layout.DefaultLayouts
import app.songhome.launcher.layout.GridSpec
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.layout.PageStore
import app.songhome.launcher.media.NowPlaying
import app.songhome.launcher.ui.AppDrawerActivity
import app.songhome.launcher.ui.CardGridView
import app.songhome.launcher.ui.DockView
import app.songhome.launcher.ui.HomePager
import app.songhome.launcher.ui.cards.ClockCardView
import app.songhome.launcher.ui.cards.MusicCardView
import app.songhome.launcher.ui.cards.ShortcutsCardView
import java.util.concurrent.Executor
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.safety.EventKind
import app.songhome.launcher.safety.HomeSwitch
import app.songhome.launcher.safety.RescueScanner
import app.songhome.launcher.safety.SafetyEvent
import app.songhome.launcher.safety.SafetyLog
import app.songhome.launcher.safety.SafetyPolicy
import app.songhome.launcher.safety.UsbRescue
import app.songhome.launcher.safety.Verdict
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.VideoFiles
import app.songhome.launcher.ui.FakePlayer
import app.songhome.launcher.ui.VideoBackgroundView
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.scenes.FakeFrameSource
import app.songhome.launcher.ui.scenes.SceneView
import app.songhome.launcher.ui.Corner
import app.songhome.launcher.ui.Font
import android.widget.ImageView
import org.junit.After
import app.songhome.launcher.ui.LayoutSaves
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.android.controller.ActivityController
import java.io.File

@RunWith(RobolectricTestRunner::class)
abstract class HomeActivityTestBase {
    @get:Rule val tmp = TemporaryFolder()
    protected val app: Application = ApplicationProvider.getApplicationContext()
    protected abstract val expectedOrientation: Int

    private val queue = ArrayDeque<() -> Unit>()
    private var verdictCalls = 0

    private val defaultLoader = HomeActivity.layoutLoader

    @Before fun setUp() {
        TestSupport.reset()
        Background.executor = Executor { r -> queue.addLast { r.run() } }
        VideoFiles.executor = Background.executor
        VideoBackgroundView.playerFactory = { FakePlayer() }
        NowPlaying.factory = { FakeMediaSource() }
        UsbRescue.resetForTest()
        HomeActivity.resetForTest()
        verdictCalls = 0
        HomeActivity.verdictProvider = { verdictCalls++; Verdict.NORMAL }
        HomeActivity.background = { queue.addLast(it) } // nothing runs until runBackground()
        RescueScanner.factory = { RescueScanner(File(tmp.root, "storage")) }
        io { SafetyLog.forContext(app).clear() }
    }

    @After fun tearDown() {
        TestSupport.reset()
        NowPlaying.factory = { NowPlaying(it) }
        HomeActivity.layoutLoader = defaultLoader
        HomeActivity.resetForTest()
        HomeActivity.verdictProvider = { ctx ->
            SafetyPolicy.verdict(SafetyLog.forContext(ctx).events(), System.currentTimeMillis())
        }
        HomeActivity.background = { task -> Thread(task).apply { isDaemon = true }.start() }
        RescueScanner.factory = { RescueScanner() }
        io { SafetyLog.forContext(app).clear() }
    }

    /** Disk IO off the main thread, like production (the app runs main-thread StrictMode with penaltyDeath). */
    protected fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    /** Runs queued background tasks on a real helper thread, then delivers their main-thread posts. */
    private fun runBackground() {
        while (queue.isNotEmpty()) {
            val t = queue.removeFirst()
            Thread { t() }.apply { start(); join() }
            shadowOf(Looper.getMainLooper()).idle()
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun create(): ActivityController<HomeActivity> =
        TestSupport.track(Robolectric.buildActivity(HomeActivity::class.java).create())
    private fun banner(a: HomeActivity) = a.findViewById<View>(R.id.safe_banner)

    @Test fun aliasDisabledFinishesWithoutShowing() {
        HomeSwitch.handBackToByd(app, "x")
        shadowOf(app).clearNextStartedActivities()
        val a = create().get()
        assertTrue(a.isFinishing)
        assertNull(a.findViewById<View>(R.id.safe_banner))
        val started = shadowOf(a).nextStartedActivity
        assertEquals(Intent.ACTION_MAIN, started.action)
        assertTrue(started.hasCategory(Intent.CATEGORY_HOME))
        assertTrue(queue.isEmpty())
    }

    @Test fun startsPendingWithoutBanner() {
        val a = create().get()
        assertEquals(StartupState.PENDING, a.startupState)
        assertFalse(a.safeMode)
        assertEquals(View.GONE, banner(a).visibility)
    }

    @Test fun lateSafeModeShowsBanner() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val a = create().get()
        runBackground()
        assertTrue(a.safeMode)
        assertEquals(View.VISIBLE, banner(a).visibility)
        assertEquals(
            "Safe mode: Song Home recovered from a problem. Tap to return to normal.",
            (banner(a) as TextView).text.toString()
        )
    }

    @Test fun lateNormalKeepsNoBanner() {
        val a = create().get()
        runBackground()
        assertEquals(StartupState.NORMAL, a.startupState)
        assertEquals(View.GONE, banner(a).visibility)
    }

    @Test fun lateHandBackHandsBackAndFinishes() {
        HomeActivity.verdictProvider = { Verdict.HAND_BACK }
        val a = create().get()
        assertFalse(a.isFinishing)
        runBackground()
        assertTrue(a.isFinishing)
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
    }

    @Test fun throwingVerdictIsSafeMode() {
        HomeActivity.verdictProvider = { throw IllegalStateException("boom") }
        val a = create().get()
        runBackground()
        assertTrue(a.safeMode)
    }

    @Test fun resultAppliedToRecreatedInstanceNotOld() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val c = create().start().resume()
        val old = c.get()
        var oldCalls = 0
        old.onStartupDecided { oldCalls++ }
        c.recreate()
        val new = c.get()
        assertNotSame(old, new)
        runBackground()
        assertTrue(new.safeMode)
        assertEquals(View.VISIBLE, banner(new).visibility)
        assertEquals(StartupState.PENDING, old.startupState)
        assertEquals(0, oldCalls)
    }

    @Test fun recreateWhilePendingComputesOnlyOnce() {
        var calls = 0
        HomeActivity.verdictProvider = { calls++; Verdict.NORMAL }
        val c = create().start().resume()
        c.recreate()
        runBackground()
        assertEquals(1, calls)
        assertEquals(StartupState.NORMAL, c.get().startupState)
    }

    @Test fun cachedDecisionReusedOnRecreate() {
        var calls = 0
        HomeActivity.verdictProvider = { calls++; Verdict.SAFE_MODE }
        val c = create().start().resume()
        runBackground()
        c.recreate()
        val new = c.get()
        assertTrue("applied synchronously", new.safeMode)
        assertEquals(View.VISIBLE, banner(new).visibility)
        runBackground()
        assertEquals(1, calls)
    }

    @Test fun bannerTapClearsLogWhenNotHandBack() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        io { SafetyLog.forContext(app).record(SafetyEvent(EventKind.FREEZE, System.currentTimeMillis())) }
        val a = create().get()
        runBackground()
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE } // still one problem
        banner(a).performClick()
        assertEquals("hidden immediately", View.GONE, banner(a).visibility)
        assertFalse(a.safeMode)
        assertEquals(StartupState.NORMAL, HomeActivity.cachedDecision)
        runBackground()
        assertEquals(emptyList<SafetyEvent>(), io { SafetyLog.forContext(app).events() })
        assertFalse(a.isFinishing)
    }

    @Test fun bannerTapWithHandBackVerdictHandsBackAndKeepsLog() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        io { SafetyLog.forContext(app).record(SafetyEvent(EventKind.FREEZE, System.currentTimeMillis())) }
        val a = create().get()
        runBackground()
        HomeActivity.verdictProvider = { Verdict.HAND_BACK } // a second problem arrived meanwhile
        banner(a).performClick()
        runBackground()
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
        assertTrue(a.isFinishing)
        assertEquals(1, io { SafetyLog.forContext(app).events() }.size)
    }

    /** M2: the guard's start-up scan and the manifest receiver own USB rescue; Home does no scan of its own. */
    @Test fun homeDoesNoUsbScanOfItsOwn() {
        var scans = 0
        RescueScanner.factory = { scans++; RescueScanner(File(tmp.root, "storage")) }
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        val c = create().start().resume()
        runBackground()
        c.recreate()
        runBackground()
        assertEquals(0, scans)
        assertFalse(c.get().isFinishing)
    }

    private fun disableAliasFromAnotherProcess() {
        // What the guard does in :guard. No HomeSwitch call here, so nothing in this process is notified.
        app.packageManager.setComponentEnabledSetting(
            android.content.ComponentName(app, "app.songhome.launcher.HomeAlias"),
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            android.content.pm.PackageManager.DONT_KILL_APP,
        )
    }

    private fun assertLeftForHome(a: HomeActivity) {
        assertTrue(a.isFinishing)
        val started = generateSequence { shadowOf(a).nextStartedActivity }.toList()
        assertTrue("sent HOME: $started", started.any { it.action == Intent.ACTION_MAIN && it.hasCategory(Intent.CATEGORY_HOME) })
    }

    /** M1: handed back while Home was in the background; coming back to it must not show Song Home. */
    @Test fun aliasDisabledWhileAwayLeavesOnResume() {
        val c = create().start().resume()
        runBackground()
        val a = c.get()
        c.pause().stop()
        disableAliasFromAnotherProcess()
        shadowOf(a).clearNextStartedActivities()
        c.restart().start().resume()
        runBackground()
        assertLeftForHome(a)
    }

    @Test fun resumeWithAliasEnabledStays() {
        val c = create().start().resume()
        runBackground()
        c.pause().resume()
        runBackground()
        assertFalse(c.get().isFinishing)
    }

    /** M1: the guard disables HomeAlias while Home is on screen; our own PACKAGE_CHANGED makes Home leave. */
    @Test fun ownPackageChangedWithAliasDisabledLeaves() {
        val c = create().start().resume().visible()
        runBackground()
        val a = c.get()
        disableAliasFromAnotherProcess()
        shadowOf(a).clearNextStartedActivities()
        TestSupport.deliverPackageChanged(app, app.packageName)
        shadowOf(Looper.getMainLooper()).idle()
        runBackground()
        assertLeftForHome(a)
    }

    @Test fun otherPackageChangedDoesNotCheckHome() {
        val c = create().start().resume().visible()
        runBackground()
        disableAliasFromAnotherProcess()
        TestSupport.deliverPackageChanged(app, "com.waze")
        shadowOf(Looper.getMainLooper()).idle()
        runBackground()
        assertFalse(c.get().isFinishing)
    }

    /** M1: a delivered HAND_BACK verdict sends HOME from the activity too, not only finishes. */
    @Test fun handBackVerdictSendsHomeAndFinishes() {
        HomeActivity.verdictProvider = { Verdict.HAND_BACK }
        val a = create().start().resume().get()
        shadowOf(a).clearNextStartedActivities()
        runBackground()
        assertLeftForHome(a)
    }

    /** M3: cached SAFE_MODE, then Use Song Home (clears the log): the next Home shows no banner. */
    @Test fun clearingTheLogForgetsCachedSafeMode() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val c = create().start().resume()
        runBackground()
        assertEquals(StartupState.SAFE_MODE, HomeActivity.cachedDecision)
        c.pause().stop().destroy()
        io { HomeActivity.clearSafetyLog(app) } // what Settings' Use Song Home / Clear do
        assertNull(HomeActivity.cachedDecision)
        HomeActivity.verdictProvider = { Verdict.NORMAL }
        val next = create().start().resume().get()
        assertEquals(View.GONE, banner(next).visibility)
        runBackground()
        assertEquals(StartupState.NORMAL, next.startupState)
        assertEquals(View.GONE, banner(next).visibility)
    }

    /** M3: Settings → Clear while a Home instance is in safe mode behind it: back on Home, the banner goes. */
    @Test fun clearingTheLogWhileAwayRemovesTheBannerOnResume() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val c = create().start().resume()
        runBackground()
        val a = c.get()
        assertTrue(a.safeMode)
        c.pause()
        io { HomeActivity.clearSafetyLog(app) }
        HomeActivity.verdictProvider = { Verdict.NORMAL }
        c.resume()
        runBackground()
        assertFalse(a.safeMode)
        assertEquals(View.GONE, banner(a).visibility)
    }

    /** M3: a verdict computed before the log was cleared is stale and is computed again. */
    @Test fun verdictComputedBeforeAClearIsRecomputed() {
        var calls = 0
        HomeActivity.verdictProvider = {
            calls++
            if (calls == 1) {
                HomeActivity.clearSafetyLog(app) // Settings clears while the first answer is being computed
                Verdict.SAFE_MODE
            } else {
                Verdict.NORMAL
            }
        }
        val a = create().start().resume().get()
        runBackground()
        assertEquals(2, calls)
        assertEquals(StartupState.NORMAL, a.startupState)
        assertEquals(StartupState.NORMAL, HomeActivity.cachedDecision)
        assertEquals(View.GONE, banner(a).visibility)
    }

    @Test fun onStartupDecidedFiresOnceAndImmediatelyIfDecided() {
        val a = create().get()
        val seen = ArrayList<StartupState>()
        a.onStartupDecided { seen.add(it) }
        assertTrue(seen.isEmpty())
        runBackground()
        assertEquals(listOf(StartupState.NORMAL), seen)
        a.onStartupDecided { seen.add(it) }
        assertEquals(listOf(StartupState.NORMAL, StartupState.NORMAL), seen)
        banner(a).performClick() // no-op tap on a hidden banner must not re-fire either
        assertEquals(2, seen.size)
    }

    @Suppress("DEPRECATION") // onBackPressed is what a launcher must handle on API 29
    @Test fun backPressDoesNothing() {
        val a = create().get()
        a.onBackPressed()
        assertFalse(a.isFinishing)
    }

    private val o get() = if (expectedOrientation == Configuration.ORIENTATION_PORTRAIT) Orientation.PORTRAIT else Orientation.LANDSCAPE

    @Test fun homeShowsDefaultCardsInBothOrientations() {
        val a = create().start().resume().visible().get()
        val grid = a.findViewById<CardGridView>(R.id.card_area)
        val dock = a.findViewById<DockView>(R.id.dock)
        assertSame("dock's All apps shows before the layout loads", dock.allApps, dock.getChildAt(dock.childCount - 2))
        assertEquals(GridSpec.forOrientation(o), grid.grid)
        assertEquals(StartupState.PENDING, a.startupState) // cards do not wait for the verdict
        runBackground()
        val ids = (0 until grid.childCount).map { (grid.getChildAt(it).layoutParams as CardGridView.LayoutParams).card?.id }
        assertEquals(DefaultLayouts.forOrientation(o).cards.map { it.id }, ids)
        assertTrue(grid.viewFor("clock") is ClockCardView)
        assertTrue(grid.viewFor("music") is MusicCardView)
        val shortcuts = grid.viewFor("shortcuts") as ShortcutsCardView
        assertEquals(View.VISIBLE, shortcuts.hint.visibility)
        // Laid out on the real screen: grid above the 112 dp dock, every card inside the grid.
        assertEquals(168, dock.height)
        assertEquals(a.window.decorView.height, grid.height + dock.height)
        for (i in 0 until grid.childCount) {
            val c = grid.getChildAt(i)
            assertTrue("card $i inside grid", c.left >= 24 && c.top >= 24 && c.right <= grid.width - 24 && c.bottom <= grid.height - 24)
            assertTrue(c.width > 0 && c.height > 0)
        }
    }


    // ---- pages --------------------------------------------------------------------------------------

    private val pageIds = listOf("pagetwo1", "pagethr1")
    private fun seedPages(o: Orientation, n: Int) = io {
        val ps = PageStore(File(app.filesDir, "layouts"))
        val ids = pageIds.take(n)
        for (id in ids) ps.savePage(o, id, HomeLayout(listOf(Card("m$id", CardType.MUSIC, 0, 0, 2, 2)), emptyList()))
        ps.saveManifest(o, ids)
    }

    private fun pagerOf(a: HomeActivity) = a.findViewById<HomePager>(R.id.home_pager)

    @Test fun homeIntentReturnsToPageOne() {
        seedPages(o, 2)
        val c = create().start().resume().visible()
        runBackground()
        val pager = pagerOf(c.get())
        assertEquals(3, pager.grids.size)
        pager.goTo(2, false)
        assertEquals(2, pager.currentPage)
        c.newIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600))
        assertEquals(0, pager.currentPage)
    }

    @Test fun rotationKeepsPageIndex() {
        val other = if (o == Orientation.LANDSCAPE) Orientation.PORTRAIT else Orientation.LANDSCAPE
        seedPages(o, 2)
        seedPages(other, 1)
        val own = if (o == Orientation.LANDSCAPE) "w1280dp-h720dp-land-hdpi" else "w720dp-h1280dp-port-hdpi"
        val rotated = if (o == Orientation.LANDSCAPE) "w720dp-h1280dp-port-hdpi" else "w1280dp-h720dp-land-hdpi"
        val c = create().start().resume().visible()
        runBackground()
        pagerOf(c.get()).goTo(1, false)
        c.recreate() // same orientation: the index survives
        runBackground()
        assertEquals(1, pagerOf(c.get()).currentPage)
        pagerOf(c.get()).goTo(2, false)
        try {
            RuntimeEnvironment.setQualifiers(rotated)
            c.recreate()
            runBackground()
            val pager = pagerOf(c.get())
            assertEquals(2, pager.grids.size)
            assertEquals(1, pager.currentPage) // 2 -> clamped to the last page of the other orientation
        } finally {
            RuntimeEnvironment.setQualifiers(own)
        }
    }

    @Test fun musicProgressStopsOnHiddenPage() {
        seedPages(o, 1) // page 2 holds a music card
        val c = create().start().resume().visible()
        runBackground()
        val pager = pagerOf(c.get())
        val music = pager.grids[1].viewFor("m" + pageIds[0]) as MusicCardView
        assertEquals(android.view.View.INVISIBLE, pager.grids[1].visibility)
        assertFalse("hidden page: not running", music.running)
        pager.goTo(1, false)
        assertTrue("shown: running", music.running)
        pager.goTo(0, false)
        assertFalse("hidden again: stopped", music.running)
    }

    @Test fun defaultDockDropsAppsThatAreNotInstalled() {
        TestSupport.installApp(app, "com.waze", "com.waze.FreeMapAppActivity", "Waze")
        val a = create().start().resume().visible().get()
        runBackground()
        val dock = a.findViewById<DockView>(R.id.dock)
        assertEquals(listOf("Waze"), dock.apps.map { it.label })
        assertEquals(3, dock.childCount)
    }

    @Test fun iconPackReadyRefreshesIcons() {
        TestSupport.installApp(app, "com.waze", "com.waze.FreeMapAppActivity", "Waze")
        val fake = FakeIconPackSource()
        val comp = "com.waze/com.waze.FreeMapAppActivity"
        fake.filter = AppFilterParser.Result(mapOf(comp to "w"), emptyMap())
        val pack = android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888)
            .also { it.eraseColor(android.graphics.Color.GREEN) }
        fake.drawables["com.pack/w"] = android.graphics.drawable.BitmapDrawable(app.resources, pack)
        IconPacks.source = { fake }
        TestSupport.syncIconPackExecutor()
        io { Prefs.load(app).iconPack = "com.pack" }
        val a = create().start().resume().visible().get()
        runBackground()
        assertEquals(IconPacks.State.READY, IconPacks.state("com.pack"))
        assertEquals(1, fake.appfilterCalls.get())
        runBackground()
        val dock = a.findViewById<DockView>(R.id.dock)
        val icon = dock.getChildAt(0) as ImageView
        val bmp = (icon.drawable as android.graphics.drawable.BitmapDrawable).bitmap
        assertEquals(android.graphics.Color.GREEN, bmp.getPixel(bmp.width / 2, bmp.height / 2))
    }

    @Test fun uninstallingTheSelectedPackBringsBackAppIcons() {
        TestSupport.installApp(app, "com.waze", "com.waze.FreeMapAppActivity", "Waze")
        val fake = FakeIconPackSource()
        val comp = "com.waze/com.waze.FreeMapAppActivity"
        fake.filter = AppFilterParser.Result(mapOf(comp to "w"), emptyMap())
        val pack = android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888)
            .also { it.eraseColor(android.graphics.Color.GREEN) }
        fake.drawables["com.pack/w"] = android.graphics.drawable.BitmapDrawable(app.resources, pack)
        IconPacks.source = { fake }
        TestSupport.syncIconPackExecutor()
        io { Prefs.load(app).iconPack = "com.pack" }
        val a = create().start().resume().visible().get()
        runBackground()
        runBackground()
        val dock = a.findViewById<DockView>(R.id.dock)
        fun center(): Int {
            val b = ((dock.getChildAt(0) as ImageView).drawable as android.graphics.drawable.BitmapDrawable).bitmap
            return b.getPixel(b.width / 2, b.height / 2)
        }
        assertEquals(android.graphics.Color.GREEN, center())
        fake.throwOnAppfilter = true // the pack is gone: loading it now fails
        TestSupport.deliverPackageChanged(app, "com.pack")
        runBackground()
        runBackground()
        assertEquals(IconPacks.State.FAILED, IconPacks.state("com.pack"))
        assertNotEquals(android.graphics.Color.GREEN, center())
    }

    @Test fun layoutLoadFailureFallsBackToDefault() {
        HomeActivity.layoutLoader = { _, _ -> throw IllegalStateException("disk gone") }
        val a = create().start().resume().visible().get()
        runBackground()
        assertEquals(3, a.findViewById<CardGridView>(R.id.card_area).childCount)
    }

    @Test fun noDiskReadOnMainThread() {
        val main = Looper.getMainLooper()
        val onMain = java.util.concurrent.CopyOnWriteArrayList<String>()
        HomeActivity.layoutLoader = { ctx, ori ->
            if (Looper.myLooper() == main) onMain.add("layout")
            defaultLoader(ctx, ori)
        }
        AppCatalog.onBlockingCall = { if (Looper.myLooper() == main) onMain.add("packageManager") }
        TestSupport.installApp(app, "com.waze", "com.waze.FreeMapAppActivity", "Waze")
        val violations = java.util.concurrent.CopyOnWriteArrayList<android.os.strictmode.Violation>()
        val old = StrictMode.getThreadPolicy()
        // Robolectric's java.io does not report to StrictMode, so the tripwires above do the real checking;
        // the policy still catches anything that goes through Android's own BlockGuard hooks.
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites()
                .penaltyListener({ it.run() }) { violations.add(it) }.build()
        )
        try {
            val c = create().start().resume().visible()
            runBackground()
            c.recreate()
            runBackground()
            val drawer = TestSupport.setUp(AppDrawerActivity::class.java)
            runBackground()
            drawer.get().adapter.getView(0, null, drawer.get().grid)
            runBackground()
            assertTrue(drawer.get().adapter.count > 0)
            assertEquals(listOf("Waze"), c.get().findViewById<DockView>(R.id.dock).apps.map { it.label })
        } finally {
            StrictMode.setThreadPolicy(old)
        }
        assertEquals(emptyList<String>(), onMain)
        assertEquals(emptyList<Any>(), violations)
    }

    private fun prefsLoaded(block: (Prefs) -> Unit = {}): Prefs = io {
        app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
        Prefs.load(app).also(block)
    }

    private fun drainStarted(): List<Intent> {
        val l = ArrayList<Intent>()
        while (true) l.add(shadowOf(app).nextStartedActivity ?: return l)
    }

    @Test fun firstRunOpensSettingsOnce() {
        val c = create().start().resume()
        runBackground() // prefs load off the main thread, then Home reacts
        val started = drainStarted()
        assertEquals(1, started.size)
        assertEquals(SettingsActivity::class.java.name, started[0].component!!.className)
        assertTrue(started[0].getBooleanExtra(SettingsActivity.EXTRA_FIRST_RUN, false))
        assertTrue(Prefs.get(app)!!.firstRunDone)
        c.recreate() // rotation before Settings even shows
        runBackground()
        assertEquals(emptyList<Intent>(), drainStarted())
    }

    @Test fun noFirstRunSettingsOnceDone() {
        prefsLoaded { it.firstRunDone = true }
        create().start().resume()
        runBackground()
        assertEquals(emptyList<Intent>(), drainStarted())
    }

    private fun realPng(): File = io {
        File(tmp.root, "wp.png").also { f ->
            val b = android.graphics.Bitmap.createBitmap(64, 32, android.graphics.Bitmap.Config.ARGB_8888)
            b.eraseColor(0xFF336699.toInt())
            f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun safeModeHidesWallpaper() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val pic = realPng()
        prefsLoaded { it.firstRunDone = true; it.setWallpaper(pic.path, isVideo = false) }
        val a = create().start().resume().get()
        runBackground()
        assertTrue(a.safeMode)
        assertEquals(View.GONE, a.findViewById<ImageView>(R.id.wallpaper).visibility)
    }

    private fun px(dp: Int) = Math.round(dp * app.resources.displayMetrics.density)

    private fun dockHome(block: (Prefs) -> Unit = {}): HomeActivity {
        prefsLoaded { it.firstRunDone = true; block(it) }
        val a = create().start().resume().visible().get()
        runBackground()
        shadowOf(Looper.getMainLooper()).idle()
        return a
    }

    @Test fun timerCardIsBuiltAndIdleClockStartsGone() {
        prefsLoaded { it.firstRunDone = true }
        HomeActivity.layoutLoader = { _, _ -> HomeLayout(listOf(Card("t", CardType.TIMER, 0, 0, 2, 2)), emptyList()) }
        val a = create().start().resume().visible().get()
        runBackground()
        assertTrue(a.findViewById<CardGridView>(R.id.card_area).viewFor("t") is app.songhome.launcher.ui.cards.TimerCardView)
        assertEquals(View.GONE, a.findViewById<View>(R.id.idle_clock).visibility)
        assertTrue(a.isForeground)
    }

    @Test fun timerCardIsNotForegroundWhenPaused() {
        prefsLoaded { it.firstRunDone = true }
        val c = create().start().resume().visible()
        runBackground()
        assertTrue(c.get().isForeground)
        c.pause()
        assertFalse(c.get().isForeground)
    }

    @Test fun portraitLeftDockPlacesDockAtLeft() {
        org.junit.Assume.assumeTrue(expectedOrientation == Configuration.ORIENTATION_PORTRAIT)
        val a = dockHome { it.dockPortraitPosition = "left" }
        val dock = a.findViewById<DockView>(R.id.dock)
        val area = a.findViewById<HomePager>(R.id.home_pager)
        assertEquals(0, dock.left)
        assertEquals(px(112), dock.width)
        assertTrue(dock.vertical)
        assertEquals(dock.right, (area.parent as View).left)
    }

    @Test fun landscapeIgnoresLeftDock() {
        org.junit.Assume.assumeTrue(expectedOrientation == Configuration.ORIENTATION_LANDSCAPE)
        val a = dockHome { it.dockPortraitPosition = "left" }
        val dock = a.findViewById<DockView>(R.id.dock)
        assertFalse(dock.vertical)
        assertEquals(0, dock.left)
        assertEquals(px(112), dock.height)
        assertEquals((dock.parent as View).height - px(112), dock.top)
    }

    @Test fun defaultFrameEqualsV05Geometry() {
        val a = dockHome()
        val dock = a.findViewById<DockView>(R.id.dock)
        val frame = dock.parent as View
        assertEquals(frame.height - px(112), dock.top)
        assertEquals(px(112), dock.height)
        assertEquals(frame.width, dock.width)
        val area = a.findViewById<HomePager>(R.id.home_pager).parent as View
        assertEquals(0, area.left)
        assertEquals(frame.width, area.width)
        assertEquals(6, dock.maxApps)
        assertFalse(dock.showLabels)
    }

    @Test fun wallpaperAppliedFromPrefs() {
        val pic = realPng()
        prefsLoaded { it.firstRunDone = true; it.setWallpaper(pic.path, isVideo = false) }
        val a = create().start().resume().visible().get()
        val view = a.findViewById<ImageView>(R.id.wallpaper)
        assertEquals(View.GONE, view.visibility)
        runBackground()
        assertEquals(View.VISIBLE, view.visibility)
        assertNotNull(view.drawable)
        assertEquals(ImageView.ScaleType.CENTER_CROP, view.scaleType)
    }

    @Test fun videoWallpaperIsNeverDecodedAsPicture() {
        // A real picture stored as the video: Home must not decode the video path into the photo view.
        val pic = realPng()
        prefsLoaded { it.firstRunDone = true; it.setWallpaper(pic.path, isVideo = true) }
        val a = create().start().resume().visible().get()
        runBackground()
        assertEquals(View.GONE, a.findViewById<ImageView>(R.id.wallpaper).visibility)
    }

    @Test fun noWallpaperKeepsPlainBackground() {
        prefsLoaded { it.firstRunDone = true }
        val a = create().start().resume().get()
        runBackground()
        assertEquals(View.GONE, a.findViewById<ImageView>(R.id.wallpaper).visibility)
    }

    private val sceneSources = ArrayList<FakeFrameSource>()

    private fun withFakeFrames() {
        SceneView.resetForTest()
        sceneSources.clear()
        SceneView.frameSourceFactory = { FakeFrameSource().also { sceneSources.add(it) } }
    }

    @Test fun sceneStartsWhenNormal() {
        withFakeFrames()
        prefsLoaded { it.firstRunDone = true; it.setWallpaperMode("scene:aurora") }
        val a = create().start().resume().visible().get()
        runBackground()
        val scene = a.findViewById<SceneView>(R.id.scene_wallpaper)
        assertEquals(View.VISIBLE, scene.visibility)
        assertTrue(scene.isStarted)
        assertTrue(sceneSources.any { it.pending != null })
        assertEquals(View.GONE, a.findViewById<ImageView>(R.id.wallpaper).visibility)
    }

    @Test fun sceneNeverStartsInSafeMode() {
        withFakeFrames()
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        prefsLoaded { it.firstRunDone = true; it.setWallpaperMode("scene:aurora") }
        val a = create().start().resume().visible().get()
        runBackground()
        assertTrue(a.safeMode)
        val scene = a.findViewById<SceneView>(R.id.scene_wallpaper)
        assertEquals(View.GONE, scene.visibility)
        assertFalse(scene.isStarted)
        assertTrue(sceneSources.all { it.pending == null })
    }

    @Test fun stopLeavesNoSceneFrame() {
        withFakeFrames()
        prefsLoaded { it.firstRunDone = true; it.setWallpaperMode("scene:stars") }
        val c = create().start().resume().visible()
        runBackground()
        assertTrue(sceneSources.any { it.pending != null })
        c.pause().stop()
        assertTrue("nothing pending after onStop", sceneSources.all { it.pending == null })
        c.restart().start().resume().visible()
        runBackground()
        assertTrue("resumes on start", sceneSources.any { it.pending != null })
    }

    @Test fun noVideoWhenSceneChosen() {
        withFakeFrames()
        val players = ArrayList<FakePlayer>()
        VideoBackgroundView.playerFactory = { FakePlayer().also { players.add(it) } }
        prefsLoaded { it.firstRunDone = true; it.setWallpaperMode("scene:gradient") }
        create().start().resume().visible()
        runBackground()
        assertTrue(players.isEmpty())
    }

    // ---- v0.5 task 6: slideshow and day/night ----

    private val dec21 = java.time.LocalDate.of(2026, 12, 21)
    private fun amman(h: Int) = dec21.atTime(h, 0).toInstant(java.time.ZoneOffset.ofHours(3)).toEpochMilli()

    private fun jpeg(file: File, w: Int, h: Int) = io {
        file.parentFile!!.mkdirs()
        val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF224466.toInt()) }
        file.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
    }

    private fun slideDir() = File(io { app.filesDir }, "slideshow")

    private fun withSlides(n: Int = 3) { repeat(n) { jpeg(File(slideDir(), "slide-%02d.jpg".format(it)), 64, 48) } }

    @Test fun slideshowRunsOnlyWhileStartedAndNormal() {
        withSlides()
        prefsLoaded { it.firstRunDone = true; it.setWallpaperMode("slideshow") }
        val c = create().start().resume().visible()
        runBackground()
        val a = c.get()
        val view = a.findViewById<ImageView>(R.id.wallpaper)
        assertEquals(View.VISIBLE, view.visibility)
        assertNotNull(view.drawable)
        c.pause().stop()
        assertEquals("stopped: picture released", View.GONE, view.visibility)
        assertNull(view.drawable)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofHours(2))
        runBackground()
        assertEquals("no timer after stop", View.GONE, view.visibility)
        c.restart().start().resume().visible()
        runBackground()
        assertEquals("starts again", View.VISIBLE, view.visibility)
        assertNotNull(view.drawable)
    }

    @Test fun slideshowNeverStartsInSafeMode() {
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        withSlides()
        prefsLoaded { it.firstRunDone = true; it.setWallpaperMode("slideshow") }
        val a = create().start().resume().visible().get()
        runBackground()
        assertTrue(a.safeMode)
        assertEquals(View.GONE, a.findViewById<ImageView>(R.id.wallpaper).visibility)
        assertEquals(View.GONE, a.findViewById<ImageView>(R.id.wallpaper_next).visibility)
    }

    @Test fun nightPictureShownAtNight() {
        val day = io { File(app.filesDir, "wallpaper").also { jpeg(it, 64, 32) } }
        val night = io { File(app.filesDir, "wallpaper.night").also { jpeg(it, 32, 16) } }
        HomeActivity.clock = { amman(21) }
        prefsLoaded {
            it.firstRunDone = true
            it.setWallpaper(day.path, isVideo = false)
            it.setNightWallpaper(night.path)
            it.dayNight = true
        }
        val a = create().start().resume().visible().get()
        runBackground()
        val view = a.findViewById<ImageView>(R.id.wallpaper)
        assertEquals(View.VISIBLE, view.visibility)
        assertEquals(32, (view.drawable as android.graphics.drawable.BitmapDrawable).bitmap.width)
    }

    @Test fun dayShowsDayPictureWithDayNightOn() {
        val day = io { File(app.filesDir, "wallpaper").also { jpeg(it, 64, 32) } }
        val night = io { File(app.filesDir, "wallpaper.night").also { jpeg(it, 32, 16) } }
        HomeActivity.clock = { amman(12) }
        prefsLoaded {
            it.firstRunDone = true
            it.setWallpaper(day.path, isVideo = false)
            it.setNightWallpaper(night.path)
            it.dayNight = true
        }
        val a = create().start().resume().visible().get()
        runBackground()
        val view = a.findViewById<ImageView>(R.id.wallpaper)
        assertEquals(64, (view.drawable as android.graphics.drawable.BitmapDrawable).bitmap.width)
    }

    @Test fun phaseChangeRecreatesOnResume() {
        HomeActivity.clock = { amman(12) }
        prefsLoaded { it.firstRunDone = true; it.dayNight = true }
        val c = create().start().resume()
        runBackground()
        val before = c.get()
        assertFalse(before.isFinishing)
        HomeActivity.clock = { amman(21) }
        c.pause().resume()
        runBackground()
        assertTrue("recreated for the night look", before.isDestroyed || before.isFinishing)
    }

    @Test fun sameDayPhaseDoesNotRecreate() {
        HomeActivity.clock = { amman(12) }
        prefsLoaded { it.firstRunDone = true; it.dayNight = true }
        val c = create().start().resume()
        runBackground()
        val before = c.get()
        HomeActivity.clock = { amman(13) }
        c.pause().resume()
        runBackground()
        assertFalse(before.isFinishing)
    }

    @Test fun phaseChangeWaitsForEditMode() {
        HomeActivity.clock = { amman(12) }
        prefsLoaded { it.firstRunDone = true; it.dayNight = true }
        val c = create().start().resume()
        runBackground()
        val before = c.get()
        val edit = before.editController!!
        edit.enter()
        assertTrue(edit.editing)
        HomeActivity.clock = { amman(21) }
        c.pause().resume()
        runBackground()
        assertFalse("not while editing", before.isFinishing || before.isDestroyed)
        edit.exit()
        runBackground()
        assertTrue("after leaving edit mode", before.isFinishing || before.isDestroyed)
    }

    @Test fun phaseTimerOnlyWhenDayNightOn() {
        HomeActivity.clock = { amman(12) }
        prefsLoaded { it.firstRunDone = true }
        val c = create().start().resume()
        runBackground()
        assertFalse(c.get().phaseTimerArmed)
        c.pause().stop().destroy()

        prefsLoaded { it.firstRunDone = true; it.dayNight = true }
        val d = create().start().resume()
        runBackground()
        assertTrue(d.get().phaseTimerArmed)
        d.pause()
        assertFalse("removed in onPause", d.get().phaseTimerArmed)
    }

    @Test fun phaseTimerFiresAtSunset() {
        HomeActivity.clock = { amman(12) }
        prefsLoaded { it.firstRunDone = true; it.dayNight = true }
        val c = create().start().resume()
        runBackground()
        val before = c.get()
        HomeActivity.clock = { amman(21) }
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofHours(10))
        runBackground()
        assertTrue(before.isFinishing || before.isDestroyed)
    }

    @Test fun timeSetReceiverOnlyWhileStarted() {
        HomeActivity.clock = { amman(12) }
        prefsLoaded { it.firstRunDone = true; it.dayNight = true }
        val c = create().start().resume()
        runBackground()
        fun count() = shadowOf(app).registeredReceivers.count { it.intentFilter.hasAction(Intent.ACTION_TIME_CHANGED) || it.intentFilter.hasAction("android.intent.action.TIME_SET") }
        assertEquals(1, count())
        val before = c.get()
        HomeActivity.clock = { amman(21) }
        TestSupport.deliver(app, Intent.ACTION_TIME_CHANGED)
        runBackground()
        assertTrue(before.isFinishing || before.isDestroyed)
    }

    @Test fun accentFromPrefsIsUsedEvenIfPrefsLoadAfterStart() {
        prefsLoaded { it.firstRunDone = true; it.accent = 0xFF1FC7B6.toInt() }
        Prefs.resetForTest() // fresh process: not loaded yet, palette still default
        val c = create().start().resume()
        val first = c.get()
        runBackground()
        assertEquals(0xFF1FC7B6.toInt(), Palette.accent)
        assertTrue("rebuilt with the loaded accent", first.isDestroyed || first.isFinishing)
    }

    @Test fun accentChangeAppliesOnResume() {
        val prefs = prefsLoaded { it.firstRunDone = true }
        val c = create().start().resume()
        runBackground()
        val before = c.get()
        assertFalse(before.isFinishing)
        prefs.accent = 0xFFFFB020.toInt() // Settings, then back to Home
        c.pause().resume()
        runBackground()
        assertTrue("recreated to pick up the new look", before.isDestroyed || before.isFinishing)
        assertEquals(0xFFFFB020.toInt(), Palette.accent)
    }

    @Test fun cardsGetStyleApplied() {
        prefsLoaded { it.firstRunDone = true }
        val styled = Card("k", CardType.CLOCK, 0, 0, 2, 2, color = "navy")
        HomeActivity.layoutLoader = { _, _ -> HomeLayout(listOf(styled), emptyList()) }
        val a = create().start().resume().visible().get()
        runBackground()
        val v = a.findViewById<CardGridView>(R.id.card_area).viewFor("k") as app.songhome.launcher.ui.cards.CardView
        assertEquals(styled, v.styledCard)
        val bg = v.background as android.graphics.drawable.GradientDrawable
        assertEquals((0xFF16233F.toInt() and 0xFFFFFF) or (Palette.cardAlpha shl 24), bg.color!!.defaultColor)
    }

    @Test fun clockCardGetsFaceFromLayout() {
        prefsLoaded { it.firstRunDone = true }
        val c = Card("k", CardType.CLOCK, 0, 0, 2, 2, face = "analog", zone2 = "Asia/Tokyo")
        HomeActivity.layoutLoader = { _, _ -> HomeLayout(listOf(c), emptyList()) }
        val a = create().start().resume().visible().get()
        runBackground()
        val v = a.findViewById<CardGridView>(R.id.card_area).viewFor("k") as ClockCardView
        assertEquals(View.VISIBLE, v.dial.visibility)
        assertEquals(View.GONE, v.timeView.visibility)
    }

    @Test fun styleChangeRebuildsOnResume() {
        val prefs = prefsLoaded { it.firstRunDone = true }
        val c = create().start().resume()
        runBackground()
        val before = c.get()
        assertFalse(before.isFinishing)
        prefs.cardCorner = Corner.LARGE // Style screen, then back to Home
        c.pause().resume()
        runBackground()
        assertTrue("recreated to pick up the new style", before.isDestroyed || before.isFinishing)
    }

    @Test fun styleFromLateLoadedPrefsRebuilds() {
        prefsLoaded { it.firstRunDone = true; it.cardFont = Font.SERIF }
        Prefs.resetForTest()
        Style.resetForTest()
        val c = create().start().resume()
        val first = c.get()
        runBackground()
        assertEquals(Font.SERIF, Style.font)
        assertTrue("rebuilt with the loaded style", first.isDestroyed || first.isFinishing)
    }

    @Test fun homeAppliesNewTransparencyOnResume() {
        val prefs = prefsLoaded { it.firstRunDone = true }
        val c = create().start().resume()
        runBackground()
        val before = c.get()
        prefs.cardTransparency = 60
        c.pause().resume()
        runBackground()
        assertTrue(before.isDestroyed || before.isFinishing)
        assertEquals(Palette.alphaForTransparency(60), Palette.cardAlpha)
    }

    @Test fun resumeWithoutPrefChangeDoesNotRecreate() {
        prefsLoaded { it.firstRunDone = true }
        val c = create().start().resume()
        runBackground()
        val before = c.get()
        c.pause().resume()
        runBackground()
        assertFalse(before.isDestroyed || before.isFinishing)
    }

    @Test fun inflatesInExpectedOrientation() {
        val a = create().get()
        assertEquals(expectedOrientation, a.resources.configuration.orientation)
        assertNotNull(a.findViewById<View>(R.id.card_area))
        assertNotNull(banner(a))
    }

    @Test fun clockGetsHijriSettingAfterPrefsLoad() {
        prefsLoaded { it.firstRunDone = true; it.showHijri = false }
        Prefs.resetForTest()
        val a = create().start().resume().visible().get()
        runBackground()
        val clock = a.findViewById<CardGridView>(R.id.card_area).viewFor("clock") as ClockCardView
        assertEquals(View.GONE, clock.hijriView.visibility)
    }

    // ---- widgets ----

    private val widgetCard = Card(
        "w", CardType.WIDGET, 0, 0, 2, 2, widgetId = 5, provider = "com.example.clock/com.example.clock.Widget",
    )

    @Test fun listensOnlyWhileStartedAndNormal() {
        val fake = FakeWidgetBackend()
        Widgets.backend = fake
        val c = create().start().resume()
        assertFalse("not while pending", fake.listening)
        runBackground()
        assertTrue(fake.listening)
        c.pause().stop()
        assertFalse(fake.listening)
        c.start()
        assertTrue(fake.listening)
        assertEquals(emptyList<String>(), fake.wrongThread)
    }

    @Test fun neverListensInSafeMode() {
        val fake = FakeWidgetBackend()
        Widgets.backend = fake
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        val c = create().start().resume()
        runBackground()
        c.pause().stop()
        c.start()
        assertFalse(fake.everListened)
        assertTrue("no cleanup in safe mode", fake.deleted.isEmpty())
    }

    @Test fun widgetCardsPausedInSafeMode() {
        val fake = FakeWidgetBackend()
        fake.infos[5] = FakeWidgetBackend.info(android.content.ComponentName("com.example.clock", "com.example.clock.Widget"))
        Widgets.backend = fake
        HomeActivity.verdictProvider = { Verdict.SAFE_MODE }
        HomeActivity.layoutLoader = { _, _ -> HomeLayout(listOf(widgetCard), emptyList()) }
        val a = create().start().resume().visible().get()
        runBackground()
        assertTrue(a.safeMode)
        val card = a.findViewById<CardGridView>(R.id.card_area).viewFor("w") as WidgetCardView
        assertNull(card.hostView)
        assertEquals(app.getString(Widgets.WIDGETS_PAUSED), card.message.text.toString())
        assertTrue(fake.created.isEmpty())
    }

    @Test fun widgetCardsHostedWhenNormal() {
        val fake = FakeWidgetBackend()
        fake.infos[5] = FakeWidgetBackend.info(android.content.ComponentName("com.example.clock", "com.example.clock.Widget"))
        Widgets.backend = fake
        HomeActivity.layoutLoader = { _, _ -> HomeLayout(listOf(widgetCard), emptyList()) }
        val a = create().start().resume().visible().get()
        runBackground()
        val card = a.findViewById<CardGridView>(R.id.card_area).viewFor("w") as WidgetCardView
        assertNotNull(card.hostView)
        assertEquals(listOf(5), fake.created)
        // The provider's package changed: the card asks again.
        TestSupport.deliverPackageChanged(app, "com.example.clock")
        runBackground()
        assertEquals(listOf(5, 5), fake.created)
        assertEquals(emptyList<String>(), fake.wrongThread)
    }

    @Test fun destroyReleasesHostedViewsBeforeTheNextInstance() {
        val fake = FakeWidgetBackend()
        fake.infos[5] = FakeWidgetBackend.info(android.content.ComponentName("com.example.clock", "com.example.clock.Widget"))
        Widgets.backend = fake
        HomeActivity.layoutLoader = { _, _ -> HomeLayout(listOf(widgetCard), emptyList()) }
        val c = create().start().resume().visible()
        runBackground()
        assertEquals(listOf(5), fake.created)
        assertEquals(0, fake.clearedViews)
        c.recreate()
        assertEquals("the destroyed instance's views are released", 1, fake.clearedViews)
        runBackground()
        assertEquals("the new instance hosts again", listOf(5, 5), fake.created)
        val card = c.get().findViewById<CardGridView>(R.id.card_area).viewFor("w") as WidgetCardView
        assertNotNull(card.hostView)
        assertTrue("ids are kept", fake.deleted.isEmpty())
        assertEquals(emptyList<String>(), fake.wrongThread)
    }

    @Test fun cleanupRunsOnFirstNormal() {
        val fake = FakeWidgetBackend()
        fake.hostIds = intArrayOf(5, 6)
        Widgets.backend = fake
        val c = create().start().resume()
        assertTrue(fake.deleted.isEmpty())
        runBackground()
        assertEquals("no layout files: every id is an orphan", listOf(5, 6), fake.deleted)
        c.recreate()
        runBackground()
        assertEquals(listOf(5, 6), fake.deleted)
        assertEquals(emptyList<String>(), fake.wrongThread)
    }

    // ---- valet mode (v0.7) ----

    private fun seedLayoutFile(l: HomeLayout): File = io {
        val dir = File(app.filesDir, "layouts")
        LayoutStore(dir).save(
            if (expectedOrientation == Configuration.ORIENTATION_PORTRAIT) Orientation.PORTRAIT else Orientation.LANDSCAPE, l,
        )
        dir.listFiles()!!.first { it.name.startsWith("layout-") && it.name.endsWith(".json") && !it.name.contains("page") }
    }

    private val personCard = Card("p", CardType.CONTACTS, 0, 0, 3, 1, contacts = listOf(Contact("Sami", "+962790000000")))
    private val clockCard = Card("k", CardType.CLOCK, 0, 1, 2, 2)

    @Test fun valetHidesCardsWithoutChangingLayout() {
        val layout = HomeLayout(listOf(personCard, clockCard), emptyList())
        val file = seedLayoutFile(layout)
        val before = io { file.readBytes() }
        val saves = java.util.concurrent.atomic.AtomicInteger()
        val oldWriter = LayoutSaves.writer
        LayoutSaves.writer = { _, _, _ -> saves.incrementAndGet() }
        try {
            prefsLoaded { it.firstRunDone = true; it.valetOn = true }
            val a = create().start().resume().visible().get()
            runBackground()
            val grid = a.findViewById<CardGridView>(R.id.card_area)
            assertNull(grid.viewFor("p"))
            assertNotNull(grid.viewFor("k"))
            assertEquals(1, grid.childCount)
            assertEquals(listOf("p", "k"), a.editController!!.layout!!.cards.map { it.id }) // still in the layout
            a.editController!!.enter()
            assertFalse(a.editController!!.editing)
            assertEquals(0, saves.get())
            assertTrue(before.contentEquals(io { file.readBytes() }))
        } finally { LayoutSaves.writer = oldWriter }
    }

    @Test fun valetFiltersShortcutsAndDock() {
        TestSupport.installApp(app, "com.whatsapp", "com.whatsapp.Main", "WhatsApp")
        TestSupport.installApp(app, "com.spotify.music", "com.spotify.music.Main", "Spotify")
        HomeActivity.layoutLoader = { _, _ ->
            HomeLayout(listOf(Card("s", CardType.SHORTCUTS, 0, 0, 3, 1, apps = listOf("com.whatsapp", "com.spotify.music"))), listOf("com.whatsapp", "com.spotify.music"))
        }
        prefsLoaded { it.firstRunDone = true; it.valetOn = true }
        val a = create().start().resume().visible().get()
        runBackground()
        val card = a.findViewById<CardGridView>(R.id.card_area).viewFor("s") as ShortcutsCardView
        assertEquals(listOf("Spotify"), card.apps.map { it.label })
        assertEquals(listOf("Spotify"), a.findViewById<DockView>(R.id.dock).apps.map { it.label })
    }

    @Test fun valetBadgeShownOnlyWhenOn() {
        prefsLoaded { it.firstRunDone = true }
        val off = create().start().resume().visible().get()
        runBackground()
        assertFalse(off.valetBadgeShown())
        assertEquals(View.GONE, off.findViewById<View>(R.id.valet_badge).visibility)
        TestSupport.reset()
        prefsLoaded { it.firstRunDone = true; it.valetOn = true }
        val on = create().start().resume().visible().get()
        runBackground()
        assertTrue(on.valetBadgeShown())
        assertEquals("Valet", on.findViewById<TextView>(R.id.valet_badge).text.toString())
    }

    @Test fun badgeOpensPersonal() {
        prefsLoaded { it.firstRunDone = true; it.valetOn = true }
        val a = create().start().resume().visible().get()
        runBackground()
        shadowOf(app).clearNextStartedActivities()
        a.findViewById<View>(R.id.valet_badge).performClick()
        val started = generateSequence { shadowOf(a).nextStartedActivity }.toList()
        assertTrue(started.any { it.component?.className == PersonalActivity::class.java.name })
    }

    @Test fun valetOffRestoresEverything() {
        HomeActivity.layoutLoader = { _, _ -> HomeLayout(listOf(personCard, clockCard), emptyList()) }
        val p = prefsLoaded { it.firstRunDone = true; it.valetOn = true }
        val c = create().start().resume().visible()
        runBackground()
        assertNull(c.get().findViewById<CardGridView>(R.id.card_area).viewFor("p"))
        p.valetOn = false
        c.recreate() // what onResume does when the prefs version moved (existing behaviour)
        runBackground()
        val a = c.get()
        val grid = a.findViewById<CardGridView>(R.id.card_area)
        assertNotNull(grid.viewFor("p"))
        assertNotNull(grid.viewFor("k"))
        assertFalse(a.valetBadgeShown())
        assertEquals(View.GONE, a.findViewById<View>(R.id.valet_badge).visibility)
    }
}

@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeActivityLandscapeTest : HomeActivityTestBase() {
    override val expectedOrientation = Configuration.ORIENTATION_LANDSCAPE
}

@Config(sdk = [29], qualifiers = "w720dp-h1280dp-port-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeActivityPortraitTest : HomeActivityTestBase() {
    override val expectedOrientation = Configuration.ORIENTATION_PORTRAIT
}
