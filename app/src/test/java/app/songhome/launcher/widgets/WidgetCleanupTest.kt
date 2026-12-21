package app.songhome.launcher.widgets

import android.app.Application
import android.content.ComponentName
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.layout.PageStore
import app.songhome.launcher.ui.LayoutSaves
import app.songhome.launcher.share.ShareRecovery
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class WidgetCleanupTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val fake = FakeWidgetBackend()

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        io { File(app.filesDir, "layouts").deleteRecursively() }
    }

    @After fun tearDown() {
        assertEquals(emptyList<String>(), fake.wrongThread)
        TestSupport.reset()
        io { File(app.filesDir, "layouts").deleteRecursively() }
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun widgets(vararg ids: Int) = HomeLayout(
        cards = ids.mapIndexed { i, id -> Card("w$i", CardType.WIDGET, i * 2, 0, 2, 2, widgetId = id, provider = "a/.B") },
        dock = emptyList(),
    )

    private fun run(land: LayoutStore.Strict, port: LayoutStore.Strict) {
        WidgetCleanup.runOnce(app, fake) { listOf(land, port) }
        TestSupport.idleMain()
    }

    @Test fun deletesUnreferencedIds() {
        fake.hostIds = intArrayOf(3, 4, 5)
        run(LayoutStore.Strict.Loaded(widgets(3)), LayoutStore.Strict.Loaded(widgets(5)))
        assertEquals(listOf(4), fake.deleted)
    }

    @Test fun cleanupKeepsPendingAndReferencedIds() {
        fake.hostIds = intArrayOf(3, 4, 5)
        WidgetAdds.pending = WidgetAdds.Pending(4, ComponentName("a", "a.B"), Orientation.LANDSCAPE, false)
        run(LayoutStore.Strict.Loaded(widgets(3)), LayoutStore.Strict.Loaded(widgets(5)))
        assertEquals(emptyList<Int>(), fake.deleted)
    }

    @Test fun cleanupSkipsWhileAnIdIsBeingAllocated() {
        fake.hostIds = intArrayOf(3, 4)
        WidgetAdds.allocating = true
        run(LayoutStore.Strict.Absent, LayoutStore.Strict.Absent)
        assertEquals(emptyList<Int>(), fake.deleted)
    }

    @Test fun cleanupSkipsWhenALayoutFailsToLoad() {
        fake.hostIds = intArrayOf(3, 4, 5)
        run(LayoutStore.Strict.Loaded(widgets(3)), LayoutStore.Strict.Failed)
        assertEquals(emptyList<Int>(), fake.deleted)
    }

    @Test fun cleanupKeepsIdsOnExtraPages() {
        io {
            val dir = File(app.filesDir, "layouts").apply { mkdirs() }
            LayoutStore(dir).save(Orientation.LANDSCAPE, widgets(1))
            PageStore(dir).saveManifest(Orientation.LANDSCAPE, listOf("aaaaaaaa"))
            PageStore(dir).savePage(Orientation.LANDSCAPE, "aaaaaaaa", widgets(9))
        }
        fake.hostIds = intArrayOf(1, 9, 11)
        WidgetCleanup.runOnce(app, fake)
        TestSupport.idleMain()
        assertEquals(listOf(11), fake.deleted)
    }

    @Test fun idsInUndoAreKept() {
        io {
            val dir = File(app.filesDir, "layouts").apply { mkdirs() }
            LayoutStore(dir).save(Orientation.LANDSCAPE, widgets(1))
            val undo = File(app.filesDir, "share/undo/layouts").apply { mkdirs() }
            LayoutStore(undo).save(Orientation.LANDSCAPE, widgets(5))
            PageStore(undo).saveManifest(Orientation.PORTRAIT, listOf("bbbbbbbb"))
            PageStore(undo).savePage(Orientation.PORTRAIT, "bbbbbbbb", widgets(6))
        }
        fake.hostIds = intArrayOf(1, 5, 6, 11)
        WidgetCleanup.runOnce(app, fake)
        TestSupport.idleMain()
        assertEquals(listOf(11), fake.deleted)
        io { File(app.filesDir, "share").deleteRecursively() }
    }

    @Test fun cleanupKeepsIdsOfAnInterruptedSwap() {
        TestSupport.awaitPrefs(app) // the app's own startup recovery has run before the files below exist
        io {
            val dir = File(app.filesDir, "layouts").apply { mkdirs() }
            LayoutStore(dir).save(Orientation.LANDSCAPE, widgets(0)) // the applied theme: placeholders only
            val undoNew = File(app.filesDir, "share/undo.new/layouts").apply { mkdirs() }
            LayoutStore(undoNew).save(Orientation.LANDSCAPE, widgets(7)) // the car's own layout, not in undo/ yet
            File(app.filesDir, "share/journal.json").writeText("""{"op":"apply","staging":"staging-1","state":"prefs-done","targets":[],"staged":[]}""")
        }
        fake.hostIds = intArrayOf(7, 11)
        ShareRecovery.markSwapStarted() // the swap is still running in this process
        WidgetCleanup.runOnce(app, fake)
        TestSupport.idleMain()
        assertEquals(emptyList<Int>(), fake.deleted)
        io { File(app.filesDir, "share").deleteRecursively() }
    }

    @Test fun cleanupRunsRecoveryFirst() {
        TestSupport.awaitPrefs(app) // the app's own startup recovery has run before the files below exist
        io {
            val dir = File(app.filesDir, "layouts").apply { mkdirs() }
            LayoutStore(dir).save(Orientation.LANDSCAPE, widgets(0))
            val undoNew = File(app.filesDir, "share/undo.new/layouts").apply { mkdirs() }
            LayoutStore(undoNew).save(Orientation.LANDSCAPE, widgets(7))
            File(app.filesDir, "share/journal.json").writeText("""{"op":"apply","staging":"staging-1","state":"prefs-done","targets":[],"staged":[]}""")
        }
        fake.hostIds = intArrayOf(7, 11)
        ShareRecovery.resetForTest() // a new process (the app's own prefs load may have run recovery before the files existed)
        WidgetCleanup.runOnce(app, fake) // a new process: recovery finishes the swap (undo.new -> undo) before cleanup reads
        TestSupport.idleMain()
        val left = io { File(app.filesDir, "share").walkTopDown().map { it.relativeTo(app.filesDir).path }.toList() }
        assertEquals(left.toString(), listOf(11), fake.deleted)
        assertTrue(io { File(app.filesDir, "share/undo/layouts/layout-landscape.json").isFile })
        io { File(app.filesDir, "share").deleteRecursively() }
    }

    @Test fun unreadableUndoLayoutKeepsEverything() {
        io {
            val undo = File(app.filesDir, "share/undo/layouts").apply { mkdirs() }
            File(undo, "layout-landscape.json").writeText("{broken")
        }
        fake.hostIds = intArrayOf(11)
        WidgetCleanup.runOnce(app, fake)
        TestSupport.idleMain()
        assertEquals(emptyList<Int>(), fake.deleted)
        io { File(app.filesDir, "share").deleteRecursively() }
    }

    @Test fun cleanupSkipsWhenAnyPageFailed() {
        io {
            val dir = File(app.filesDir, "layouts").apply { mkdirs() }
            PageStore(dir).saveManifest(Orientation.PORTRAIT, listOf("cccccccc"))
            File(dir, "page-portrait-cccccccc.json").writeText("{broken")
        }
        fake.hostIds = intArrayOf(1, 11)
        WidgetCleanup.runOnce(app, fake)
        TestSupport.idleMain()
        assertEquals(emptyList<Int>(), fake.deleted)
    }

    @Test fun absentLayoutsCountAsNoWidgets() {
        fake.hostIds = intArrayOf(7)
        run(LayoutStore.Strict.Absent, LayoutStore.Strict.Absent)
        assertEquals(listOf(7), fake.deleted)
    }

    @Test fun runsOncePerProcess() {
        fake.hostIds = intArrayOf(7)
        run(LayoutStore.Strict.Absent, LayoutStore.Strict.Absent)
        fake.hostIds = intArrayOf(8)
        run(LayoutStore.Strict.Absent, LayoutStore.Strict.Absent)
        assertEquals(listOf(7), fake.deleted)
    }

    @Test fun prefersInMemoryLatestLayout() {
        io { LayoutStore(File(app.filesDir, "layouts")).save(Orientation.LANDSCAPE, widgets(1)) }
        LayoutSaves.executor = java.util.concurrent.Executor { } // the write never lands
        LayoutSaves.save(app, Orientation.LANDSCAPE, widgets(9))
        fake.hostIds = intArrayOf(1, 9)
        WidgetCleanup.runOnce(app, fake)
        TestSupport.idleMain()
        assertEquals(listOf(1), fake.deleted)
    }

    @Test fun defaultLoaderReadsFilesAndSkipsOnABrokenFile() {
        io {
            val dir = File(app.filesDir, "layouts").apply { mkdirs() }
            LayoutStore(dir).save(Orientation.LANDSCAPE, widgets(2))
            File(dir, "layout-portrait.json").writeText("{broken")
        }
        fake.hostIds = intArrayOf(2, 3)
        WidgetCleanup.runOnce(app, fake)
        TestSupport.idleMain()
        assertEquals(emptyList<Int>(), fake.deleted)
    }
}
