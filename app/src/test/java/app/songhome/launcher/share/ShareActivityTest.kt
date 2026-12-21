package app.songhome.launcher.share

import android.Manifest
import android.app.AlertDialog
import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Background
import app.songhome.launcher.R
import app.songhome.launcher.SettingsActivity
import app.songhome.launcher.TestSupport
import app.songhome.launcher.settings.Prefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class ShareActivityTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val sync = Executor { r -> Thread(r).apply { start(); join() } }
    private lateinit var stick: File
    private var withStick = true

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        ShareJobs.resetForTest()
        ShareJobs.executor = sync
        stick = File(tmp.root, "ABCD-1234/Android/data/${app.packageName}/files").apply { mkdirs() }
        ShareActivity.volumesFactory = { ctx ->
            ShareVolumes(
                ctx, File(tmp.root, "none"),
                { if (withStick) arrayOf(File(tmp.root, "emulated"), stick) else arrayOf(File(tmp.root, "emulated")) },
                { true }, { true }, describe = { "Test stick" },
            )
        }
        ShareExport.resetForTest()
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit() }
    }

    @After fun tearDown() {
        ShareJobs.resetForTest()
        ShareExport.resetForTest()
        ShareActivity.resetForTest()
        TestSupport.reset()
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun open(): ShareActivity {
        val c = Robolectric.buildActivity(ShareActivity::class.java)
        TestSupport.track(c)
        c.setup()
        TestSupport.idleMain()
        return c.get()
    }

    private fun texts(v: View): List<TextView> =
        if (v is TextView) listOf(v)
        else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    private fun find(a: ShareActivity, text: String) = texts(a.window.decorView).firstOrNull { it.text.toString() == text }
    private fun s(id: Int) = app.getString(id)

    @Test fun rowInSettingsOpensShare() {
        val c = Robolectric.buildActivity(SettingsActivity::class.java)
        TestSupport.track(c)
        c.setup()
        TestSupport.idleMain()
        val label = texts(c.get().window.decorView).first { it.text.toString() == "Themes and backup" }
        val row = label.parent.parent as ViewGroup
        val open = texts(row).first { it.text.toString() == "Open" }
        open.performClick()
        val started = shadowOf(c.get()).nextStartedActivity
        assertEquals(ShareActivity::class.java.name, started.component!!.className)
    }

    @Test fun noUsbShowsMessage() {
        withStick = false
        val a = open()
        assertNotNull(find(a, s(R.string.share_no_usb)))
        assertFalse(find(a, s(R.string.share_save_theme))!!.isEnabled)
        assertFalse(find(a, s(R.string.share_backup_now))!!.isEnabled)
    }

    @Test fun usbLabelShownAndControlsEnabled() {
        val a = open()
        assertNotNull(find(a, "USB: Test stick"))
        assertTrue(find(a, s(R.string.share_save_theme))!!.isEnabled)
        assertTrue(find(a, s(R.string.share_backup_now))!!.isEnabled)
    }

    @Test fun listsShowEmptyTexts() {
        val a = open()
        assertNotNull(find(a, s(R.string.share_no_themes)))
        assertNotNull(find(a, s(R.string.share_no_backups)))
        assertNotNull(find(a, s(R.string.share_themes_on_usb)))
        assertNotNull(find(a, s(R.string.share_backups_on_usb)))
    }

    @Test fun listsFilesFound() {
        io { File(stick, "Blue.songtheme.zip").writeBytes(ByteArray(2048)); File(stick, "SongHome-backup-20261221-0805.songbackup.zip").writeBytes(ByteArray(10)) }
        val a = open()
        assertNotNull(find(a, "Blue"))
        assertNotNull(find(a, "SongHome-backup-20261221-0805"))
        assertNull(find(a, s(R.string.share_no_themes)))
        assertNull(find(a, s(R.string.share_no_backups)))
    }

    @Test fun readPermissionHintWhenNotGranted() {
        assertEquals(View.VISIBLE, find(open(), s(R.string.share_read_permission_hint))!!.visibility)
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        assertEquals(View.GONE, find(open(), s(R.string.share_read_permission_hint))!!.visibility)
    }

    @Test fun controlsDisabledUntilFirstScan() {
        val queue = ArrayList<Runnable>()
        Background.executor = Executor { queue.add(it) }
        val c = Robolectric.buildActivity(ShareActivity::class.java)
        TestSupport.track(c)
        c.setup()
        TestSupport.idleMain()
        val a = c.get()
        assertFalse(find(a, s(R.string.share_save_theme))!!.isEnabled)
        assertFalse(find(a, s(R.string.share_backup_now))!!.isEnabled)
        assertFalse(find(a, s(R.string.share_refresh))!!.isEnabled)
        for (r in queue.toList()) io { r.run() }
        TestSupport.idleMain()
        assertTrue(find(a, s(R.string.share_save_theme))!!.isEnabled)
        assertTrue(find(a, s(R.string.share_refresh))!!.isEnabled)
    }

    private fun dialogField(): Pair<AlertDialog, EditText> {
        val d = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(d.isShowing)
        return d to texts(d.window!!.decorView).filterIsInstance<EditText>().first()
    }

    @Test fun saveThemeFlow() {
        val a = open()
        find(a, s(R.string.share_save_theme))!!.performClick()
        val (d, field) = dialogField()
        assertEquals("My theme", field.text.toString())
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        TestSupport.idleMain()
        assertEquals("Saved to USB: My theme.songtheme.zip", ShadowToast.getTextOfLatestToast())
        assertTrue(File(stick, "My theme.songtheme.zip").isFile)
        assertEquals(emptyList<String>(), stick.list()!!.filter { it.endsWith(".tmp") })
        // the list refreshed and the controls are usable again
        assertNotNull(find(a, "My theme"))
        assertTrue(find(a, s(R.string.share_save_theme))!!.isEnabled)
        assertTrue(ShareJobs.state is ShareJobs.State.Idle)
    }

    @Test fun backupFlow() {
        val a = open()
        find(a, s(R.string.share_backup_now))!!.performClick()
        TestSupport.idleMain()
        val toast = ShadowToast.getTextOfLatestToast()
        assertTrue(toast, toast.startsWith("Saved to USB: SongHome-backup-") && toast.endsWith(".songbackup.zip"))
        assertEquals(1, stick.list()!!.count { it.endsWith(".songbackup.zip") })
    }

    @Test fun rotationKeepsRunningJob() {
        val queued = ArrayList<Runnable>()
        ShareJobs.executor = Executor { queued.add(it) }
        val c = Robolectric.buildActivity(ShareActivity::class.java)
        TestSupport.track(c)
        c.setup()
        TestSupport.idleMain()
        find(c.get(), s(R.string.share_save_theme))!!.performClick()
        dialogField().first.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        TestSupport.idleMain()
        assertEquals(1, queued.size)
        assertNotNull(find(c.get(), "Saving… 0%"))
        assertFalse(find(c.get(), s(R.string.share_save_theme))!!.isEnabled)
        c.recreate()
        TestSupport.idleMain()
        assertNotNull(find(c.get(), "Saving… 0%"))
        assertEquals(1, queued.size)
        assertFalse(ShareJobs.start(ShareJobs.Job(R.string.share_saving) { _, _ -> ShareExport.Result.Failed(R.string.share_busy) }))
    }

    @Test fun busyToastWhenAnotherJobRuns() {
        ShareJobs.executor = Executor { }
        assertTrue(ShareJobs.start(ShareJobs.Job(R.string.share_saving) { _, _ -> ShareExport.Result.Failed(R.string.share_busy) }))
        val a = open()
        assertFalse(find(a, s(R.string.share_backup_now))!!.isEnabled)
    }
}
