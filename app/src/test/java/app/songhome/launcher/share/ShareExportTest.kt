package app.songhome.launcher.share

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.R
import app.songhome.launcher.TestSupport
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.share.ShareExport.Result
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class ShareExportTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var usb: UsbDir
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(2000) { 7 }

    @Before fun setUp() {
        TestSupport.reset()
        usb = UsbDir(tmp.newFolder("stick"), "TEST")
        off {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            app.getSharedPreferences("songhome_usage", 0).edit().clear().commit()
            for (n in listOf("wallpaper", "wallpaper.mp4", "wallpaper.night", "folders.json", "language.json")) File(app.filesDir, n).delete()
            for (n in listOf("slideshow", "people", "frames", "layouts")) File(app.filesDir, n).deleteRecursively()
        }
    }

    @After fun tearDown() {
        ShareExport.resetForTest()
        TestSupport.reset()
    }

    private fun <T> off(block: () -> T): T {
        var r: Result2<T>? = null
        Thread { r = Result2(runCatching(block)) }.apply { start(); join() }
        return r!!.r.getOrThrow()
    }

    private class Result2<T>(val r: kotlin.Result<T>)

    private fun theme(name: String = "My theme", cancelled: () -> Boolean = { false }): Result =
        off { ShareExport.exportTheme(app, name, usb, {}, cancelled) }

    private fun backup(now: java.time.Instant = java.time.Instant.parse("2026-12-21T08:05:00Z")): Result =
        off { ShareExport.exportBackup(app, usb, now, {}, { false }) }

    private fun saved(r: Result): File = (r as? Result.Saved)?.file ?: throw AssertionError("not saved: $r")

    private fun names(f: File) = ZipFile(f).use { z -> z.entries().asSequence().map { it.name }.toList() }
    private fun text(f: File, entry: String) = ZipFile(f).use { z -> z.getInputStream(z.getEntry(entry)).readBytes().toString(Charsets.UTF_8) }

    private fun prefsEdit(block: android.content.SharedPreferences.Editor.() -> Unit) =
        off { app.getSharedPreferences(Prefs.NAME, 0).edit().apply(block).commit() }

    private fun write(name: String, bytes: ByteArray) = off {
        val f = File(app.filesDir, name)
        f.parentFile!!.mkdirs()
        f.writeBytes(bytes)
    }

    @Test fun themeZipHasManifestPrefsLayoutsMedia() {
        write("wallpaper", jpeg)
        prefsEdit { putString("wallpaperPath", File(app.filesDir, "wallpaper").path); putInt("accent", 0xFF112233.toInt()) }
        val f = saved(theme())
        assertEquals("My theme.songtheme.zip", f.name)
        for (n in names(f)) assertTrue(n, ShareZip.isAllowed(n))
        assertTrue("media/wallpaper.jpg" in names(f))
        val m = Json.parseToJsonElement(text(f, "manifest.json")).jsonObject
        assertEquals("songhome-theme", m["format"]!!.jsonPrimitive.content)
        assertEquals(1, m["formatVersion"]!!.jsonPrimitive.content.toInt())
        assertEquals(11, m["appVersionCode"]!!.jsonPrimitive.content.toInt())
        assertEquals("0.9.0", m["appVersion"]!!.jsonPrimitive.content)
        assertEquals("My theme", m["name"]!!.jsonPrimitive.content)
        assertTrue(m["created"]!!.jsonPrimitive.content.endsWith("Z"))
        val prefs = Json.parseToJsonElement(text(f, "prefs.json")).jsonObject
        assertEquals("picture", prefs["wallpaper.kind"]!!.jsonPrimitive.content)
        assertFalse(prefs.containsKey("wallpaperPath"))
        assertTrue("layouts/landscape.json" in names(f) && "layouts/portrait.json" in names(f))
    }

    @Test fun slideshowThemeHasSlides() {
        write("slideshow/slide-00.jpg", jpeg)
        write("slideshow/slide-01.jpg", jpeg)
        write("wallpaper.night", jpeg)
        prefsEdit { putString("wallpaperMode", "slideshow"); putString("nightWallpaperPath", File(app.filesDir, "wallpaper.night").path) }
        val n = names(saved(theme()))
        assertEquals(listOf("media/slideshow/slide-00.jpg", "media/slideshow/slide-01.jpg"), n.filter { it.startsWith("media/slideshow") })
        assertTrue("media/night.jpg" in n)
    }

    @Test fun themeHasNoPersonalEntries() {
        write("people/abcd1234.jpg", jpeg)
        write("frames/abcd1234/slide-00.jpg", jpeg)
        write("folders.json", "[]".toByteArray())
        write("language.json", """{"lang":"ar","digits":"latn"}""".toByteArray())
        prefsEdit { putString("greetingName", "Layla"); putStringSet("hiddenApps", setOf("a/B")) }
        val f = saved(theme())
        val n = names(f)
        for (bad in listOf("people/", "frames/", "folders.json", "usage.json", "language.json")) {
            assertTrue(bad, n.none { it.startsWith(bad) })
        }
        assertFalse(text(f, "prefs.json").contains("greetingName"))
        assertFalse(text(f, "prefs.json").contains("hiddenApps"))
    }

    @Test fun backupNeverContainsPin() {
        prefsEdit {
            putString("lockPinHash", "HASHVALUE123"); putString("lockPinSalt", "SALTVALUE456")
            putBoolean("layoutLocked", true); putString("greetingName", "Layla")
        }
        val f = saved(backup())
        val bytes = f.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(bytes.contains("HASHVALUE123"))
        assertFalse(bytes.contains("SALTVALUE456"))
        val p = text(f, "prefs.json")
        for (k in listOf("lockPinHash", "lockPinSalt", "layoutLocked", "valetOn")) assertFalse(k, p.contains(k))
        assertTrue(p.contains("greetingName"))
    }

    @Test fun backupHasPeopleFramesFoldersLanguage() {
        write("people/abcd1234.jpg", jpeg)
        write("frames/abcd1234/slide-00.jpg", jpeg)
        write("folders.json", "[]".toByteArray())
        write("language.json", """{"lang":"ar","digits":"latn"}""".toByteArray())
        off { app.getSharedPreferences("songhome_usage", 0).edit().putInt("a.b/C", 4).commit() }
        val f = saved(backup())
        val n = names(f)
        for (e in listOf("people/abcd1234.jpg", "frames/abcd1234/slide-00.jpg", "folders.json", "language.json", "usage.json", "manifest.json", "prefs.json")) {
            assertTrue(e, e in n)
        }
        assertEquals("songhome-backup", Json.parseToJsonElement(text(f, "manifest.json")).jsonObject["format"]!!.jsonPrimitive.content)
        assertTrue(text(f, "usage.json").contains("\"a.b/C\":4"))
    }

    @Test fun mediaStoredUncompressed() {
        write("wallpaper.mp4", ByteArray(1_000_000))
        prefsEdit { putString("wallpaperPath", File(app.filesDir, "wallpaper.mp4").path); putBoolean("wallpaperIsVideo", true) }
        val f = saved(theme())
        ZipFile(f).use { z ->
            val e = z.getEntry("media/wallpaper.mp4")
            assertNotNull(e)
            assertEquals(1_000_000L, e.size)
            assertTrue(e.compressedSize >= e.size - 64)
            val json = z.getEntry("prefs.json")
            assertTrue(json.compressedSize <= json.size + 64)
        }
    }

    @Test fun backupFileNameUsesWesternDigits() {
        write("language.json", """{"lang":"ar","digits":"arab"}""".toByteArray())
        val now = LocalDateTime.of(2026, 12, 21, 8, 5).atZone(ZoneId.systemDefault()).toInstant()
        assertEquals("SongHome-backup-20261221-0805.songbackup.zip", saved(backup(now)).name)
    }

    @Test fun neverOverwrites() {
        val first = saved(theme())
        val second = saved(theme())
        val third = saved(theme())
        assertEquals("My theme.songtheme.zip", first.name)
        assertEquals("My theme (2).songtheme.zip", second.name)
        assertEquals("My theme (3).songtheme.zip", third.name)
        assertTrue(first.exists() && second.exists() && third.exists())
    }

    @Test fun themeNameSanitized() {
        assertEquals("My theme", ShareExport.sanitizeName("../My:theme*"))
        assertEquals("مظهري", ShareExport.sanitizeName("مظهري"))
        assertEquals("theme", ShareExport.sanitizeName(""))
        assertEquals("theme", ShareExport.sanitizeName("///"))
        assertEquals(40, ShareExport.sanitizeName("x".repeat(80)).length)
        assertEquals("a-b_c 1", ShareExport.sanitizeName("  a-b_c   1 "))
        assertEquals("My theme.songtheme.zip", saved(theme("../My:theme*")).name)
        assertEquals("مظهري.songtheme.zip", saved(theme("مظهري")).name)
    }

    @Test fun noSpaceFailsCleanly() {
        write("wallpaper.mp4", ByteArray(500_000))
        prefsEdit { putString("wallpaperPath", File(app.filesDir, "wallpaper.mp4").path); putBoolean("wallpaperIsVideo", true) }
        ShareExport.usableSpace = { 1L * 1024 * 1024 }
        assertEquals(Result.Failed(R.string.share_no_space_usb), theme())
        assertEquals(emptyList<String>(), usb.dir.list()!!.toList())
    }

    @Test fun cancelDeletesTemp() {
        write("wallpaper.mp4", ByteArray(2_000_000))
        prefsEdit { putString("wallpaperPath", File(app.filesDir, "wallpaper.mp4").path); putBoolean("wallpaperIsVideo", true) }
        var polls = 0
        val r = theme(cancelled = { ++polls > 3 })
        assertEquals(Result.Failed(R.string.share_cancelled), r)
        assertEquals(emptyList<String>(), usb.dir.list()!!.toList())
    }

    @Test fun stickRemovedDuringWriteFailsCleanly() {
        write("wallpaper.mp4", ByteArray(1_000_000))
        prefsEdit { putString("wallpaperPath", File(app.filesDir, "wallpaper.mp4").path); putBoolean("wallpaperIsVideo", true) }
        ShareExport.openOut = { f ->
            object : FileOutputStream(f) {
                var n = 0
                override fun write(b: ByteArray, off: Int, len: Int) {
                    n += len
                    if (n > 200_000) throw IOException("stick gone")
                    super.write(b, off, len)
                }
            }
        }
        val r = theme()
        assertTrue(r.toString(), r is Result.Failed)
        assertEquals(emptyList<String>(), usb.dir.list()!!.toList())
    }

    @Test fun backupExportRefusedInValet() {
        prefsEdit { putBoolean("valetOn", true) }
        assertEquals(Result.Failed(R.string.share_valet_on), backup())
        assertEquals(emptyList<String>(), usb.dir.list()!!.toList())
        // a theme has no personal data and is still allowed
        assertTrue(theme() is Result.Saved)
    }

    @Test fun damagedLayoutFailsTheExport() {
        off { File(app.filesDir, "layouts").mkdirs(); File(app.filesDir, "layouts/layout-landscape.json").writeText("{bad") }
        assertEquals(Result.Failed(R.string.share_layout_damaged), theme())
        assertEquals(emptyList<String>(), usb.dir.list()!!.toList())
    }
}
