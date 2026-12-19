package app.songhome.launcher.safety

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class RescueScannerTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun vol(name: String) = File(tmp.root, name).also { it.mkdirs() }

    @Test fun findsFileAtVolumeRoot() {
        val f = File(vol("ABCD-1234"), "RESTORE_BYD_HOME.txt").also { it.writeText("x") }
        assertEquals(f, RescueScanner(tmp.root).findRescueFile())
    }

    @Test fun matchesCaseInsensitively() {
        File(vol("ABCD-1234"), "restore_byd_home.TXT").writeText("x")
        assertNotNull(RescueScanner(tmp.root).findRescueFile())
    }

    @Test fun ignoresEmulatedAndSelf() {
        File(vol("emulated"), "RESTORE_BYD_HOME.txt").writeText("x")
        File(vol("self"), "RESTORE_BYD_HOME.txt").writeText("x")
        assertNull(RescueScanner(tmp.root).findRescueFile())
    }

    @Test fun ignoresFileInSubfolder() {
        File(vol("ABCD-1234"), "sub").mkdirs()
        File(tmp.root, "ABCD-1234/sub/RESTORE_BYD_HOME.txt").writeText("x")
        assertNull(RescueScanner(tmp.root).findRescueFile())
    }

    @Test fun unreadableRootIsSkippedNotFatal() {
        // Tests run as root, so chmod can't hide a dir: a File whose listFiles() returns null instead.
        val bad = object : File(tmp.root, "BAD-0001") {
            override fun isDirectory() = true
            override fun listFiles(): Array<File>? = null
        }
        val good = File(vol("GOOD-0002"), "RESTORE_BYD_HOME.txt").also { it.writeText("x") }
        val root = object : File(tmp.root.path) {
            override fun listFiles(): Array<File> = arrayOf(bad, File(tmp.root, "GOOD-0002"))
        }
        assertEquals(good, RescueScanner(root).findRescueFile())
        val onlyBad = object : File(tmp.root.path) {
            override fun listFiles(): Array<File> = arrayOf(bad)
        }
        assertNull(RescueScanner(onlyBad).findRescueFile())
        val unreadableRoot = object : File(tmp.root.path) {
            override fun listFiles(): Array<File>? = null
        }
        assertNull(RescueScanner(unreadableRoot).findRescueFile())
    }
}
