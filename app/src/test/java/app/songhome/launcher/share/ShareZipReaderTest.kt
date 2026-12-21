package app.songhome.launcher.share

import app.songhome.launcher.R
import app.songhome.launcher.share.ShareFixtures.manifest
import app.songhome.launcher.share.ShareFixtures.zip
import app.songhome.launcher.share.ShareZipReader.Read
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ShareZipReaderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val theme = ShareVolumes.Kind.THEME
    private val backup = ShareVolumes.Kind.BACKUP

    private fun staging() = File(tmp.root, "work/share/staging-1/raw")

    private fun read(f: File, kind: ShareVolumes.Kind = theme): Read = ShareZipReader(f, kind, staging()).read { false }

    private fun ok(r: Read): Read.Ok = r as? Read.Ok ?: throw AssertionError("not ok: $r")

    private fun allFiles(): Set<String> = tmp.root.walkTopDown().filter { it.isFile }.map { it.relativeTo(tmp.root).path }.toSet()

    private val prefs = "{\"accent\":1}".toByteArray()

    @Test fun validThemeReads() {
        val f = zip(tmp.newFile("t.zip"), listOf("manifest.json" to manifest(name = "Blue"), "prefs.json" to prefs, "media/wallpaper.jpg" to byteArrayOf(1, 2, 3)))
        val r = ok(read(f))
        assertEquals("Blue", r.manifest.name)
        assertEquals(ShareManifest.FORMAT_THEME, r.manifest.format)
        assertEquals("{\"accent\":1}", r.json["prefs.json"])
        val media = r.media.getValue("media/wallpaper.jpg")
        assertTrue(media.canonicalPath.startsWith(staging().canonicalPath + File.separator))
        assertEquals(3L, media.length())
    }

    @Test fun zipSlipNameIsIgnored() {
        File(tmp.root, "work/keep.txt").apply { parentFile!!.mkdirs(); writeText("x") }
        val f = zip(
            File(tmp.root, "in/t.zip"),
            listOf(
                "manifest.json" to manifest(), "prefs.json" to prefs,
                "../../evil.json" to "{}".toByteArray(), "/abs" to "{}".toByteArray(),
                "media/../x" to "{}".toByteArray(), "media\\wallpaper.jpg" to byteArrayOf(1),
                "media/../../../prefs.json" to "{}".toByteArray(),
            ),
        )
        val before = allFiles()
        val r = ok(read(f))
        val after = allFiles()
        val outside = (after - before).filter { !File(tmp.root, it).canonicalPath.startsWith(staging().canonicalPath + File.separator) }
        assertEquals(emptyList<String>(), outside)
        assertEquals(setOf("manifest.json", "prefs.json"), r.json.keys)
        assertTrue(r.media.isEmpty())
    }

    @Test fun unknownEntriesIgnored() {
        val f = zip(tmp.newFile("t.zip"), listOf("manifest.json" to manifest(), "classes.dex" to byteArrayOf(0x64, 0x65, 0x78), "run.sh" to "rm -rf /".toByteArray(), "AndroidManifest.xml" to "<x/>".toByteArray()))
        val r = ok(read(f))
        assertEquals(setOf("manifest.json"), r.json.keys)
        assertTrue(r.media.isEmpty())
        assertFalse(staging().walkTopDown().any { it.name == "classes.dex" || it.name == "run.sh" || it.name == "AndroidManifest.xml" })
    }

    @Test fun duplicateEntryRejectsFile() {
        val f = ShareFixtures.zipRaw(tmp.newFile("t.zip"), listOf("manifest.json" to manifest(), "prefs.json" to prefs, "prefs.json" to "{\"accent\":2}".toByteArray()))
        assertEquals(Read.Bad(R.string.share_damaged), read(f))
        assertFalse(staging().exists())
    }

    @Test fun tooManyEntriesRejected() {
        val entries = listOf("manifest.json" to manifest()) + (0 until 120).map { "junk/$it" to byteArrayOf(1) }
        val f = zip(tmp.newFile("t.zip"), entries)
        assertTrue(read(f) is Read.Bad)
        assertFalse(staging().exists())
        // The same count is fine in a backup (cap 400).
        val b = zip(tmp.newFile("b.zip"), listOf("manifest.json" to manifest(ShareManifest.FORMAT_BACKUP)) + (0 until 120).map { "junk/$it" to byteArrayOf(1) })
        assertTrue(read(b, backup) is Read.Ok)
    }

    @Test fun zipBombStopsAtCap() {
        val f = ShareFixtures.zipWithZeros(tmp.newFile("t.zip"), listOf("manifest.json" to manifest()), "prefs.json", 2L * 1024 * 1024 * 1024)
        val reader = ShareZipReader(f, theme, staging())
        assertEquals(Read.Bad(R.string.share_too_big), reader.read { false })
        assertTrue("wrote ${reader.bytesWritten}", reader.bytesWritten <= 1024 * 1024 + 64 * 1024 + 1024)
        assertFalse(staging().exists())
    }

    @Test fun declaredSizeLiesIgnored() {
        val big = ("{\"a\":\"" + "x".repeat(2 * 1024 * 1024) + "\"}").toByteArray()
        val f = zip(tmp.newFile("t.zip"), listOf("manifest.json" to manifest(), "prefs.json" to big))
        ShareFixtures.lieAboutSizes(f, 10)
        assertEquals(Read.Bad(R.string.share_too_big), read(f))
        assertFalse(staging().exists())
    }

    @Test fun newerFormatRejected() {
        val f = zip(tmp.newFile("t.zip"), listOf("manifest.json" to manifest(version = 2), "prefs.json" to prefs))
        assertEquals(Read.Bad(R.string.share_newer_version), read(f))
    }

    @Test fun olderOrMissingVersionIsDamaged() {
        assertEquals(Read.Bad(R.string.share_damaged), read(zip(tmp.newFile("a.zip"), listOf("manifest.json" to manifest(version = 0)))))
        assertEquals(Read.Bad(R.string.share_damaged), read(zip(tmp.newFile("b.zip"), listOf("manifest.json" to manifest(version = null)))))
    }

    @Test fun wrongKindRejected() {
        val f = zip(tmp.newFile("t.zip"), listOf("manifest.json" to manifest(ShareManifest.FORMAT_BACKUP), "prefs.json" to prefs))
        assertEquals(Read.Bad(R.string.share_wrong_kind), read(f, theme))
        val other = zip(tmp.newFile("o.zip"), listOf("manifest.json" to manifest("something-else")))
        assertEquals(Read.Bad(R.string.share_wrong_kind), read(other, backup))
    }

    @Test fun missingManifestDamaged() {
        assertEquals(Read.Bad(R.string.share_damaged), read(zip(tmp.newFile("t.zip"), listOf("prefs.json" to prefs))))
        assertEquals(Read.Bad(R.string.share_damaged), read(zip(tmp.newFile("u.zip"), listOf("manifest.json" to "not json".toByteArray()))))
        val notZip = tmp.newFile("n.zip").apply { writeText("hello, not a zip") }
        assertEquals(Read.Bad(R.string.share_damaged), read(notZip))
    }

    @Test fun themeIgnoresBackupOnlyEntries() {
        val f = zip(
            tmp.newFile("t.zip"),
            listOf("manifest.json" to manifest(), "people/abcdefgh.jpg" to byteArrayOf(1), "folders.json" to "{}".toByteArray(), "language.json" to "{}".toByteArray(), "frames/abcdefgh/slide-00.jpg" to byteArrayOf(1)),
        )
        val r = ok(read(f))
        assertEquals(setOf("manifest.json"), r.json.keys)
        assertTrue(r.media.isEmpty())
        val b = zip(tmp.newFile("b.zip"), listOf("manifest.json" to manifest(ShareManifest.FORMAT_BACKUP), "people/abcdefgh.jpg" to byteArrayOf(1), "folders.json" to "{}".toByteArray()))
        val rb = ok(read(b, backup))
        assertEquals(setOf("people/abcdefgh.jpg"), rb.media.keys)
        assertTrue("folders.json" in rb.json)
    }

    @Test fun perEntryCapsApply() {
        val f = zip(tmp.newFile("t.zip"), listOf("manifest.json" to manifest(), "media/slideshow/slide-00.jpg" to ByteArray((8 * 1024 * 1024 + 1))))
        assertEquals(Read.Bad(R.string.share_too_big), read(f))
    }

    @Test fun manyPageEntriesRejectedWithoutLoading() {
        val pages = (0 until 9).map { "layouts/page-landscape-p%07d.json".format(it) to "{\"cards\":[],\"dock\":[]}".toByteArray() }
        val f = zip(tmp.newFile("b.zip"), listOf("manifest.json" to manifest(ShareManifest.FORMAT_BACKUP)) + pages)
        val reader = ShareZipReader(f, backup, staging())
        assertEquals(Read.Bad(R.string.share_too_big), reader.read { false })
        assertTrue("read ${reader.bytesWritten}", reader.bytesWritten < 1024)
        assertFalse(staging().exists())
        // Eight extra pages (both orientations, 4 each) are fine.
        val ok = zip(tmp.newFile("c.zip"), listOf("manifest.json" to manifest(ShareManifest.FORMAT_BACKUP)) + pages.take(8))
        assertTrue(read(ok, backup) is Read.Ok)
    }

    @Test fun totalJsonIsCapped() {
        val big = ("{\"a\":\"" + "x".repeat(1000 * 1024) + "\"}").toByteArray() // just under the 1 MiB entry cap
        val names = listOf("prefs.json", "folders.json", "usage.json", "language.json", "layouts/landscape.json", "layouts/portrait.json",
            "layouts/pages-landscape.json", "layouts/pages-portrait.json", "layouts/page-landscape-aaaaaaaa.json")
        val f = zip(tmp.newFile("b.zip"), listOf("manifest.json" to manifest(ShareManifest.FORMAT_BACKUP)) + names.map { it to big })
        assertEquals(Read.Bad(R.string.share_too_big), read(f, backup))
        assertFalse(staging().exists())
    }

    @Test fun cancelledStopsAndCleans() {
        val f = zip(tmp.newFile("t.zip"), listOf("manifest.json" to manifest(), "prefs.json" to prefs))
        assertEquals(Read.Bad(R.string.share_cancelled), ShareZipReader(f, theme, staging()).read { true })
        assertFalse(staging().exists())
    }
}
