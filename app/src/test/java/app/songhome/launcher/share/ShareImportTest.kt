package app.songhome.launcher.share

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.Mp4Fixtures
import app.songhome.launcher.R
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.VideoFiles
import app.songhome.launcher.settings.VideoInfo
import app.songhome.launcher.settings.VideoProbe
import app.songhome.launcher.settings.DecoderSupport
import app.songhome.launcher.share.ShareFixtures.PAGE1_LANDSCAPE
import app.songhome.launcher.share.ShareFixtures.PAGE1_PORTRAIT
import app.songhome.launcher.share.ShareFixtures.manifest
import app.songhome.launcher.share.ShareFixtures.zip
import kotlinx.serialization.json.Json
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
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareImportTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val files: File by lazy { io { app.filesDir } }
    private val json = Json { ignoreUnknownKeys = true }

    @Before fun setUp() {
        TestSupport.reset()
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            for (n in listOf("share", "layouts", "slideshow", "people", "frames")) File(app.filesDir, n).deleteRecursively()
            for (n in listOf("wallpaper", "wallpaper.mp4", "wallpaper.night", "folders.json", "language.json")) File(app.filesDir, n).delete()
        }
    }

    @After fun tearDown() {
        ShareImport.resetForTest()
        TestSupport.reset()
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun jpeg(w: Int, h: Int, color: Int = 0xFF336699.toInt()): ByteArray = io {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
    }

    private fun themeZip(vararg extra: Pair<String, ByteArray>, prefs: String = "{\"wallpaper.kind\":\"none\"}"): File =
        zip(File(tmp.root, "stick/t.songtheme.zip"), listOf("manifest.json" to manifest(), "prefs.json" to prefs.toByteArray()) + extra)

    private fun backupZip(vararg extra: Pair<String, ByteArray>, landscape: String = PAGE1_LANDSCAPE, prefs: String = "{\"wallpaper.kind\":\"none\"}"): File {
        val base = listOf(
            "manifest.json" to manifest(ShareManifest.FORMAT_BACKUP),
            "prefs.json" to prefs.toByteArray(),
            "layouts/landscape.json" to landscape.toByteArray(),
            "layouts/portrait.json" to PAGE1_PORTRAIT.toByteArray(),
        )
        val names = extra.map { it.first }.toSet()
        return zip(File(tmp.root, "stick/b.songbackup.zip"), base.filter { it.first !in names } + extra)
    }

    private fun stage(f: File, kind: ShareVolumes.Kind = ShareVolumes.Kind.THEME, withLayouts: Boolean = false): ShareImport.Result =
        io { ShareImport.stage(app, f, kind, withLayouts, {}, { false }) }

    private fun staged(r: ShareImport.Result): File = (r as? ShareImport.Staged)?.dir ?: throw AssertionError("not staged: $r")

    private fun noStaging() = io { File(files, "share").listFiles()?.filter { it.name.startsWith("staging-") || it.name == "incoming.zip" }.orEmpty() }

    private fun layout(f: File): HomeLayout = json.decodeFromString(HomeLayout.serializer(), io { f.readText() })

    @Test fun stagesCopyBeforeReading() {
        val f = themeZip()
        ShareImport.afterCopy = { f.delete() }
        val dir = staged(stage(f))
        assertFalse(f.exists())
        assertTrue(io { File(dir, "prefs.json").isFile })
    }

    @Test fun fakeJpegRejected() {
        val f = themeZip("media/wallpaper.jpg" to "this is text, not a picture".toByteArray(), prefs = "{\"wallpaper.kind\":\"picture\"}")
        assertEquals(ShareImport.Failed(R.string.share_picture_bad), stage(f))
        assertEquals(emptyList<File>(), noStaging())
    }

    @Test fun pictureIsStaged() {
        val f = themeZip("media/wallpaper.jpg" to jpeg(800, 480), prefs = "{\"wallpaper.kind\":\"picture\"}")
        val dir = staged(stage(f))
        assertTrue(io { File(dir, "wallpaper").length() > 0 })
    }

    @Test fun videoGoesThroughVideoFilesInstall() {
        VideoFiles.defaultProbe = VideoProbe { VideoInfo(1280, 720, 5000, 30f, "video/avc", it.length()) }
        VideoFiles.defaultDecoders = DecoderSupport { _, _, _, _ -> true }
        val cut = Mp4Fixtures.cat(Mp4Fixtures.ftyp(), Mp4Fixtures.box("moov", ByteArray(4)))
        val bad = themeZip("media/wallpaper.mp4" to cut, prefs = "{\"wallpaper.kind\":\"video\"}")
        assertEquals(ShareImport.Failed(R.string.video_unreadable), stage(bad))
        assertEquals(emptyList<File>(), noStaging())
        val good = themeZip("media/wallpaper.mp4" to Mp4Fixtures.intact(ByteArray(4000)), prefs = "{\"wallpaper.kind\":\"video\"}")
        val dir = staged(stage(good))
        assertTrue(io { File(dir, "wallpaper.mp4").isFile })
        VideoFiles.defaultDecoders = DecoderSupport { _, _, _, _ -> false }
        assertEquals(ShareImport.Failed(R.string.video_unsupported), stage(good))
    }

    @Test fun slidesReencoded() {
        val src = jpeg(2400, 1600)
        val f = themeZip("media/slideshow/slide-00.jpg" to src, "media/slideshow/slide-01.jpg" to src, prefs = "{\"wallpaper.kind\":\"slideshow\",\"wallpaperMode\":\"slideshow\"}")
        val dir = staged(stage(f))
        val slides = io { File(dir, "slideshow").listFiles()!!.sortedBy { it.name } }
        assertEquals(listOf("slide-00.jpg", "slide-01.jpg"), slides.map { it.name })
        for (s in slides) {
            val bytes = io { s.readBytes() }
            assertFalse(bytes.contentEquals(src))
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            io { BitmapFactory.decodeFile(s.path, o) }
            assertTrue("${o.outWidth}", o.outWidth in 1..1920 && o.outHeight in 1..1920)
        }
    }

    @Test fun invalidLayoutRejectsAll() {
        val overlap = """{"cards":[{"id":"a","type":"CLOCK","col":0,"row":0,"w":2,"h":2},{"id":"b","type":"CLOCK","col":1,"row":1,"w":2,"h":2}],"dock":[]}"""
        assertEquals(ShareImport.Failed(R.string.share_damaged), stage(backupZip(landscape = overlap), ShareVolumes.Kind.BACKUP))
        assertEquals(emptyList<File>(), noStaging())
        val bad = """{"cards":[{"id":"a","type":"NOPE","col":0,"row":0,"w":2,"h":2}],"dock":[]}"""
        assertEquals(ShareImport.Failed(R.string.share_damaged), stage(backupZip(landscape = bad), ShareVolumes.Kind.BACKUP))
    }

    @Test fun pageIdsValidated() {
        val f = backupZip(
            "layouts/pages-landscape.json" to "{\"pages\":[\"EVIL\"]}".toByteArray(),
            "layouts/page-landscape-EVIL.json" to "{\"cards\":[],\"dock\":[]}".toByteArray(),
        )
        assertEquals(ShareImport.Failed(R.string.share_damaged), stage(f, ShareVolumes.Kind.BACKUP))
        val missing = backupZip("layouts/pages-landscape.json" to "{\"pages\":[\"abcd1234\"]}".toByteArray())
        assertEquals(ShareImport.Failed(R.string.share_damaged), stage(missing, ShareVolumes.Kind.BACKUP))
        val good = backupZip(
            "layouts/pages-landscape.json" to "{\"pages\":[\"abcd1234\"]}".toByteArray(),
            "layouts/page-landscape-abcd1234.json" to "{\"cards\":[{\"id\":\"n\",\"type\":\"NOTE\",\"col\":0,\"row\":0,\"w\":2,\"h\":1,\"text\":\"hi\"}],\"dock\":[]}".toByteArray(),
        )
        val dir = staged(stage(good, ShareVolumes.Kind.BACKUP))
        assertEquals("hi", layout(File(dir, "layouts/page-landscape-abcd1234.json")).cards.single().text)
        assertTrue(io { File(dir, "layouts/pages-landscape.json").isFile })
    }

    @Test fun widgetsBecomePlaceholders() {
        val l = """{"cards":[{"id":"w","type":"WIDGET","col":0,"row":0,"w":2,"h":2,"widgetId":7,"provider":"com.x/.W"}],"dock":[]}"""
        val dir = staged(stage(backupZip(landscape = l), ShareVolumes.Kind.BACKUP))
        val c = layout(File(dir, "layouts/layout-landscape.json")).cards.single()
        assertEquals(CardType.WIDGET, c.type)
        assertEquals(0, c.widgetId)
        assertEquals("com.x/.W", c.provider)
    }

    @Test fun unknownFolderRefsDropped() {
        val l = """{"cards":[{"id":"s","type":"SHORTCUTS","col":0,"row":0,"w":2,"h":1,"apps":["folder:aaaaaaaa","folder:zzzzzzzz","a.b/.C"]}],"dock":["folder:zzzzzzzz","folder:aaaaaaaa","d.e/.F"]}"""
        val folders = """{"folders":[{"id":"aaaaaaaa","name":"Mine","apps":["a.b/.C"]}]}"""
        val dir = staged(stage(backupZip("folders.json" to folders.toByteArray(), landscape = l), ShareVolumes.Kind.BACKUP))
        val got = layout(File(dir, "layouts/layout-landscape.json"))
        assertEquals(listOf("folder:aaaaaaaa", "a.b/.C"), got.cards.single().apps)
        assertEquals(listOf("folder:aaaaaaaa", "d.e/.F"), got.dock)
        assertTrue(io { File(dir, "folders.json").readText() }.contains("aaaaaaaa"))
        // A theme keeps only the folders this car has (none here).
        val t = themeZip("layouts/landscape.json" to l.toByteArray(), "layouts/portrait.json" to PAGE1_PORTRAIT.toByteArray())
        val td = staged(stage(t, withLayouts = true))
        val tl = layout(File(td, "layouts/layout-landscape.json"))
        assertEquals(listOf("a.b/.C"), tl.cards.single().apps)
        assertEquals(listOf("d.e/.F"), tl.dock)
    }

    @Test fun themeLayoutsAreStripped() {
        val l = """{"cards":[{"id":"n","type":"NOTE","col":0,"row":0,"w":2,"h":1,"text":"secret"}],"dock":[]}"""
        val t = themeZip("layouts/landscape.json" to l.toByteArray(), "layouts/portrait.json" to PAGE1_PORTRAIT.toByteArray())
        val dir = staged(stage(t, withLayouts = true))
        assertEquals("", layout(File(dir, "layouts/layout-landscape.json")).cards.single().text)
    }

    @Test fun withoutLayoutsThemeStagesNoLayouts() {
        val t = themeZip("layouts/landscape.json" to PAGE1_LANDSCAPE.toByteArray(), "layouts/portrait.json" to PAGE1_PORTRAIT.toByteArray())
        val dir = staged(stage(t, withLayouts = false))
        assertFalse(io { File(dir, "layouts").exists() })
    }

    @Test fun noSpaceInCarFails() {
        ShareImport.usableSpace = { 1024L }
        assertEquals(ShareImport.Failed(R.string.share_no_space_car), stage(themeZip()))
        assertEquals(emptyList<File>(), noStaging())
    }

    @Test fun backupPeopleAndFramesReencoded() {
        val p = jpeg(192, 192)
        val f = backupZip("people/abcd1234.jpg" to p, "frames/efgh5678/slide-00.jpg" to jpeg(1600, 1200), "language.json" to "{\"lang\":\"ar\",\"digits\":\"latn\"}".toByteArray())
        val dir = staged(stage(f, ShareVolumes.Kind.BACKUP))
        assertTrue(io { File(dir, "people/abcd1234.jpg").isFile })
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        io { BitmapFactory.decodeFile(File(dir, "frames/efgh5678/slide-00.jpg").path, o) }
        assertTrue(maxOf(o.outWidth, o.outHeight) <= 1280)
        assertEquals("{\"lang\":\"ar\",\"digits\":\"latn\"}", io { File(dir, "language.json").readText() })
        assertNotNull(io { File(dir, "prefs.json").readText() })
    }

    @Test fun badPersonalPhotoRejectsAll() {
        val f = backupZip("people/abcd1234.jpg" to "nope".toByteArray())
        assertEquals(ShareImport.Failed(R.string.share_picture_bad), stage(f, ShareVolumes.Kind.BACKUP))
    }
}
