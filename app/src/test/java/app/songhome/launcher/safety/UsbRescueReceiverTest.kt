package app.songhome.launcher.safety

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class UsbRescueReceiverTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var thread: HandlerThread
    private lateinit var receiver: UsbRescueReceiver
    private val mounted = Intent(Intent.ACTION_MEDIA_MOUNTED, Uri.parse("file:///storage/ABCD-1234"))

    private fun notifications() =
        shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    private fun deliver() {
        receiver.onReceive(app, mounted)
        shadowOf(thread.looper).idle()
    }

    @Before fun setUp() {
        UsbRescue.resetForTest()
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        RescueScanner.factory = { RescueScanner(tmp.root) }
        thread = HandlerThread("test-guard").apply { start() }
        receiver = UsbRescueReceiver(Handler(thread.looper))
    }

    @After fun tearDown() {
        RescueScanner.factory = { RescueScanner() }
        thread.quitSafely()
    }

    private fun plantFile() {
        File(tmp.root, "ABCD-1234").mkdirs()
        File(tmp.root, "ABCD-1234/RESTORE_BYD_HOME.txt").writeText("x")
    }

    @Test fun mountWithRescueFileHandsBack() {
        plantFile()
        deliver()
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
        assertEquals(1, notifications().size)
    }

    @Test fun mountWithoutFileDoesNothing() {
        File(tmp.root, "ABCD-1234").mkdirs()
        deliver()
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
        assertEquals(0, notifications().size)
    }

    @Test fun alreadyHandedBackDoesNotNotifyTwice() {
        plantFile()
        deliver()
        deliver()
        assertEquals(1, notifications().size)
    }

    @Test fun missingPermissionFindsNothingAndDoesNotCrash() {
        shadowOf(app).denyPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        plantFile()
        deliver()
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
    }

    @Test fun otherActionsAreIgnored() {
        plantFile()
        receiver.onReceive(app, Intent(Intent.ACTION_MEDIA_EJECT))
        shadowOf(thread.looper).idle()
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
    }
}
