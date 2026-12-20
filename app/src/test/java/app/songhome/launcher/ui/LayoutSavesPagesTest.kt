package app.songhome.launcher.ui

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.layout.PageStore
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class LayoutSavesPagesTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val L = Orientation.LANDSCAPE
    private val calls = CopyOnWriteArrayList<String>()
    private val threads = CopyOnWriteArrayList<Boolean>()
    private val empty = HomeLayout(emptyList(), emptyList())
    private val worker = Executors.newSingleThreadExecutor()

    @Before fun setUp() {
        LayoutSaves.resetForTest()
        LayoutSaves.executor = Executor { r -> worker.submit(r).get() }
        fun rec(s: String) { calls.add(s); threads.add(Looper.myLooper() == Looper.getMainLooper()) }
        LayoutSaves.pageWriter = { _, _, id, _ -> rec("savePage($id)") }
        LayoutSaves.manifestWriter = { _, _, ids -> rec("saveManifest($ids)") }
        LayoutSaves.pageDeleter = { _, _, id -> rec("deletePage($id)") }
        LayoutSaves.idDeleter = { _, ids -> rec("deleteIds($ids)") }
    }

    @After fun tearDown() {
        LayoutSaves.resetForTest()
        worker.shutdown()
    }

    @Test fun pagesWriteOffMainInOrder() {
        LayoutSaves.save(app, L, empty, "aaaaaaaa")
        LayoutSaves.saveManifest(app, L, listOf("aaaaaaaa"))
        assertEquals(listOf("savePage(aaaaaaaa)", "saveManifest([aaaaaaaa])"), calls.toList())
        calls.clear()
        LayoutSaves.saveManifest(app, L, emptyList())
        LayoutSaves.deletePage(app, L, "aaaaaaaa", listOf(7))
        assertEquals(listOf("saveManifest([])", "deletePage(aaaaaaaa)", "deleteIds([7])"), calls.toList())
        assertTrue(threads.none { it })
    }

    @Test fun removeOrderIsManifestFileIds() {
        LayoutSaves.saveManifest(app, L, listOf("bbbbbbbb"))
        LayoutSaves.deletePage(app, L, "aaaaaaaa", listOf(3, 4))
        assertEquals(listOf("saveManifest([bbbbbbbb])", "deletePage(aaaaaaaa)", "deleteIds([3, 4])"), calls.toList())
    }

    @Test fun latestPagesWinsOverFile() {
        val l = HomeLayout(emptyList(), listOf("x/y"))
        LayoutSaves.executor = Executor { } // nothing lands
        LayoutSaves.save(app, L, l, "aaaaaaaa")
        LayoutSaves.saveManifest(app, L, listOf("aaaaaaaa"))
        assertEquals(l, LayoutSaves.latest(L, "aaaaaaaa"))
        assertNull(LayoutSaves.latest(L))
        assertEquals(listOf("aaaaaaaa"), LayoutSaves.latestPages(L))
        assertNull(LayoutSaves.latestPages(Orientation.PORTRAIT))
        LayoutSaves.deletePage(app, L, "aaaaaaaa", emptyList())
        assertNull(LayoutSaves.latest(L, "aaaaaaaa"))
    }

    @Test fun mainPageStillUsesWriter() {
        var wrote = 0
        LayoutSaves.writer = { _, _, _ -> wrote++ }
        try {
            LayoutSaves.save(app, L, empty)
            assertEquals(1, wrote)
            assertEquals(PageStore.MAIN, "")
        } finally {
            LayoutSaves.resetForTest()
        }
    }

    @Test fun failedManifestWriteKeepsFileAndIds() {
        LayoutSaves.manifestWriter = { _, _, _ -> throw java.io.IOException("disk full") }
        LayoutSaves.saveManifest(app, L, emptyList())
        LayoutSaves.deletePage(app, L, "aaaaaaaa", listOf(7))
        assertEquals(emptyList<String>(), calls.toList())
    }

    @Test fun failedFileDeleteKeepsIds() {
        LayoutSaves.pageDeleter = { _, _, _ -> throw java.io.IOException("busy") }
        LayoutSaves.saveManifest(app, L, emptyList())
        LayoutSaves.deletePage(app, L, "aaaaaaaa", listOf(7))
        assertEquals(listOf("saveManifest([])"), calls.toList())
    }

    @Test fun idsUsedElsewhereAreNotDeleted() {
        LayoutSaves.referenced = { _, _, _, _, _ -> setOf(7) }
        LayoutSaves.saveManifest(app, L, emptyList())
        LayoutSaves.deletePage(app, L, "aaaaaaaa", listOf(7, 8))
        assertEquals(listOf("saveManifest([])", "deletePage(aaaaaaaa)", "deleteIds([8])"), calls.toList())
    }

    @Test fun unreadablePageKeepsAllIds() {
        LayoutSaves.referenced = { _, _, _, _, _ -> null }
        LayoutSaves.deletePage(app, L, "aaaaaaaa", listOf(7))
        assertEquals(listOf("deletePage(aaaaaaaa)"), calls.toList())
    }
}
