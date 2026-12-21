package app.songhome.launcher.photos

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.settings.Slideshow
import app.songhome.launcher.settings.WallpaperFiles
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoFrameEditActivityTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var ctl: ActivityController<PhotoFrameEditActivity>
    private val threads = ArrayList<Thread>()

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun jpeg(f: File) = io {
        f.parentFile!!.mkdirs()
        val b = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    private fun framesRoot() = File(io { app.filesDir }, "frames")

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        io { framesRoot().deleteRecursively() }
        val pictures = File(tmp.root, "pictures")
        repeat(3) { jpeg(File(pictures, "trip/p$it.jpg")) }
        jpeg(File(pictures, "tiny/only.jpg"))
        WallpaperFiles.factory = { WallpaperFiles(File(tmp.root, "storage"), pictures) }
        // The copy runs on a real thread, one at a time, finished before the call returns unless a test blocks it.
        PhotoFrameEditActivity.executor = Executor { r -> Thread(r).also { threads.add(it) }.start() }
    }

    @After fun tearDown() {
        threads.forEach { it.join(5000) }
        PhotoFrameEditActivity.resetForTest()
        TestSupport.reset()
    }

    private fun joinAll() { threads.forEach { it.join(5000) }; TestSupport.idleMain() }

    private fun open(frame: String = "", seconds: Int = 0): PhotoFrameEditActivity {
        val i = Intent(app, PhotoFrameEditActivity::class.java)
            .putExtra(PhotoFrameEditActivity.EXTRA_FRAME, frame)
            .putExtra(PhotoFrameEditActivity.EXTRA_SECONDS, seconds)
            .putExtra(PhotoFrameEditActivity.EXTRA_CARD_ID, "pf")
            .putExtra(PhotoFrameEditActivity.EXTRA_ORIENTATION, "LANDSCAPE")
        ctl = TestSupport.track(Robolectric.buildActivity(PhotoFrameEditActivity::class.java, i).setup())
        TestSupport.idleMain()
        return ctl.get()
    }

    private fun chip(a: PhotoFrameEditActivity, label: String) = a.chipsForTest().first { it.text.toString() == label }

    @Test fun listsFolders() {
        val a = open()
        a.chooseButton.performClick()
        TestSupport.idleMain()
        assertEquals(listOf("trip"), a.foldersForTest())
    }

    @Test fun copyShowsProgressThenCount() {
        val reached = CountDownLatch(1)
        val go = CountDownLatch(1)
        PhotoFrameEditActivity.progressSeam = { done, _ ->
            if (done == 1) { reached.countDown(); go.await(5, TimeUnit.SECONDS) }
        }
        val a = open()
        a.chooseButton.performClick(); TestSupport.idleMain()
        a.folderRowsForTest()[0].performClick()
        assertTrue(reached.await(5, TimeUnit.SECONDS))
        TestSupport.idleMain()
        assertEquals("Copying 1 of 3…", a.statusText())
        go.countDown()
        joinAll()
        assertEquals("3 photos", a.statusText())
    }

    @Test fun fewerThanTwoShowsNoUsable() {
        val pictures = File(tmp.root, "pictures")
        io { File(pictures, "mixed").mkdirs(); File(pictures, "mixed/a.jpg").writeText("junk"); File(pictures, "mixed/b.jpg").writeText("junk"); File(pictures, "mixed/c.jpg").also { jpeg(it) } }
        val a = open()
        a.chooseButton.performClick(); TestSupport.idleMain()
        val i = a.foldersForTest().indexOf("mixed")
        a.folderRowsForTest()[i].performClick()
        joinAll()
        assertEquals(app.getString(Slideshow.NO_USABLE), a.statusText())
        assertEquals(emptyList<String>(), io { framesRoot().list()?.toList() ?: emptyList() })
    }

    @Test fun cancelledFrameImportLeavesNoFolder() {
        val reached = CountDownLatch(1)
        val go = CountDownLatch(1)
        PhotoFrameEditActivity.progressSeam = { done, _ ->
            if (done == 1) { reached.countDown(); go.await(5, TimeUnit.SECONDS) }
        }
        val a = open()
        a.chooseButton.performClick(); TestSupport.idleMain()
        a.folderRowsForTest()[0].performClick()
        assertTrue(reached.await(5, TimeUnit.SECONDS))
        a.onBackPressed()
        go.countDown()
        joinAll()
        assertEquals(emptyList<String>(), io { framesRoot().list()?.toList() ?: emptyList() })
        assertEquals(Activity.RESULT_CANCELED, shadowOf(a).resultCode)
    }

    @Test fun saveReturnsFrameAndSeconds() {
        val a = open()
        a.chooseButton.performClick(); TestSupport.idleMain()
        a.folderRowsForTest()[0].performClick()
        joinAll()
        chip(a, "30 s").performClick()
        a.saveButton.performClick()
        val r = shadowOf(a).resultIntent
        assertEquals(Activity.RESULT_OK, shadowOf(a).resultCode)
        val id = r.getStringExtra(PhotoFrameEditActivity.EXTRA_FRAME)!!
        assertTrue(Regex("^[a-z0-9]{8}$").matches(id))
        assertEquals(30, r.getIntExtra(PhotoFrameEditActivity.EXTRA_SECONDS, 0))
        assertEquals("pf", r.getStringExtra(PhotoFrameEditActivity.EXTRA_CARD_ID))
        assertEquals("LANDSCAPE", r.getStringExtra(PhotoFrameEditActivity.EXTRA_ORIENTATION))
        assertEquals(3, io { PhotoFrames.slides(app, id).size })
    }

    @Test fun saveWithoutNewFolderKeepsOldId() {
        val a = open(frame = "abcd1234", seconds = 300)
        a.saveButton.performClick()
        val r = shadowOf(a).resultIntent
        assertEquals("abcd1234", r.getStringExtra(PhotoFrameEditActivity.EXTRA_FRAME))
        assertEquals(300, r.getIntExtra(PhotoFrameEditActivity.EXTRA_SECONDS, 0))
    }

    @Test fun defaultsToOneMinute() {
        val a = open()
        a.saveButton.performClick()
        assertEquals(60, shadowOf(a).resultIntent.getIntExtra(PhotoFrameEditActivity.EXTRA_SECONDS, 0))
        assertEquals(listOf("10 s", "30 s", "1 min", "5 min"), a.chipsForTest().map { it.text.toString() })
    }

    @Test fun rotationKeepsChoice() {
        var a = open()
        a.chooseButton.performClick(); TestSupport.idleMain()
        a.folderRowsForTest()[0].performClick()
        joinAll()
        chip(a, "5 min").performClick()
        val state = Bundle()
        ctl.saveInstanceState(state)
        ctl.destroy()
        ctl = TestSupport.track(Robolectric.buildActivity(PhotoFrameEditActivity::class.java, ctl.get().intent).setup(state))
        TestSupport.idleMain()
        a = ctl.get()
        a.saveButton.performClick()
        val r = shadowOf(a).resultIntent
        assertEquals(300, r.getIntExtra(PhotoFrameEditActivity.EXTRA_SECONDS, 0))
        val id = r.getStringExtra(PhotoFrameEditActivity.EXTRA_FRAME)!!
        assertEquals(3, io { PhotoFrames.slides(app, id).size })
    }
}
