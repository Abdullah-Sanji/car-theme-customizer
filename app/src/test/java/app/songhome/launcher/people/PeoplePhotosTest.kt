package app.songhome.launcher.people

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PeoplePhotosTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private val filesDir: File by lazy { io { app.filesDir } }

    @Before fun setUp() { PeoplePhotos.resetForTest(); io { File(filesDir, "people").deleteRecursively() } }
    @After fun tearDown() { PeoplePhotos.resetForTest(); TestSupport.reset() }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun picture(name: String, w: Int, h: Int, jpeg: Boolean): File = io {
        val f = File(tmp.root, name)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3366AA.toInt()) }
        f.outputStream().use { b.compress(if (jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 90, it) }
        f
    }

    private fun peopleFiles() = io { File(filesDir, "people").list()?.toList().orEmpty() }

    @Test fun importsSquare192Jpeg() {
        val name = io { PeoplePhotos.import(app, picture("big.png", 3000, 2000, jpeg = false).path) }!!
        assertTrue(name, Regex("^[a-z0-9]{8}\\.jpg$").matches(name))
        val f = File(File(filesDir, "people"), name)
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        io { BitmapFactory.decodeFile(f.path, o) }
        assertEquals(192 to 192, o.outWidth to o.outHeight)
        assertEquals("image/jpeg", o.outMimeType)
        assertEquals(listOf(name), peopleFiles())
    }

    @Test fun smallPictureIsScaledUpToSquare() {
        val name = io { PeoplePhotos.import(app, picture("s.jpg", 100, 60, jpeg = true).path) }!!
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        io { BitmapFactory.decodeFile(File(File(filesDir, "people"), name).path, o) }
        assertEquals(192 to 192, o.outWidth to o.outHeight)
    }

    @Test fun exifRotated() {
        // 400x200 with orientation 6 (turn 90 cw) is a 200x400 portrait: the square is cut from that.
        val f = picture("r.jpg", 400, 200, jpeg = true)
        io { ExifInterface(f.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "6"); saveAttributes() } }
        val seen = ArrayList<Int>()
        PeoplePhotos.rotationSeam = { seen.add(it) }
        val name = io { PeoplePhotos.import(app, f.path) }
        assertNotNull(name)
        assertEquals(listOf(90), seen)
    }

    @Test fun badFileReturnsNull() {
        val junk = io { File(tmp.root, "junk.jpg").apply { writeText("not a picture at all, not at all") } }
        assertNull(io { PeoplePhotos.import(app, junk.path) })
        assertNull(io { PeoplePhotos.import(app, File(tmp.root, "missing.jpg").path) })
        assertTrue(peopleFiles().isEmpty())
    }

    @Test fun importRunsOffMain() {
        val src = picture("a.jpg", 300, 300, jpeg = true)
        assertThrows(IllegalStateException::class.java) { PeoplePhotos.import(app, src.path) } // the test thread is main
        var onMain: Boolean? = null
        PeoplePhotos.threadSeam = { onMain = it }
        assertNotNull(io { PeoplePhotos.import(app, src.path) })
        assertEquals(false, onMain)
    }

    @Test fun atomicTempThenRename() {
        val src = picture("a.jpg", 300, 300, jpeg = true)
        PeoplePhotos.writeSeam = { file, _ -> file.writeText("partial"); throw java.io.IOException("disk full") }
        assertNull(io { PeoplePhotos.import(app, src.path) })
        assertTrue("no partial file left: ${peopleFiles()}", peopleFiles().isEmpty())
        PeoplePhotos.writeSeam = null
        val name = io { PeoplePhotos.import(app, src.path) }!!
        assertEquals(listOf(name), peopleFiles()) // no .tmp either
    }

    @Test fun loadDecodesOffMainAndCaches() {
        val name = io { PeoplePhotos.import(app, picture("a.jpg", 300, 300, jpeg = true).path) }!!
        TestSupport.syncBackground()
        var got: Bitmap? = null
        PeoplePhotos.load(app, name, 96) { got = it }
        TestSupport.idleMain()
        assertNotNull(got)
        io { File(File(filesDir, "people"), name).delete() }
        var again: Bitmap? = null
        PeoplePhotos.load(app, name, 96) { again = it }
        TestSupport.idleMain()
        assertNotNull("served from the cache", again)
    }

    @Test fun loadRejectsOddNames() {
        TestSupport.syncBackground()
        var called = false
        var got: Bitmap? = null
        PeoplePhotos.load(app, "../../x.jpg", 96) { called = true; got = it }
        TestSupport.idleMain()
        assertTrue(called)
        assertNull(got)
    }
}
