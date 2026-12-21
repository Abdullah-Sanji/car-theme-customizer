package app.songhome.launcher.settings

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SlideImporterTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun jpeg(f: File, w: Int, h: Int) = io {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF336699.toInt()) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    @Test fun importsResizedUpToMax() {
        val folder = tmp.newFolder("src")
        val first = File(folder, "p00.jpg").also { jpeg(it, 3000, 2000) }
        io { for (i in 1 until 35) first.copyTo(File(folder, "p%02d.jpg".format(i))) }
        val dest = tmp.newFolder("dest")
        val n = io { SlideImporter.importInto(folder, dest, 1280, 30, { true }) { _, _ -> } }
        assertEquals(30, n)
        val files = io { dest.listFiles()!!.sortedBy { it.name } }
        assertEquals(30, files.size)
        assertEquals("slide-00.jpg", files.first().name)
        for (s in files) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            io { BitmapFactory.decodeFile(s.path, o) }
            assertEquals("image/jpeg", o.outMimeType)
            assertTrue("${o.outWidth}x${o.outHeight}", maxOf(o.outWidth, o.outHeight) <= 1280)
        }
    }

    @Test fun skipsUnusable() {
        val folder = tmp.newFolder("src")
        jpeg(File(folder, "a.jpg"), 400, 300)
        io { File(folder, "b.jpg").writeText("not a picture") }
        jpeg(File(folder, "c.jpg"), 400, 300)
        val dest = tmp.newFolder("dest")
        val seen = ArrayList<Pair<Int, Int>>()
        val n = io { SlideImporter.importInto(folder, dest, 1280, 30, { true }) { d, t -> seen.add(d to t) } }
        assertEquals(2, n)
        assertEquals(listOf("slide-00.jpg", "slide-01.jpg"), io { dest.list()!!.sorted() })
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), seen)
    }

    @Test fun cancelThrowsAndStops() {
        val folder = tmp.newFolder("src")
        repeat(4) { jpeg(File(folder, "p$it.jpg"), 400, 300) }
        val dest = tmp.newFolder("dest")
        var current = true
        var calls = 0
        try {
            io { SlideImporter.importInto(folder, dest, 1280, 30, { current }) { _, _ -> calls++; current = false } }
            fail("expected cancel")
        } catch (e: WallpaperCancelledException) {
            // expected
        }
        assertEquals(1, calls)
        assertEquals(1, io { dest.list()!!.size })
    }
}
