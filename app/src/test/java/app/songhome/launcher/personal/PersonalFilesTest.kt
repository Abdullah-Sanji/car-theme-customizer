package app.songhome.launcher.personal

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.share.ShareRecovery
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
class PersonalFilesTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val now = 1_000_000_000_000L
    private val hour = 3_600_000L
    private lateinit var files: File

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        PersonalFiles.resetForTest()
        files = io { app.filesDir }
        io { File(files, "people").deleteRecursively(); File(files, "frames").deleteRecursively() }
    }

    @After fun tearDown() { PersonalFiles.resetForTest(); TestSupport.reset() }

    private fun file(path: String, ageHours: Long): File = io {
        val f = File(files, path)
        f.parentFile!!.mkdirs()
        f.writeText("x")
        f.setLastModified(now - ageHours * hour)
        f
    }

    private fun dir(path: String, ageHours: Long): File = io {
        val d = File(files, path)
        File(d, "slide-00.jpg").apply { parentFile!!.mkdirs(); writeText("x") }
        d.setLastModified(now - ageHours * hour)
        d
    }

    private fun loaded(vararg cards: Card) = LayoutStore.Strict.Loaded(HomeLayout(cards.toList(), emptyList()))
    private fun exists(f: File) = io { f.exists() }

    private fun run(layouts: List<LayoutStore.Strict>) {
        PersonalFiles.cleanupOnce(app, { layouts }, now)
        TestSupport.idleMain()
    }

    @Test fun cleanupSkipsWhenAnyLayoutFailed() {
        val p = file("people/aaaaaaaa.jpg", 100)
        val fr = dir("frames/bbbbbbbb", 100)
        val tmp = file("people/cccccccc.tmp", 100)
        run(listOf(loaded(), LayoutStore.Strict.Failed))
        assertTrue(exists(p)); assertTrue(exists(fr)); assertTrue(exists(tmp))
    }

    @Test fun cleanupKeepsReferencedAndRecent() {
        val refPhoto = file("people/aaaaaaaa.jpg", 100)
        val recentPhoto = file("people/bbbbbbbb.jpg", 1)
        val oldPhoto = file("people/cccccccc.jpg", 25)
        val refFrame = dir("frames/aaaaaaaa", 100)
        val recentFrame = dir("frames/bbbbbbbb", 1)
        val oldFrame = dir("frames/cccccccc", 25)
        run(listOf(
            loaded(
                Card("p", CardType.CONTACTS, 0, 0, 3, 1, contacts = listOf(Contact("A", "123", photo = "aaaaaaaa.jpg"))),
                Card("f", CardType.PHOTOS, 3, 0, 2, 2, frame = "aaaaaaaa"),
            ),
        ))
        assertTrue(exists(refPhoto)); assertTrue(exists(recentPhoto)); assertFalse(exists(oldPhoto))
        assertTrue(exists(refFrame)); assertTrue(exists(recentFrame)); assertFalse(exists(oldFrame))
    }

    private fun undoLayout(rel: String, vararg cards: Card) = io {
        val f = File(files, "share/undo/layouts/$rel")
        f.parentFile!!.mkdirs()
        f.writeText(kotlinx.serialization.json.Json.encodeToString(HomeLayout.serializer(), HomeLayout(cards.toList(), emptyList())))
    }

    @Test fun personalFilesKeepUndoReferences() {
        TestSupport.awaitPrefs(app) // the app's own startup recovery has run before the files below exist
        val photo = file("people/aaaaaaaa.jpg", 100)
        val frame = dir("frames/bbbbbbbb", 100)
        val gone = file("people/cccccccc.jpg", 100)
        undoLayout("layout-landscape.json", Card("p", CardType.CONTACTS, 0, 0, 3, 1, contacts = listOf(Contact("A", "1", photo = "aaaaaaaa.jpg"))))
        undoLayout("page-portrait-abcd1234.json", Card("f", CardType.PHOTOS, 0, 0, 2, 2, frame = "bbbbbbbb"))
        run(listOf(loaded())) // the live layouts no longer use them (a theme with layouts stripped them)
        assertTrue(exists(photo)); assertTrue(exists(frame)); assertFalse(exists(gone))
        io { File(files, "share").deleteRecursively() }
    }

    @Test fun personalFilesSkipWhileASwapIsUnfinished() {
        TestSupport.awaitPrefs(app) // the app's own startup recovery has run before the files below exist
        val photo = file("people/aaaaaaaa.jpg", 100)
        io { File(files, "share/undo.new").mkdirs() }
        ShareRecovery.markSwapStarted() // a swap of this process: recovery must not touch it
        run(listOf(loaded()))
        assertTrue(exists(photo))
        io { File(files, "share").deleteRecursively() }
    }

    @Test fun staleTmpdirRemoved() {
        val stale = dir("frames/dddddddd.tmpdir", 30)
        val active = dir("frames/eeeeeeee.tmpdir", 0)
        run(listOf(loaded()))
        assertFalse(exists(stale)); assertTrue(exists(active))
    }

    @Test fun staleTmpFilesRemoved() {
        val oldP = file("people/aaaaaaaa.tmp", 30)
        val newP = file("people/bbbbbbbb.tmp", 1)
        val oldF = file("frames/cccccccc.tmp", 30)
        val unreferencedJpg = file("people/dddddddd.jpg", 30)
        run(listOf(loaded()))
        assertFalse(exists(oldP)); assertTrue(exists(newP)); assertFalse(exists(oldF)); assertFalse(exists(unreferencedJpg))
    }

    @Test fun ignoresForeignNames() {
        val odd = file("people/notes.txt", 100)
        val oddDir = dir("frames/Not-Ours", 100)
        run(listOf(loaded()))
        assertTrue(exists(odd)); assertTrue(exists(oddDir))
    }

    @Test fun runsOncePerProcess() {
        val p = file("people/aaaaaaaa.jpg", 100)
        var calls = 0
        PersonalFiles.cleanupOnce(app, { calls++; listOf(loaded(Card("p", CardType.CONTACTS, 0, 0, 3, 1, contacts = listOf(Contact("A", "1", photo = "aaaaaaaa.jpg"))))) }, now)
        TestSupport.idleMain()
        PersonalFiles.cleanupOnce(app, { calls++; emptyList() }, now)
        TestSupport.idleMain()
        assertEquals(1, calls)
        assertTrue(exists(p))
    }

    @Test fun runsOffMain() {
        var onMain: Boolean? = null
        PersonalFiles.cleanupOnce(app, {
            onMain = android.os.Looper.getMainLooper().thread === Thread.currentThread()
            emptyList()
        }, now)
        TestSupport.idleMain()
        assertEquals(false, onMain)
    }

    @Test fun referencesAcrossPagesAndOrientations() {
        val photo = file("people/aaaaaaaa.jpg", 100)
        val frame = dir("frames/bbbbbbbb", 100)
        val land = loaded(Card("a", CardType.CLOCK, 0, 0, 2, 2))
        val page3 = loaded(Card("p", CardType.CONTACTS, 0, 0, 3, 1, contacts = listOf(Contact("A", "1", photo = "aaaaaaaa.jpg"))))
        val portrait3 = loaded(Card("f", CardType.PHOTOS, 0, 0, 2, 2, frame = "bbbbbbbb"))
        run(listOf(land, land, page3, portrait3))
        assertTrue(exists(photo)); assertTrue(exists(frame))
        val (photos, frames) = PersonalFiles.referenced(listOf(land, page3, portrait3))
        assertEquals(setOf("aaaaaaaa.jpg"), photos)
        assertEquals(setOf("bbbbbbbb"), frames)
    }
}
