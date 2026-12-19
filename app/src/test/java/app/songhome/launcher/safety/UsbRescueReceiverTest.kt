package app.songhome.launcher.safety

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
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
    private val receiver = UsbRescueReceiver()
    private val queued = ArrayList<Pair<Long, () -> Unit>>()
    private val mounted = Intent(Intent.ACTION_MEDIA_MOUNTED, Uri.parse("file:///storage/ABCD-1234"))

    private fun notifications() =
        shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    private fun deliver() {
        receiver.onReceive(app, mounted)
        runQueued()
    }

    /** Runs scheduled attempts in order until none are left (the delays themselves are not slept). */
    private fun runQueued() {
        while (queued.isNotEmpty()) queued.removeAt(0).second.invoke()
    }

    @Before fun setUp() {
        UsbRescue.resetForTest()
        shadowOf(app).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE)
        RescueScanner.factory = { RescueScanner(tmp.root) }
        queued.clear()
        UsbRescueReceiver.scheduler = { d, t -> queued.add(d to t) }
    }

    @After fun tearDown() {
        RescueScanner.factory = { RescueScanner() }
        UsbRescueReceiver.scheduler = { d, t -> }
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
        runQueued()
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
    }

    @Test fun fileAppearingLateIsFoundOnRetry() {
        File(tmp.root, "ABCD-1234").mkdirs()
        receiver.onReceive(app, mounted)
        assertEquals(listOf(0L), queued.map { it.first })
        queued.removeAt(0).second.invoke() // first scan: nothing yet
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
        assertEquals("retry after 2 s", listOf(2_000L), queued.map { it.first })
        plantFile()
        queued.removeAt(0).second.invoke()
        assertFalse(HomeSwitch.isOurHomeEnabled(app))
        assertTrue("stops after the first hit", queued.isEmpty())
    }

    @Test fun retriesAtTwoAndThreeMoreSecondsThenGivesUp() {
        File(tmp.root, "ABCD-1234").mkdirs()
        receiver.onReceive(app, mounted)
        val delays = ArrayList<Long>()
        while (queued.isNotEmpty()) { val (d, t) = queued.removeAt(0); delays.add(d); t() }
        assertEquals(listOf(0L, 2_000L, 3_000L), delays) // cumulative 0, 2, 5 s
        assertTrue(HomeSwitch.isOurHomeEnabled(app))
    }
}
