package app.songhome.launcher.share

import android.app.Application
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import app.songhome.launcher.share.PrefsCodec.Scope

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class PrefsCodecTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var sp: SharedPreferences

    private val theme = setOf(
        "accent", "cardTransparency", "cardCorner", "cardGlow", "cardShadow", "cardFont", "cardTextSize", "iconSize",
        "iconShape", "iconLabels", "iconPack", "wallpaperMode", "slideshowMinutes", "dayNight", "nightAccent", "dockSlots",
        "dockLabels", "dockPortraitPosition", "wallpaper.kind",
    )
    private val backupOnly = setOf(
        "smootherVideo", "showHijri", "hijriAdjust", "swipeUpApps", "doubleTapDim", "cardQuickOptions", "appSort",
        "hiddenApps", "greetingName", "greetingLine", "quoteSet", "timerBeep", "idleMinutes", "valetApps", "valetCards",
    )
    private val never = setOf(
        "wallpaperPath", "wallpaperIsVideo", "nightWallpaperPath", "lockPinHash", "lockPinSalt", "layoutLocked", "valetOn",
        "timers", "videoFailures", "videoDisabled", "videoDeaths", "firstRunDone", "homeButtonRedirect",
    )

    @Before fun setUp() {
        android.os.StrictMode.setThreadPolicy(android.os.StrictMode.ThreadPolicy.LAX) // plain prefs reads on the test thread
        sp = app.getSharedPreferences("codec-test", 0)
        sp.edit().clear().commit()
    }

    private fun obj(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    @Test fun themeScopeHasExactlyTheThemeKeys() {
        assertEquals(theme, PrefsCodec.KEYS.filter { it.scope == Scope.THEME }.map { it.name }.toSet())
    }

    @Test fun backupScopeIsThemePlusBackupKeys() {
        assertEquals(backupOnly, PrefsCodec.KEYS.filter { it.scope == Scope.BACKUP }.map { it.name }.toSet())
        assertEquals(never, PrefsCodec.KEYS.filter { it.scope == Scope.NEVER }.map { it.name }.toSet())
        assertEquals(PrefsCodec.KEYS.size, PrefsCodec.KEYS.map { it.name }.toSet().size)
    }

    @Test fun homeButtonRedirectNotInThemeOrBackup() {
        sp.edit().putBoolean("homeButtonRedirect", true).apply()
        for (scope in listOf(Scope.THEME, Scope.BACKUP)) assertFalse(PrefsCodec.export(sp, scope).containsKey("homeButtonRedirect"))
        assertFalse(PrefsCodec.keyNames(Scope.BACKUP).contains("homeButtonRedirect"))
    }

    @Test fun neverKeysNeverExported() {
        sp.edit().putString("lockPinHash", "HASH").putString("lockPinSalt", "SALT").putBoolean("layoutLocked", true)
            .putBoolean("valetOn", true).putString("timers", "{}").putString("wallpaperPath", "/x/y")
            .putInt("accent", 5).putString("greetingName", "Sam").apply()
        for (scope in listOf(Scope.THEME, Scope.BACKUP)) {
            val out = PrefsCodec.export(sp, scope)
            for (k in never) assertFalse("$k in $scope", out.containsKey(k))
            assertFalse(out.toString().contains("HASH"))
        }
        assertFalse(PrefsCodec.export(sp, Scope.THEME).containsKey("greetingName"))
        assertTrue(PrefsCodec.export(sp, Scope.BACKUP).containsKey("greetingName"))
        assertTrue(PrefsCodec.export(sp, Scope.THEME).containsKey("accent"))
    }

    @Test fun decodeIgnoresUnknownAndSkipsInvalid() {
        val m = PrefsCodec.decode(obj("""{"cardCorner":"huge","dockSlots":99,"accent":"x","foo":1}"""), Scope.BACKUP)
        assertEquals(emptyMap<String, Any?>(), m)
    }

    @Test fun decodeClampsLikePrefs() {
        val m = PrefsCodec.decode(obj("""{"cardTransparency":95,"hijriAdjust":1,"dockSlots":7,"cardCorner":"large","iconShape":"round"}"""), Scope.BACKUP)
        assertFalse(m.containsKey("cardTransparency"))
        assertEquals(1, m["hijriAdjust"])
        assertEquals(7, m["dockSlots"])
        assertEquals("large", m["cardCorner"])
        assertEquals("round", m["iconShape"])
    }

    @Test fun outOfScopeIsIgnored() {
        val j = obj("""{"accent":-12345,"greetingName":"Sam","lockPinHash":"x","valetOn":true}""")
        assertEquals(mapOf<String, Any?>("accent" to -12345), PrefsCodec.decode(j, Scope.THEME))
        assertEquals(setOf("accent", "greetingName"), PrefsCodec.decode(j, Scope.BACKUP).keys)
        assertEquals(emptyMap<String, Any?>(), PrefsCodec.decode(j, Scope.NEVER))
    }

    @Test fun setsAndTextRoundTrip() {
        sp.edit().putStringSet("hiddenApps", setOf("a.b/C", "d.e/F")).putString("greetingName", "  Layla ")
            .putStringSet("valetCards", setOf("NOTE", "BOGUS")).commit()
        val out = PrefsCodec.decode(PrefsCodec.export(sp, Scope.BACKUP), Scope.BACKUP)
        assertEquals(setOf("a.b/C", "d.e/F"), out["hiddenApps"])
        assertEquals("Layla", out["greetingName"])
        assertEquals(setOf("NOTE"), out["valetCards"])
    }

    @Test fun wallpaperKindRoundTrips() {
        fun kind(edit: SharedPreferences.Editor.() -> Unit): Any? {
            sp.edit().clear().apply(edit).commit()
            return PrefsCodec.decode(PrefsCodec.export(sp, Scope.THEME), Scope.THEME)["wallpaper.kind"]
        }
        assertEquals("none", kind { })
        assertEquals("picture", kind { putString("wallpaperPath", "/f/wallpaper"); putBoolean("wallpaperIsVideo", false) })
        assertEquals("video", kind { putString("wallpaperPath", "/f/wallpaper.mp4"); putBoolean("wallpaperIsVideo", true) })
        assertEquals("scene:aurora", kind { putString("wallpaperMode", "scene:aurora") })
        assertEquals("slideshow", kind { putString("wallpaperMode", "slideshow") })
        val bad = PrefsCodec.decode(obj("""{"wallpaper.kind":"scene:../../x"}"""), Scope.THEME)
        assertNull(bad["wallpaper.kind"])
    }

    @Test fun snapshotRecordsMissingAsNull() {
        sp.edit().putInt("dockSlots", 5).commit()
        val s = PrefsCodec.snapshot(sp, Scope.THEME)
        assertEquals(5, s["dockSlots"])
        assertTrue(s.containsKey("accent"))
        assertNull(s["accent"])
        assertFalse(s.containsKey("wallpaper.kind"))
        assertFalse(s.containsKey("lockPinHash"))
    }
}
