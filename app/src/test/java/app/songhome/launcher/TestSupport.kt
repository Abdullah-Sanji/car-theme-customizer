package app.songhome.launcher

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.media.MediaSource
import app.songhome.launcher.media.NowPlayingState
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import java.util.concurrent.Executor

/** Shared helpers for the Robolectric UI tests. */
object TestSupport {
    /** Background work runs on a real helper thread, synchronously; its posts wait for [idleMain]. */
    fun syncBackground() {
        Background.executor = Executor { r -> Thread(r).apply { start(); join() } }
        app.songhome.launcher.settings.VideoFiles.executor = Background.executor
        app.songhome.launcher.settings.WallpaperFiles.executor = Background.executor
        Background.switchExecutor = Background.executor
    }

    /** Icon pack loads run on a real helper thread, synchronously; the ready callback waits for [idleMain]. */
    fun syncIconPackExecutor() {
        app.songhome.launcher.apps.IconPacks.executor = Executor { r -> Thread(r).apply { start(); join() } }
    }

    /** Waits for the app's own background prefs load, so it cannot overwrite a `Style` value a test sets. */
    fun awaitPrefs(ctx: Context) {
        app.songhome.launcher.settings.Prefs.ensureLoading(ctx)
        val end = System.currentTimeMillis() + 10_000
        while (app.songhome.launcher.settings.Prefs.get(ctx) == null && System.currentTimeMillis() < end) {
            Thread.sleep(10)
            idleMain()
        }
    }

    private val controllers = ArrayList<ActivityController<*>>()

    /** Builds and sets up an activity that [reset] destroys (so its window's resources are released). */
    fun <T : Activity> setUp(cls: Class<T>): ActivityController<T> = track(Robolectric.buildActivity(cls).setup())

    fun <T : Activity> track(c: ActivityController<T>): ActivityController<T> = c.also { controllers.add(it) }

    /** Delivers [action] to the receivers registered for it, as the system would (without Robolectric's broadcast log). */
    fun deliver(ctx: Context, action: String) {
        val app = ctx.applicationContext as android.app.Application
        shadowOf(app).registeredReceivers
            .filter { it.intentFilter.hasAction(action) }
            .forEach { it.broadcastReceiver.onReceive(it.context, Intent(action)) }
    }

    fun reset() {
        controllers.forEach { c ->
            try {
                if (!c.get().isDestroyed) c.destroy()
            } catch (e: RuntimeException) {
                // already gone
            }
        }
        controllers.clear()
        Background.resetForTest()
        HomeActivity.resetForTest()
        EntryActivity.resetForTest()
        AppCatalog.resetForTest()
        app.songhome.launcher.apps.IconPacks.resetForTest()
        app.songhome.launcher.ui.LayoutSaves.resetForTest()
        app.songhome.launcher.settings.Prefs.resetForTest()
        app.songhome.launcher.ui.Style.resetForTest()
        // The in-flight flag is committed on a real thread, finished before the call returns (never on main).
        app.songhome.launcher.settings.Prefs.flagExecutor = Executor { r -> Thread(r).apply { start(); join() } }
        app.songhome.launcher.settings.WallpaperFiles.factory = { app.songhome.launcher.settings.WallpaperFiles() }
        app.songhome.launcher.settings.VideoFiles.resetForTest()
        app.songhome.launcher.settings.WallpaperFiles.resetForTest()
        app.songhome.launcher.ui.VideoBackgroundView.resetForTest()
        app.songhome.launcher.ui.scenes.SceneView.resetForTest()
        app.songhome.launcher.widgets.Widgets.resetForTest()
        app.songhome.launcher.widgets.WidgetAdds.resetForTest()
        app.songhome.launcher.widgets.WidgetCleanup.resetForTest()
        app.songhome.launcher.ui.FolderPanel.dismissAll()
        app.songhome.launcher.apps.Folders.resetForTest()
        app.songhome.launcher.apps.UsageCounts.resetForTest()
        app.songhome.launcher.ui.AppDrawerActivity.resetForTest()
        app.songhome.launcher.settings.Lock.resetForTest()
        app.songhome.launcher.util.Lang.resetForTest()
        app.songhome.launcher.share.ShareJobs.resetForTest()
        app.songhome.launcher.share.ShareVolumes.overrideForTest = null
        app.songhome.launcher.share.ShareSwap.resetForTest()
        app.songhome.launcher.share.ShareImport.resetForTest()
        app.songhome.launcher.share.ShareRecovery.resetForTest()
        app.songhome.launcher.home.HomeButtonGate.resetForTest()
        app.songhome.launcher.home.HomeButtonService.resetForTest()
    }

    /** Writes folders.json as the app would (test setup; the folders load from it). */
    fun writeFolders(ctx: Context, folders: List<app.songhome.launcher.apps.Folder>) {
        offMain { java.io.File(ctx.filesDir, "folders.json").writeText(app.songhome.launcher.apps.Folders.encode(folders)) }
    }

    /** Seeds the launch counts. */
    fun writeUsage(ctx: Context, counts: Map<String, Int>) {
        offMain {
            val e = ctx.getSharedPreferences("songhome_usage", 0).edit()
            counts.forEach { (k, v) -> e.putInt(k, v) }
            e.commit()
        }
    }

    /** Disk work in tests runs on a helper thread (debug StrictMode forbids it on main). */
    fun offMain(block: () -> Unit) {
        var err: Throwable? = null
        Thread { try { block() } catch (t: Throwable) { err = t } }.apply { start(); join() }
        err?.let { throw it }
    }

    fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

    /**
     * Delivers ACTION_PACKAGE_CHANGED for [pkg] to the dynamically registered receivers that want it
     * (what the system does when a component of [pkg] is enabled or disabled), without the console
     * logging of Robolectric's sendBroadcast.
     */
    fun deliverPackageChanged(ctx: Context, pkg: String) {
        val intent = Intent(Intent.ACTION_PACKAGE_CHANGED, android.net.Uri.parse("package:$pkg"))
        val app = ctx.applicationContext as android.app.Application
        shadowOf(app).registeredReceivers
            .filter { it.intentFilter.match(app.contentResolver, intent, false, "test") >= 0 }
            .forEach { it.broadcastReceiver.onReceive(it.context, intent) }
        idleMain()
    }

    /** Installs a package with one launcher activity. */
    fun installApp(ctx: Context, pkg: String, cls: String = "$pkg.Main", label: String = pkg) {
        val spm = shadowOf(ctx.packageManager)
        val appInfo = ApplicationInfo().apply {
            packageName = pkg
            enabled = true
            nonLocalizedLabel = label
        }
        spm.installPackage(PackageInfo().apply {
            packageName = pkg
            applicationInfo = appInfo
        })
        val cn = ComponentName(pkg, cls)
        spm.addOrUpdateActivity(ActivityInfo().apply {
            packageName = pkg
            name = cls
            applicationInfo = appInfo
            nonLocalizedLabel = label
            enabled = true
            exported = true
        })
        spm.addIntentFilterForActivity(cn, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }
}

/** A [MediaSource] the tests drive by hand. */
class FakeMediaSource : MediaSource {
    var listener: ((NowPlayingState) -> Unit)? = null
    var started = 0
    var stopped = 0
    val calls = ArrayList<String>()

    override fun start(listener: (NowPlayingState) -> Unit) { started++; this.listener = listener }
    override fun stop() { stopped++; listener = null }
    override fun playPause() { calls.add("playPause") }
    override fun next() { calls.add("next") }
    override fun previous() { calls.add("previous") }

    fun emit(s: NowPlayingState) = listener!!.invoke(s)
}
