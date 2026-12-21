package app.songhome.launcher.ui.scenes

import android.graphics.Bitmap
import android.graphics.Canvas
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScenesTest {
    private val accent = 0xFF3D8BFF.toInt()

    private fun render(id: String, w: Int, h: Int, t: Float, scene: Scene = Scenes.create(id, accent, 1.5f)!!): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        scene.size(w, h)
        scene.draw(Canvas(bmp), t)
        return bmp
    }

    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    @Test fun idsAndLabels() {
        assertEquals(listOf("gradient", "stars", "aurora"), Scenes.IDS)
        assertEquals("Moving gradient", androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().getString(Scenes.LABELS.getValue("gradient")))
        assertEquals("Starfield", androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().getString(Scenes.LABELS.getValue("stars")))
        assertEquals("Aurora", androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().getString(Scenes.LABELS.getValue("aurora")))
    }

    @Test fun allScenesDrawWithoutError() {
        for (id in Scenes.IDS) {
            for ((w, h) in listOf(1920 to 1080, 1080 to 1920)) {
                val scene = Scenes.create(id, accent, 1.5f)!!
                val bmp = Bitmap.createBitmap(w / 4, h / 4, Bitmap.Config.ARGB_8888)
                scene.size(w / 4, h / 4)
                for (t in listOf(0f, 1.5f, 60f)) scene.draw(Canvas(bmp), t)
            }
        }
    }

    @Test fun gradientIsDeterministic() {
        val a = render("gradient", 192, 108, 3f)
        val b = render("gradient", 192, 108, 3f)
        assertArrayEquals(pixels(a), pixels(b))
    }

    @Test fun starsMoveOverTime() {
        val s = Scenes.create("stars", accent, 1.5f)!!
        val a = pixels(render("stars", 192, 108, 0f, s)).copyOf()
        val b = pixels(render("stars", 192, 108, 2f, s))
        assertFalse(a.contentEquals(b))
    }

    @Test fun unknownIdIsNull() {
        assertNull(Scenes.create("nope", accent, 1f))
    }

    @Test fun sizeZeroIsSafe() {
        for (id in Scenes.IDS) {
            val scene = Scenes.create(id, accent, 1f)!!
            scene.size(0, 0)
            scene.draw(Canvas(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)), 1f)
        }
    }
}
