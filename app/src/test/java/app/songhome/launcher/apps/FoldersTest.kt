package app.songhome.launcher.apps

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.ui.LayoutSaves
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class FoldersTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val file get() = File(app.filesDir, "folders.json")
    private val bad get() = File(app.filesDir, "folders.json.bad")

    @Before fun setUp() {
        Folders.resetForTest()
        LayoutSaves.executor = Executor { Thread(it).apply { start(); join() } }
    }

    @After fun tearDown() = TestSupport.reset()

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    @Test fun roundTrip() {
        Folders.setForTest(emptyList())
        val f = Folders.create("Car", "a/a.Main")!!
        Folders.addApp(f.id, "b/b.Main")
        Folders.save(app, Folders.current()!!)
        Folders.resetForTest()
        val loaded = io { Folders.loadBlocking(app) }
        assertEquals(listOf(Folder(f.id, "Car", listOf("a/a.Main", "b/b.Main"))), loaded)
        assertEquals(loaded, Folders.current())
        assertTrue(Regex("^[a-z0-9]{8}$").matches(f.id))
        assertEquals("folder:${f.id}", Folders.ref(f.id))
        assertEquals(f.id, Folders.idOf("folder:${f.id}"))
        assertNull(Folders.idOf("a/a.Main"))
        assertNull(Folders.idOf("folder:"))
    }

    @Test fun noFileIsEmptyAndNotBad() {
        assertEquals(emptyList<Folder>(), io { Folders.loadBlocking(app) })
        assertFalse(io { bad.exists() })
    }

    @Test fun corruptFileKeptAsBad() {
        io { file.writeText("}{ garbage") }
        assertEquals(emptyList<Folder>(), io { Folders.loadBlocking(app) })
        assertEquals("}{ garbage", io { bad.readText() })
        // a later save writes a fresh file and leaves .bad alone
        Folders.create("New", "a/a.Main")
        Folders.save(app, Folders.current()!!)
        assertTrue(io { file.readText() }.contains("\"New\""))
        assertEquals("}{ garbage", io { bad.readText() })
        // a second corrupt file does not overwrite the first copy
        io { file.writeText("other garbage") }
        Folders.resetForTest()
        io { Folders.loadBlocking(app) }
        assertEquals("}{ garbage", io { bad.readText() })
    }

    @Test fun foldersCorruptFileKeptAsBad() {
        io { file.writeText("[1,2,3]") }
        assertEquals(emptyList<Folder>(), io { Folders.loadBlocking(app) })
        assertEquals("[1,2,3]", io { bad.readText() })
    }

    @Test fun damagedFolderSkipped() {
        io { file.writeText(
            """{"folders":[{"id":"abcd1234","name":"Ok","apps":["a/a.Main"]},{"id":5},{"name":"x"},
               {"id":"BAD","name":"y","apps":[]},{"id":"abcd1234","name":"Dup","apps":[]},
               {"id":"zzzz9999","name":"","apps":["b/b.Main",7]}]}"""
        ) }
        val l = io { Folders.loadBlocking(app) }
        assertEquals(listOf("abcd1234", "zzzz9999"), l.map { it.id })
        assertEquals("Folder", l[1].name)
        assertEquals(listOf("b/b.Main"), l[1].apps)
        assertFalse(io { bad.exists() })
    }

    @Test fun limitsEnforced() {
        Folders.setForTest(emptyList())
        val first = Folders.create("  " + "x".repeat(40) + "  ", "a/a.Main")!!
        assertEquals("x".repeat(24), first.name)
        assertEquals("Folder", Folders.create("   ", "a/a.Main")!!.name)
        repeat(18) { assertNotNull(Folders.create("F$it", "a/a.Main")) }
        assertEquals(20, Folders.current()!!.size)
        assertNull(Folders.create("21st", "a/a.Main"))
        // apps: 12 max
        val id = Folders.current()!!.last().id
        for (i in 2..12) assertTrue(Folders.addApp(id, "p$i/p.Main"))
        assertEquals(12, Folders.current()!!.last().apps.size)
        assertFalse(Folders.addApp(id, "p13/p.Main"))
        assertEquals(12, Folders.current()!!.last().apps.size)
        Folders.rename(id, "  y  ")
        assertEquals("y", Folders.current()!!.last().name)
        Folders.rename(id, "")
        assertEquals("Folder", Folders.current()!!.last().name)
    }

    @Test fun appInOneFolderOnly() {
        Folders.setForTest(emptyList())
        val a = Folders.create("A", "x/x.Main")!!
        val b = Folders.create("B", "y/y.Main")!!
        assertTrue(Folders.addApp(b.id, "x/x.Main"))
        val now = Folders.current()!!
        assertEquals(emptyList<String>(), now.first { it.id == a.id }.apps)
        assertEquals(listOf("y/y.Main", "x/x.Main"), now.first { it.id == b.id }.apps)
        Folders.addApp(b.id, "x/x.Main") // already there: no duplicate
        assertEquals(2, Folders.current()!!.first { it.id == b.id }.apps.size)
        Folders.removeApp(b.id, "x/x.Main")
        assertEquals(listOf("y/y.Main"), Folders.current()!!.first { it.id == b.id }.apps)
        Folders.delete(a.id)
        assertEquals(listOf(b.id), Folders.current()!!.map { it.id })
    }

    @Test fun saveIsAtomicOnLayoutThread() {
        val queue = ArrayDeque<Runnable>()
        LayoutSaves.executor = Executor { queue.addLast(it) }
        Folders.setForTest(emptyList())
        Folders.create("One", "a/a.Main")
        Folders.save(app, Folders.current()!!)
        Folders.create("Two", "b/b.Main")
        Folders.save(app, Folders.current()!!)
        // memory first, nothing on disk and nothing written on the calling (main) thread yet
        assertEquals(2, Folders.current()!!.size)
        assertFalse(io { file.exists() })
        assertEquals(2, queue.size)
        val threads = ArrayList<Boolean>()
        while (queue.isNotEmpty()) {
            val r = queue.removeFirst()
            Thread { threads.add(Looper.myLooper() == Looper.getMainLooper()); r.run() }.apply { start(); join() }
        }
        assertFalse(threads.any { it })
        assertFalse(io { File(app.filesDir, "folders.json.tmp").exists() })
        assertEquals(listOf("One", "Two"), io { Folders.loadBlocking(app) }.map { it.name }) // ordered: last save wins
    }

    @Test fun ensureLoadedKeepsInMemoryFoldersOverTheFile() {
        io { Folders.loadBlocking(app) }
        Folders.setForTest(listOf(Folder("abcd1234", "Newer", listOf("a/a.Main")))) // an edit whose write is still queued
        val got = io { Folders.ensureLoaded(app) }
        assertEquals("Newer", got.single().name)
        assertEquals("Newer", Folders.current()!!.single().name)
    }
}
