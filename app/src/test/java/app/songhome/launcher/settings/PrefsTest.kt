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

    // ---- the in-flight flag lives in its own file, committed off the main thread ----------------------

    private fun flagFile() = app.getSharedPreferences(Prefs.FLAG_NAME, 0)

    @Test fun inFlightFlagIsStoredInItsOwnFileNotTheMainPrefs() {
        io { flagFile().edit().clear().commit() }
        val p = io { Prefs.load(app) }
        p.videoAttemptInFlight = true
        assertTrue(p.videoAttemptInFlight)
        assertTrue(io { flagFile().getBoolean("videoAttemptInFlight", false) })
        assertFalse(io { app.getSharedPreferences(Prefs.NAME, 0).contains("videoAttemptInFlight") })
        Prefs.resetForTest()
        TestSupport.syncBackground()
        assertTrue("a stale flag is seen after a restart", io { Prefs.load(app) }.videoAttemptInFlight)
    }

    @Test fun inFlightFlagIsWrittenOnAnotherThreadAndOnlyOnChange() {
        io { flagFile().edit().clear().commit() }
        val p = io { Prefs.load(app) }
        val ran = ArrayList<Pair<Runnable, String?>>()
        Prefs.flagExecutor = java.util.concurrent.Executor { ran.add(it to null) }
        p.videoAttemptInFlight = false // unchanged: nothing queued
        assertEquals(0, ran.size)
        p.videoAttemptInFlight = true
        p.videoAttemptInFlight = true // unchanged again
        assertEquals(1, ran.size)
        assertTrue("visible at once, before the write ran", p.videoAttemptInFlight)
        io { assertFalse(flagFile().getBoolean("videoAttemptInFlight", false)) }
        io { ran[0].first.run() }
        assertTrue(io { flagFile().getBoolean("videoAttemptInFlight", false) })
        p.setWallpaper(null, false) // a new pick clears it
        assertEquals(2, ran.size)
        assertFalse(p.videoAttemptInFlight)
    }

    @Test fun videoOnScreenCommitsOffMain() {
        io { flagFile().edit().clear().commit() }
        val p = io { Prefs.load(app) }
        p.videoOnScreen = true
        assertTrue(p.videoOnScreen)
        assertTrue(io { flagFile().getBoolean("videoOnScreen", false) })
        assertFalse(io { app.getSharedPreferences(Prefs.NAME, 0).contains("videoOnScreen") })
        Prefs.resetForTest()
        TestSupport.syncBackground()
        assertTrue("a stale mark is seen after a restart", io { Prefs.load(app) }.videoOnScreen)
        val ran = ArrayList<Thread>()
        Prefs.flagExecutor = java.util.concurrent.Executor { r -> ran.add(Thread { r.run() }.also { it.start(); it.join() }) }
        val q = io { Prefs.load(app) }
        q.videoOnScreen = false
        assertEquals("the write ran on a thread other than main", 1, ran.size)
        assertNotSame(Thread.currentThread(), ran[0])
        assertFalse(io { flagFile().getBoolean("videoOnScreen", false) })
    }

    @Test fun videoOnScreenStoresItsTimeInTheSameCommit() {
        io { flagFile().edit().clear().commit() }
        val p = io { Prefs.load(app) }
        assertEquals(0L, p.videoOnScreenSince)
        val before = System.currentTimeMillis()
        val commits = ArrayList<Pair<Boolean, Long>>()
        Prefs.flagExecutor = java.util.concurrent.Executor { r ->
            Thread { r.run() }.also { it.start(); it.join() }
            commits.add(flagFile().getBoolean("videoOnScreen", false) to flagFile().getLong("videoOnScreenSince", 0L))
        }
        p.videoOnScreen = true
        assertTrue(p.videoOnScreenSince >= before)
        assertEquals(listOf(true to p.videoOnScreenSince), commits)
        p.videoOnScreen = false
        assertEquals(0L, p.videoOnScreenSince)
        assertEquals(false to 0L, commits.last())
        assertFalse(io { flagFile().contains("videoOnScreenSince") })
    }

    @Test fun videoOnScreenSkipsUnchangedWrites() {
        io { flagFile().edit().clear().commit() }
        val p = io { Prefs.load(app) }
        var n = 0
        Prefs.flagExecutor = java.util.concurrent.Executor { n++ }
        p.videoOnScreen = false
        assertEquals(0, n)
        p.videoOnScreen = true
        p.videoOnScreen = true
        assertEquals(1, n)
        assertTrue(p.videoOnScreen)
    }

    @Test fun videoDeathsSkipUnchangedWritesAndSetWallpaperResetsThem() {
        val p = io { Prefs.load(app) }
        p.videoDeaths = 2
        p.videoOnScreen = true
        assertEquals(2, p.videoDeaths)
        p.setWallpaper("/x", true)
        assertEquals(0, p.videoDeaths)
        assertFalse(p.videoOnScreen)
    }

    @Test fun setWallpaperDoesNotQueueAFlagWriteWhenAlreadyClear() {
        io { flagFile().edit().clear().commit() }
        val p = io { Prefs.load(app) }
        var n = 0
        Prefs.flagExecutor = java.util.concurrent.Executor { n++ }
        p.setWallpaper("/x", true)
        assertEquals(0, n)
    }

    @Test fun oldInFlightKeyInTheMainPrefsIsMigratedOnceAndRemoved() {
        io {
            flagFile().edit().clear().commit()
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().putBoolean("videoAttemptInFlight", true).commit()
        }
        val p = io { Prefs.load(app) }
        assertTrue(p.videoAttemptInFlight)
        io {
            assertFalse(app.getSharedPreferences(Prefs.NAME, 0).contains("videoAttemptInFlight"))
            assertTrue(flagFile().getBoolean("videoAttemptInFlight", false))
        }
        // Cleared later, a second load does not bring the old value back.
        p.videoAttemptInFlight = false
        Prefs.resetForTest()
        TestSupport.syncBackground()
        assertFalse(io { Prefs.load(app) }.videoAttemptInFlight)
    }

    @Test fun unchangedFailureAndDisabledValuesAreNotWritten() {
        val p = io { Prefs.load(app) }
        p.videoFailures = 0
        p.videoDisabled = false
        io { assertFalse(app.getSharedPreferences(Prefs.NAME, 0).contains("videoFailures")) }
        p.videoFailures = 1
        io { assertEquals(1, app.getSharedPreferences(Prefs.NAME, 0).getInt("videoFailures", 0)) }
    }

    @Test fun hijriDefaults() {
        val p = io { Prefs.load(app) }
        assertTrue(p.showHijri)
        assertEquals(0, p.hijriAdjust)
    }

    @Test fun hijriAdjustClamped() {
        val p = io { Prefs.load(app) }
        p.hijriAdjust = 5
        assertEquals(1, p.hijriAdjust)
        p.hijriAdjust = -3
        assertEquals(-1, p.hijriAdjust)
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putInt("hijriAdjust", 9).commit() }
        assertEquals(1, p.hijriAdjust)
    }

    @Test fun hijriChangeBumpsVersion() {
        val p = io { Prefs.load(app) }
        val v = Prefs.version
        p.showHijri = false
        assertEquals(v + 1, Prefs.version)
        p.hijriAdjust = 1
        assertEquals(v + 2, Prefs.version)
    }
}
