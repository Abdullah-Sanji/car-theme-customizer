package app.songhome.launcher.share

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class ShareVolumesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val pkg = app.packageName

    @Before fun setUp() { ShareVolumes.overrideForTest = null }
    @After fun tearDown() { ShareVolumes.overrideForTest = null }

    private fun <T> off(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun primary() = File(tmp.root, "emulated/0/Android/data/$pkg/files").apply { mkdirs() }
    private fun stick(name: String = "ABCD-1234") = File(tmp.root, "$name/Android/data/$pkg/files").apply { mkdirs() }

    private fun volumes(
        dirs: List<File?>,
        root: File = File(tmp.root, "no-storage-root"),
        removable: (File) -> Boolean = { true },
        mounted: (File) -> Boolean = { true },
    ) = ShareVolumes(app, root, { dirs.toTypedArray() }, removable, mounted, describe = { null })

    private fun touch(f: File, modified: Long = 1_000_000L, size: Int = 3): File {
        f.parentFile!!.mkdirs()
        f.writeBytes(ByteArray(size))
        f.setLastModified(modified)
        return f
    }

    @Test fun removableAppDirsListed() {
        val s = stick()
        val out = off { volumes(listOf(primary(), s, null)).writableDirs() }
        assertEquals(1, out.size)
        assertEquals(s, out[0].dir)
        assertEquals("ABCD-1234", out[0].label)
    }

    @Test fun nonRemovableAndUnmountedSkipped() {
        val a = stick("AAAA-0001")
        val b = stick("BBBB-0002")
        val c = stick("CCCC-0003")
        val out = off {
            volumes(listOf(primary(), a, b, c), removable = { it != a }, mounted = { it != b }).writableDirs()
        }
        assertEquals(listOf(c), out.map { it.dir })
    }

    @Test fun fallbackProbesStorageRoot() {
        val root = File(tmp.root, "storage").apply { mkdirs() }
        File(root, "emulated").mkdirs()
        File(root, "self").mkdirs()
        File(root, "ABCD").mkdirs()
        val out = off { volumes(listOf(primary()), root = root).writableDirs() }
        val expected = File(root, "ABCD/Android/data/$pkg/files")
        assertEquals(listOf(expected), out.map { it.dir })
        assertTrue(expected.isDirectory)
        assertEquals("no probe file left", emptyList<String>(), expected.list()!!.toList())
        assertFalse(File(root, "emulated/Android").exists())
    }

    @Test fun noneWhenNothingWritable() {
        assertEquals(emptyList<UsbDir>(), off { volumes(emptyList()).writableDirs() })
        assertEquals(emptyList<UsbDir>(), off { volumes(listOf(primary())).writableDirs() })
    }

    @Test fun overrideForTestWins() {
        val d = tmp.newFolder("override")
        ShareVolumes.overrideForTest = d
        assertEquals(listOf(d), off { volumes(emptyList()).writableDirs() }.map { it.dir })
    }

    @Test fun listsThemesFromAppDirRootAndSongHomeFolder() {
        val s = stick()
        val root = File(tmp.root, "ABCD-1234")
        touch(File(s, "a.songtheme.zip"), 3_000)
        touch(File(root, "b.songtheme.zip"), 2_000)
        touch(File(root, "SongHome/c.songtheme.zip"), 1_000)
        val v = volumes(listOf(primary(), s))
        val all = off { v.listFiles(ShareVolumes.Kind.THEME, true) }
        assertEquals(listOf("a.songtheme.zip", "b.songtheme.zip", "c.songtheme.zip"), all.map { it.name })
        val appOnly = off { v.listFiles(ShareVolumes.Kind.THEME, false) }
        assertEquals(listOf("a.songtheme.zip"), appOnly.map { it.name })
    }

    @Test fun listCappedAt50NewestFirst() {
        val s = stick()
        for (i in 1..60) touch(File(s, "t$i.songtheme.zip"), 1_000L * i)
        val out = off { volumes(listOf(primary(), s)).listFiles(ShareVolumes.Kind.THEME, false) }
        assertEquals(ShareVolumes.MAX_LISTED, out.size)
        assertEquals("t60.songtheme.zip", out.first().name)
        assertEquals("t11.songtheme.zip", out.last().name)
    }

    @Test fun ignoresOtherSuffixesAndDirs() {
        val s = stick()
        touch(File(s, "x.songtheme.zip.tmp"))
        touch(File(s, "y.zip"))
        touch(File(s, "z.songbackup.zip"))
        File(s, "dir.songtheme.zip").mkdirs()
        touch(File(s, ".hidden.songtheme.zip"))
        touch(File(s, "OK.SONGTHEME.ZIP"))
        val v = volumes(listOf(primary(), s))
        assertEquals(listOf("OK.SONGTHEME.ZIP"), off { v.listFiles(ShareVolumes.Kind.THEME, false) }.map { it.name })
        assertEquals(listOf("z.songbackup.zip"), off { v.listFiles(ShareVolumes.Kind.BACKUP, false) }.map { it.name })
    }

    @Test fun dedupsCanonicalPaths() {
        val s = stick()
        touch(File(s, "a.songtheme.zip"))
        // the same stick listed twice, once through a ".." path
        val twice = File(s, "../files")
        val out = off { volumes(listOf(primary(), s, twice)).listFiles(ShareVolumes.Kind.THEME, false) }
        assertEquals(1, out.size)
    }

    @Test fun writableDirsRunsOffMain() {
        try {
            volumes(emptyList()).writableDirs()
            fail("expected a main-thread refusal")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("main"))
        }
    }
}
