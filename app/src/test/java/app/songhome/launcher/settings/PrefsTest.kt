package app.songhome.launcher.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import app.songhome.launcher.ui.Palette
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PrefsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() {
        TestSupport.reset()
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit() }
        TestSupport.syncBackground()
    }

    @After fun tearDown() = TestSupport.reset()

    /** Disk IO off the main thread, like production. */
    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    @Test fun defaults() {
        val p = io { Prefs.load(app) }
        assertNull(p.wallpaperPath)
        assertEquals(0xFF3D8BFF.toInt(), p.accent)
        assertFalse(p.firstRunDone)
    }

    @Test fun transparencyDefaultsTo25AndIsCoerced() {
        val p = io { Prefs.load(app) }
        assertEquals(25, p.cardTransparency)
        p.cardTransparency = -5
        assertEquals(0, p.cardTransparency)
        p.cardTransparency = 95
        assertEquals(90, p.cardTransparency)
        p.cardTransparency = 40
        Prefs.resetForTest()
        assertEquals(40, io { Prefs.load(app) }.cardTransparency)
        assertEquals(Palette.alphaForTransparency(40), Palette.cardAlpha)
    }

    @Test fun paletteAlphaFromTransparency() {
        assertEquals(191, Palette.alphaForTransparency(25))
        assertEquals(255, Palette.alphaForTransparency(0))
        assertEquals(26, Palette.alphaForTransparency(90))
        val p = io { Prefs.load(app) }
        assertEquals(191, Palette.cardAlpha)
        p.cardTransparency = 90
        assertEquals(26, Palette.cardAlpha)
    }

    @Test fun presetsAreExactlyTheBrief() {
        assertEquals(
            listOf("Blue" to 0xFF3D8BFF.toInt(), "Teal" to 0xFF1FC7B6.toInt(), "Amber" to 0xFFFFB020.toInt(),
                "Red" to 0xFFFF5A5F.toInt(), "White" to 0xFFF2F2F2.toInt()),
            Prefs.ACCENTS.map { it.name to it.color }
        )
    }

    @Test fun valuesPersistAcrossReload() {
        val p = io { Prefs.load(app) }
        p.setWallpaper("/data/x/wallpaper", isVideo = false)
        p.accent = 0xFF1FC7B6.toInt()
        p.firstRunDone = true
        Prefs.resetForTest()
        val again = io { Prefs.load(app) }
        assertEquals("/data/x/wallpaper", again.wallpaperPath)
        assertEquals(0xFF1FC7B6.toInt(), again.accent)
        assertTrue(again.firstRunDone)
        again.setWallpaper(null, isVideo = false)
        assertNull(again.wallpaperPath)
    }

    @Test fun accentSetsPaletteAndLoadRestoresIt() {
        val p = io { Prefs.load(app) }
        p.accent = 0xFFFFB020.toInt()
        assertEquals(0xFFFFB020.toInt(), Palette.accent)
        Prefs.resetForTest() // palette back to default
        assertEquals(0xFF3D8BFF.toInt(), Palette.accent)
        io { Prefs.load(app) }
        assertEquals(0xFFFFB020.toInt(), Palette.accent)
    }

    @Test fun versionCountsWallpaperAndAccentChanges() {
        val p = io { Prefs.load(app) }
        val v = Prefs.version
        p.firstRunDone = true
        assertEquals(v, Prefs.version)
        p.accent = 0xFFFF5A5F.toInt()
        p.setWallpaper("/x", isVideo = false)
        assertEquals(v + 2, Prefs.version)
    }

    @Test fun getIsNullUntilLoadedAndWhenLoadedWaits() {
        assertNull(Prefs.get(app))
        var called = 0
        TestSupport.syncBackground()
        Prefs.whenLoaded(app) { called++ }
        TestSupport.idleMain()
        assertEquals("loaded by the background task, then called", 1, called)
        assertNotNull(Prefs.get(app))
        Prefs.whenLoaded(app) { called++ }
        TestSupport.idleMain()
        assertEquals(2, called)
    }
}
