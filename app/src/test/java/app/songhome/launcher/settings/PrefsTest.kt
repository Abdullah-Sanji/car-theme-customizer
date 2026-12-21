package app.songhome.launcher.settings

import app.songhome.launcher.ui.TextSize
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.IconSize
import app.songhome.launcher.ui.IconShape
import app.songhome.launcher.ui.Font
import app.songhome.launcher.ui.Corner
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

    @Test fun homeButtonRedirectDefaultsOffAndPersists() {
        val p = io { Prefs.load(app) }
        assertFalse(p.homeButtonRedirect)
        p.homeButtonRedirect = true
        assertTrue(p.homeButtonRedirect)
        assertTrue(app.getSharedPreferences(Prefs.NAME, 0).getBoolean("homeButtonRedirect", false))
    }

    @Test fun homeButtonRedirectDoesNotBumpVersion() {
        val p = io { Prefs.load(app) }
        val v = Prefs.version
        p.homeButtonRedirect = true
        assertEquals(v, Prefs.version)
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

    @Test fun styleDefaults() {
        val p = io { Prefs.load(app) }
        assertEquals(Corner.MEDIUM, p.cardCorner)
        assertFalse(p.cardGlow)
        assertFalse(p.cardShadow)
        assertEquals(Font.DEFAULT, p.cardFont)
        assertEquals(TextSize.NORMAL, p.cardTextSize)
        assertEquals(IconSize.MEDIUM, p.iconSize)
        assertEquals(IconShape.ORIGINAL, p.iconShape)
        assertTrue(p.iconLabels)
        assertEquals("", p.iconPack)
        assertEquals("", p.wallpaperMode)
        assertEquals(5, p.slideshowMinutes)
        assertFalse(p.dayNight)
        assertNull(p.nightWallpaperPath)
        assertEquals(0, p.nightAccent)
        assertEquals(p.accent, p.effectiveAccent(System.currentTimeMillis()))
    }

    @Test fun styleSettersBumpVersionAndUpdateStyle() {
        val p = io { Prefs.load(app) }
        var v = Prefs.version
        fun bumped() { assertEquals(++v, Prefs.version) }
        p.cardCorner = Corner.LARGE; bumped(); assertEquals(Corner.LARGE, Style.corner); assertEquals(Corner.LARGE, p.cardCorner)
        p.cardGlow = true; bumped(); assertTrue(Style.glow); assertTrue(p.cardGlow)
        p.cardShadow = true; bumped(); assertTrue(Style.shadow); assertTrue(p.cardShadow)
        p.cardFont = Font.SERIF; bumped(); assertEquals(Font.SERIF, Style.font); assertEquals(Font.SERIF, p.cardFont)
        p.cardTextSize = TextSize.XLARGE; bumped(); assertEquals(TextSize.XLARGE, Style.textSize)
        p.iconSize = IconSize.LARGE; bumped(); assertEquals(IconSize.LARGE, Style.iconSize)
        p.iconShape = IconShape.SQUIRCLE; bumped(); assertEquals(IconShape.SQUIRCLE, Style.iconShape)
        p.iconLabels = false; bumped(); assertFalse(Style.showLabels); assertFalse(p.iconLabels)
        p.iconPack = "com.pack"; bumped(); assertEquals("com.pack", Style.iconPack)
        p.dayNight = true; bumped(); assertTrue(p.dayNight)
        p.nightAccent = 0xFFFFB020.toInt(); bumped(); assertEquals(0xFFFFB020.toInt(), p.nightAccent)
        p.slideshowMinutes = 15; bumped(); assertEquals(15, p.slideshowMinutes)
        // A fresh load reads the stored values back.
        Prefs.resetForTest()
        val q = io { Prefs.load(app) }
        assertEquals(Corner.LARGE, q.cardCorner)
        assertEquals(Font.SERIF, Style.font)
        assertEquals("com.pack", q.iconPack)
    }

    @Test fun invalidSlideshowMinutesReadAs5() {
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putInt("slideshowMinutes", 7).commit() }
        val p = io { Prefs.load(app) }
        assertEquals(5, p.slideshowMinutes)
        for (ok in listOf(1, 5, 15, 60)) {
            io { app.getSharedPreferences(Prefs.NAME, 0).edit().putInt("slideshowMinutes", ok).commit() }
            assertEquals(ok, p.slideshowMinutes)
        }
    }

    @Test fun unknownStoredStyleValuesReadAsDefault() {
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putString("cardCorner", "huge").putString("cardFont", "x").commit() }
        val p = io { Prefs.load(app) }
        assertEquals(Corner.MEDIUM, p.cardCorner)
        assertEquals(Font.DEFAULT, p.cardFont)
        assertEquals(Corner.MEDIUM, Style.corner)
    }

    @Test fun resetStyleKeepsWallpaperAndAccent() {
        val p = io { Prefs.load(app) }
        p.setWallpaper("/files/wallpaper", false)
        p.accent = 0xFFFFB020.toInt()
        p.cardTransparency = 60
        p.cardCorner = Corner.SQUARE
        p.cardFont = Font.MONO
        p.iconPack = "com.pack"
        p.dayNight = true
        val v = Prefs.version
        p.resetStyle()
        assertTrue(Prefs.version > v)
        assertEquals(Corner.MEDIUM, p.cardCorner)
        assertEquals(Font.DEFAULT, p.cardFont)
        assertEquals("", p.iconPack)
        assertFalse(p.dayNight)
        assertEquals(Corner.MEDIUM, Style.corner)
        assertEquals("", Style.iconPack)
        assertEquals("/files/wallpaper", p.wallpaperPath)
        assertEquals(0xFFFFB020.toInt(), p.accent)
        assertEquals(60, p.cardTransparency)
    }

    @Test fun setWallpaperModeClearsStoredPathAndVideoState() {
        val p = io { Prefs.load(app) }
        p.setWallpaper("/x/wallpaper.mp4", isVideo = true)
        p.videoFailures = 1
        p.videoDisabled = true
        p.setWallpaperMode("scene:stars")
        assertEquals("scene:stars", p.wallpaperMode)
        assertNull(p.wallpaperPath)
        assertFalse(p.wallpaperIsVideo)
        assertEquals(0, p.videoFailures)
        assertEquals(0, p.videoDeaths)
        assertFalse(p.videoDisabled)
        assertFalse(p.videoAttemptInFlight)
        assertFalse(p.videoOnScreen)
    }

    @Test fun setWallpaperResetsMode() {
        val p = io { Prefs.load(app) }
        p.setWallpaperMode("scene:aurora")
        p.setWallpaper("/x/wallpaper", isVideo = false)
        assertEquals("", p.wallpaperMode)
        p.setWallpaperMode("scene:aurora")
        p.setWallpaper(null, isVideo = false)
        assertEquals("", p.wallpaperMode)
    }

    @Test fun modeChangeBumpsVersion() {
        val p = io { Prefs.load(app) }
        val v = Prefs.version
        p.setWallpaperMode("scene:gradient")
        assertTrue(Prefs.version > v)
    }

    // ---- v0.5 task 6: day/night accent, slideshow interval, night picture ----

    private val dec21 = java.time.LocalDate.of(2026, 12, 21)
    private fun at(h: Int, m: Int) = dec21.atTime(h, m).toInstant(java.time.ZoneOffset.ofHours(3)).toEpochMilli()
    private val teal = 0xFF1FC7B6.toInt()

    @Test fun effectiveAccentAtNight() {
        val p = io { Prefs.load(app) }
        p.nightAccent = teal
        assertEquals("dayNight off: day accent", p.accent, p.effectiveAccent(at(21, 0)))
        p.dayNight = true
        assertEquals(teal, p.effectiveAccent(at(21, 0)))
        assertEquals("day: day accent", p.accent, p.effectiveAccent(at(12, 0)))
        p.nightAccent = 0
        assertEquals("nightAccent 0: same as day", p.accent, p.effectiveAccent(at(21, 0)))
    }

    @Test fun publishSetsEffectiveAccent() {
        io { Prefs.load(app) }.apply { dayNight = true; nightAccent = teal }
        Prefs.resetForTest()
        val p = io { Prefs.load(app) }
        assertEquals(p.effectiveAccent(System.currentTimeMillis()), Palette.accent)
    }

    @Test fun slideshowMinutesOnlyAllowedValues() {
        val p = io { Prefs.load(app) }
        p.slideshowMinutes = 7
        assertEquals(5, p.slideshowMinutes)
        for (ok in listOf(1, 5, 15, 60)) { p.slideshowMinutes = ok; assertEquals(ok, p.slideshowMinutes) }
        p.slideshowMinutes = 0
        assertEquals(5, p.slideshowMinutes)
    }

    @Test fun nightWallpaperBumpsVersion() {
        val p = io { Prefs.load(app) }
        assertNull(p.nightWallpaperPath)
        val v = Prefs.version
        p.setNightWallpaper("/x/wallpaper.night")
        assertEquals("/x/wallpaper.night", p.nightWallpaperPath)
        assertTrue(Prefs.version > v)
        val v2 = Prefs.version
        p.setNightWallpaper(null)
        assertNull(p.nightWallpaperPath)
        assertTrue(Prefs.version > v2)
    }

    @Test fun resetStyleKeepsNightPicture() {
        val p = io { Prefs.load(app) }
        p.setNightWallpaper("/x/wallpaper.night")
        p.dayNight = true
        p.nightAccent = teal
        p.resetStyle()
        assertFalse(p.dayNight)
        assertEquals(0, p.nightAccent)
        assertEquals("/x/wallpaper.night", p.nightWallpaperPath)
    }

    private fun raw(block: android.content.SharedPreferences.Editor.() -> Unit) = io {
        app.getSharedPreferences(Prefs.NAME, 0).edit().apply(block).commit()
    }

    @Test fun wrongTypedStringKeyReadsAsDefault() {
        raw { putInt("cardCorner", 3); putInt("wallpaperMode", 1); putLong("nightWallpaperPath", 4L); putBoolean("iconPack", true) }
        val p = io { Prefs.load(app) }
        assertEquals(Corner.MEDIUM, p.cardCorner)
        assertEquals("", p.wallpaperMode)
        assertNull(p.nightWallpaperPath)
        assertEquals("", p.iconPack)
    }

    @Test fun wrongTypedIntKeyReadsAsDefault() {
        raw { putString("slideshowMinutes", "x"); putString("nightAccent", "y"); putString("accent", "z") }
        val p = io { Prefs.load(app) }
        assertEquals(5, p.slideshowMinutes)
        assertEquals(0, p.nightAccent)
        assertEquals(0xFF3D8BFF.toInt(), p.accent)
    }

    @Test fun wrongTypedBooleanKeyReadsAsDefault() {
        raw { putString("dayNight", "x"); putInt("iconLabels", 0); putString("cardGlow", "t"); putString("firstRunDone", "t") }
        val p = io { Prefs.load(app) }
        assertFalse(p.dayNight)
        assertTrue(p.iconLabels)
        assertFalse(p.cardGlow)
        assertFalse(p.firstRunDone)
    }

    @Test fun wrongTypedLongKeyReadsAsDefault() {
        val sp = app.getSharedPreferences("wrong-long", 0)
        io { sp.edit().clear().putString("k", "x").commit() }
        assertEquals(7L, sp.safeLong("k", 7L))
    }

    @Test fun wrongTypedFloatKeyReadsAsDefault() {
        val sp = app.getSharedPreferences("wrong-float", 0)
        io { sp.edit().clear().putString("k", "x").commit() }
        assertEquals(1.5f, sp.safeFloat("k", 1.5f), 0f)
    }

    @Test fun styleLoadNeverThrowsWithWrongTypedKeys() {
        raw { putInt("iconSize", 2); putString("cardShadow", "x") }
        val p = io { Prefs.load(app) }
        TestSupport.syncBackground()
        assertEquals(IconSize.MEDIUM, Style.iconSize)
        assertFalse(Style.shadow)
        assertNotNull(p)
    }

    @Test fun gestureDefaultsOff() {
        val p = io { Prefs.load(app) }
        assertFalse(p.swipeUpApps)
        assertFalse(p.doubleTapDim)
        assertFalse(p.cardQuickOptions)
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putString("swipeUpApps", "x").putInt("doubleTapDim", 3).commit() }
        val q = io { Prefs.load(app) }
        assertFalse(q.swipeUpApps)
        assertFalse(q.doubleTapDim)
    }

    @Test fun gestureSettersBumpVersion() {
        val p = io { Prefs.load(app) }
        val v0 = Prefs.version
        p.swipeUpApps = true
        assertTrue(p.swipeUpApps)
        assertTrue(Prefs.version > v0)
        val v1 = Prefs.version
        p.doubleTapDim = true
        assertTrue(p.doubleTapDim)
        assertTrue(Prefs.version > v1)
        val v2 = Prefs.version
        p.cardQuickOptions = true
        assertTrue(p.cardQuickOptions)
        assertTrue(Prefs.version > v2)
        assertTrue(io { app.getSharedPreferences(Prefs.NAME, 0).getBoolean("swipeUpApps", false) })
    }

    @Test fun dockSlotsClamped() {
        val p = io { Prefs.load(app) }
        val sp = { v: Int -> io { app.getSharedPreferences(Prefs.NAME, 0).edit().putInt("dockSlots", v).commit() } }
        sp(3); assertEquals(6, p.dockSlots)
        sp(9); assertEquals(6, p.dockSlots)
        sp(7); assertEquals(7, p.dockSlots)
        sp(4); assertEquals(4, p.dockSlots)
        val v0 = Prefs.version
        p.dockSlots = 8
        assertEquals(8, p.dockSlots)
        assertTrue(Prefs.version > v0)
    }

    @Test fun dockDefaults() {
        val p = io { Prefs.load(app) }
        assertEquals(6, p.dockSlots)
        assertFalse(p.dockLabels)
        assertEquals("bottom", p.dockPortraitPosition)
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putString("dockPortraitPosition", "top").putString("dockLabels", "x").putString("dockSlots", "5").commit() }
        val q = io { Prefs.load(app) }
        assertEquals("bottom", q.dockPortraitPosition)
        assertFalse(q.dockLabels)
        assertEquals(6, q.dockSlots)
        q.dockPortraitPosition = "left"
        q.dockLabels = true
        assertEquals("left", q.dockPortraitPosition)
        assertTrue(q.dockLabels)
    }

    @Test fun appSortDefaultAz() {
        val p = io { Prefs.load(app) }
        assertEquals("az", p.appSort)
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putString("appSort", "random").commit() }
        assertEquals("az", io { Prefs.load(app) }.appSort)
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putInt("appSort", 3).commit() }
        assertEquals("az", io { Prefs.load(app) }.appSort)
        val v0 = Prefs.version
        p.appSort = "used"
        assertEquals("used", p.appSort)
        assertTrue(Prefs.version > v0)
        p.appSort = "bogus"
        assertEquals("az", p.appSort)
    }

    @Test fun hiddenAppsCopiedOnRead() {
        val p = io { Prefs.load(app) }
        assertTrue(p.hiddenApps.isEmpty())
        val mine = mutableSetOf("a/a.Main")
        val v0 = Prefs.version
        p.hiddenApps = mine
        assertTrue(Prefs.version > v0)
        mine.add("sneaky/s.Main") // changing the caller's set later does not change the stored one
        assertEquals(setOf("a/a.Main"), p.hiddenApps)
        @Suppress("UNCHECKED_CAST")
        (p.hiddenApps as MutableSet<String>).add("zz/z.Main")
        assertEquals(setOf("a/a.Main"), p.hiddenApps)
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putString("hiddenApps", "x").commit() }
        assertTrue(io { Prefs.load(app) }.hiddenApps.isEmpty())
    }

    @Test fun lockDefaultsUnlocked() {
        val p = io { Prefs.load(app) }
        assertFalse(p.layoutLocked)
        assertEquals("", p.lockPinHash)
        assertEquals("", p.lockPinSalt)
        assertFalse(p.hasPin)
        val v0 = Prefs.version
        p.layoutLocked = true
        assertTrue(Prefs.version > v0)
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putString("layoutLocked", "yes").putInt("lockPinHash", 1).commit() }
        val q = io { Prefs.load(app) }
        assertFalse(q.layoutLocked)
        assertEquals("", q.lockPinHash)
    }

    // ---- v0.7 personal ----------------------------------------------------------------------------

    @Test fun personalDefaults() {
        val p = io { Prefs.load(app) }
        assertEquals("", p.greetingName)
        assertEquals("date", p.greetingLine)
        assertEquals("all", p.quoteSet)
    }

    @Test fun personalValuesRoundTrip() {
        val p = io { Prefs.load(app) }
        p.greetingName = "Sami"
        p.greetingLine = "prayer"
        p.quoteSet = "quran"
        Prefs.resetForTest()
        val again = io { Prefs.load(app) }
        assertEquals("quran", again.quoteSet)
        again.quoteSet = "ar"
        Prefs.resetForTest()
        val again2 = io { Prefs.load(app) }
        assertEquals("ar", again2.quoteSet)
        assertEquals("Sami", again.greetingName)
        assertEquals("prayer", again.greetingLine)
    }

    @Test fun invalidGreetingLineReadsDate() {
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putString("greetingLine", "bogus").putString("quoteSet", "bogus").commit() }
        val p = io { Prefs.load(app) }
        assertEquals("date", p.greetingLine)
        assertEquals("all", p.quoteSet)
        p.greetingLine = "nonsense"
        p.quoteSet = "nonsense"
        assertEquals("date", p.greetingLine)
        assertEquals("all", p.quoteSet)
    }

    @Test fun wrongTypedPersonalKeysReadDefaults() {
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putInt("greetingName", 5).putInt("greetingLine", 1).putBoolean("quoteSet", true).commit() }
        val p = io { Prefs.load(app) }
        assertEquals("", p.greetingName)
        assertEquals("date", p.greetingLine)
        assertEquals("all", p.quoteSet)
    }

    @Test fun nameTrimmedAndCapped24() {
        val p = io { Prefs.load(app) }
        p.greetingName = "  Sami  "
        assertEquals("Sami", p.greetingName)
        p.greetingName = "n".repeat(40)
        assertEquals(24, p.greetingName.length)
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putString("greetingName", " " + "z".repeat(40)).commit() }
        Prefs.resetForTest()
        assertEquals("z".repeat(24), io { Prefs.load(app) }.greetingName)
    }

    @Test fun settersBumpVersion() {
        val p = io { Prefs.load(app) }
        var v = Prefs.version
        p.greetingName = "A"; assertTrue(Prefs.version > v); v = Prefs.version
        p.greetingLine = "none"; assertTrue(Prefs.version > v); v = Prefs.version
        p.quoteSet = "en"; assertTrue(Prefs.version > v)
    }

    @Test fun timerAndIdleDefaults() {
        val p = io { Prefs.load(app) }
        assertTrue(p.timerBeep)
        assertEquals("", p.timers)
        assertEquals(0, p.idleMinutes)
        p.timerBeep = false
        p.idleMinutes = 10
        p.timers = "{}"
        Prefs.resetForTest()
        val again = io { Prefs.load(app) }
        assertFalse(again.timerBeep)
        assertEquals(10, again.idleMinutes)
        assertEquals("{}", again.timers)
    }

    @Test fun invalidIdleMinutesReadAs0() {
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putInt("idleMinutes", 7).putBoolean("timers", true).putString("timerBeep", "x").commit() }
        val p = io { Prefs.load(app) }
        assertEquals(0, p.idleMinutes)
        assertEquals("", p.timers)
        assertTrue(p.timerBeep)
        p.idleMinutes = 3
        assertEquals(0, p.idleMinutes)
        for (m in listOf(0, 1, 5, 10, 30)) { p.idleMinutes = m; assertEquals(m, p.idleMinutes) }
    }

    @Test fun timersWriteDoesNotBumpVersion() {
        val p = io { Prefs.load(app) }
        val v = Prefs.version
        p.timers = "{\"a\":{\"end\":1,\"dur\":1}}"
        assertEquals(v, Prefs.version)
        p.timerBeep = false
        assertTrue(Prefs.version > v)
        val v2 = Prefs.version
        p.idleMinutes = 5
        assertTrue(Prefs.version > v2)
    }

    @Test fun valetDefaults() {
        val p = io { Prefs.load(app) }
        assertFalse(p.valetOn)
        assertEquals(setOf("com.whatsapp", "com.whatsapp.w4b"), p.valetApps)
        assertEquals(setOf("CONTACTS", "PHOTOS", "NOTE", "GREETING", "PLACES"), p.valetCards)
    }

    @Test fun ownPackageNeverInValetApps() {
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putStringSet("valetApps", setOf(app.packageName, "x.y")).putBoolean("valetCards", true).commit() }
        val p = io { Prefs.load(app) }
        assertEquals(setOf("x.y"), p.valetApps)
        p.valetApps = setOf(app.packageName, "a.b")
        assertEquals(setOf("a.b"), p.valetApps)
        assertEquals(setOf("CONTACTS", "PHOTOS", "NOTE", "GREETING", "PLACES"), p.valetCards) // wrong type reads as default
        val v = Prefs.version
        p.valetOn = true
        assertTrue(Prefs.version > v)
        p.valetCards = setOf("NOTE")
        assertEquals(setOf("NOTE"), p.valetCards)
    }
}
