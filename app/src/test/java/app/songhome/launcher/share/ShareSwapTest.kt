package app.songhome.launcher.share

import android.app.Application
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.R
import app.songhome.launcher.TestSupport
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.personal.PersonalFiles
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.WallpaperFiles
import app.songhome.launcher.share.ShareFixtures.PAGE1_LANDSCAPE
import app.songhome.launcher.share.ShareFixtures.PAGE1_PORTRAIT
import app.songhome.launcher.share.ShareFixtures.manifest
import app.songhome.launcher.share.ShareFixtures.zip
import app.songhome.launcher.share.ShareSwap.Op
import app.songhome.launcher.share.ShareSwap.Step
import app.songhome.launcher.ui.LayoutSaves
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], qualifiers = "w1280dp-h720dp-land-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareSwapTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val files: File by lazy { io { app.filesDir } }
    private val json = Json { ignoreUnknownKeys = true }
    private val green = 0xFF00FF00.toInt()

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        ShareRecovery.resetForTest()
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit()
            app.getSharedPreferences("songhome_usage", 0).edit().clear().commit()
            for (n in listOf("share", "layouts", "slideshow", "people", "frames")) File(app.filesDir, n).deleteRecursively()
            for (n in listOf("wallpaper", "wallpaper.mp4", "wallpaper.night", "folders.json", "language.json")) File(app.filesDir, n).delete()
        }
        seedCurrentSetup()
    }

    @After fun tearDown() {
        ShareSwap.resetForTest()
        ShareImport.resetForTest()
        ShareRecovery.resetForTest()
        PersonalFiles.resetForTest()
        TestSupport.reset()
    }

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private fun jpeg(w: Int, h: Int, color: Int): ByteArray = io {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
    }

    private fun write(rel: String, bytes: ByteArray) = io { File(files, rel).apply { parentFile!!.mkdirs(); writeBytes(bytes) } }

    private fun page(note: String) = """{"cards":[{"id":"n","type":"NOTE","col":0,"row":0,"w":2,"h":1,"text":"$note"}],"dock":[]}"""

    private val ids = listOf("aaaa0001", "aaaa0002", "aaaa0003", "aaaa0004")

    /** The car before any theme: a picture, five landscape pages, a folder, a person, a frame, Arabic, a PIN, a greeting. */
    private fun seedCurrentSetup() {
        write("wallpaper", jpeg(640, 360, 0xFF102030.toInt()))
        write("layouts/layout-landscape.json", PAGE1_LANDSCAPE.replace("CLOCK", "MUSIC").toByteArray())
        write("layouts/layout-portrait.json", PAGE1_PORTRAIT.toByteArray())
        write("layouts/pages-landscape.json", ids.joinToString(",", "{\"pages\":[", "]}") { "\"$it\"" }.toByteArray())
        for (id in ids) write("layouts/page-landscape-$id.json", page("old $id").toByteArray())
        write("folders.json", """{"folders":[{"id":"ffff0001","name":"Old","apps":["a.b/.C"]}]}""".toByteArray())
        write("people/pppp0001.jpg", jpeg(192, 192, 0xFF0000FF.toInt()))
        write("frames/ffff0002/slide-00.jpg", jpeg(320, 200, 0xFF00FFFF.toInt()))
        write("language.json", """{"lang":"ar","digits":"latn"}""".toByteArray())
        io {
            app.getSharedPreferences(Prefs.NAME, 0).edit()
                .putString("wallpaperPath", File(files, "wallpaper").path)
                .putBoolean("wallpaperIsVideo", false)
                .putInt("accent", 0xFF3D8BFF.toInt())
                .putString("greetingName", "Layla")
                .putString("lockPinHash", "HASH")
                .putString("lockPinSalt", "SALT")
                .putInt("videoFailures", 2)
                .putStringSet("hiddenApps", setOf("x.y/.Z"))
                .commit()
            app.getSharedPreferences("songhome_usage", 0).edit().putInt("a.b/.C", 4).commit()
        }
    }

    private fun md5(f: File) = MessageDigest.getInstance("MD5").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    private data class State(val files: Map<String, String>, val prefs: Map<String, Any?>, val usage: Map<String, Any?>)

    /** Every file outside files/share with its md5, every pref and every usage count. */
    private fun state(): State = io {
        val m = files.walkTopDown()
            .onEnter { it == files || it.relativeTo(files).path.split(File.separator).first() != "share" }
            .filter { it.isFile }
            .associate { it.relativeTo(files).path to md5(it) }
        State(m, HashMap(app.getSharedPreferences(Prefs.NAME, 0).all), HashMap(app.getSharedPreferences("songhome_usage", 0).all))
    }

    private fun prefs() = io { HashMap(app.getSharedPreferences(Prefs.NAME, 0).all) }

    private fun themeFile(withPages: Boolean = false): File {
        val entries = mutableListOf(
            "manifest.json" to manifest(name = "Green"),
            "prefs.json" to """{"accent":$green,"cardGlow":true,"dockSlots":5,"wallpaper.kind":"picture"}""".toByteArray(),
            "media/wallpaper.jpg" to jpeg(800, 450, green),
            "layouts/landscape.json" to PAGE1_LANDSCAPE.toByteArray(),
            "layouts/portrait.json" to PAGE1_PORTRAIT.toByteArray(),
        )
        if (withPages) {
            entries += "layouts/pages-landscape.json" to "{\"pages\":[\"bbbb0001\"]}".toByteArray()
            entries += "layouts/page-landscape-bbbb0001.json" to page("").toByteArray()
        }
        return zip(File(tmp.root, "stick/Green.songtheme.zip"), entries)
    }

    private fun backupFile(): File = zip(
        File(tmp.root, "stick/b.songbackup.zip"),
        listOf(
            "manifest.json" to manifest(ShareManifest.FORMAT_BACKUP),
            "prefs.json" to """{"accent":$green,"greetingName":"Omar","wallpaper.kind":"none","lockPinHash":"EVIL","lockPinSalt":"EVIL","valetOn":true,"layoutLocked":true}""".toByteArray(),
            "layouts/landscape.json" to PAGE1_LANDSCAPE.toByteArray(),
            "layouts/portrait.json" to PAGE1_PORTRAIT.toByteArray(),
            "folders.json" to """{"folders":[{"id":"ffff0009","name":"New","apps":[]}]}""".toByteArray(),
            "usage.json" to """{"q.r/.S":9}""".toByteArray(),
            "language.json" to """{"lang":"en","digits":"latn"}""".toByteArray(),
            "people/pppp0009.jpg" to jpeg(192, 192, green),
            "frames/ffff0008/slide-00.jpg" to jpeg(320, 200, green),
        ),
    )

    private fun stage(f: File, kind: ShareVolumes.Kind, withLayouts: Boolean): ShareImport.Staged =
        io { ShareImport.stage(app, f, kind, withLayouts, {}, { false }) } as? ShareImport.Staged ?: throw AssertionError("not staged")

    private fun applyTheme(withLayouts: Boolean = false, withPages: Boolean = false): Boolean {
        val s = stage(themeFile(withPages), ShareVolumes.Kind.THEME, withLayouts)
        return io { ShareSwap.apply(app, s, Op.APPLY_THEME) }
    }

    private fun restore(): Boolean {
        val s = stage(backupFile(), ShareVolumes.Kind.BACKUP, true)
        return io { ShareSwap.apply(app, s, Op.RESTORE) }
    }

    private fun undo(): Boolean = io { ShareSwap.undo(app) }

    private fun share(name: String) = File(files, "share/$name")

    private fun layout(rel: String): HomeLayout = json.decodeFromString(HomeLayout.serializer(), io { File(files, rel).readText() })

    @Test fun applyThemeChangesLookOnly() {
        val before = state()
        assertTrue(applyTheme())
        val p = prefs()
        assertEquals(green, p["accent"])
        assertEquals(true, p["cardGlow"])
        assertEquals(5, p["dockSlots"])
        assertEquals(File(files, "wallpaper").path, p["wallpaperPath"])
        assertNull(p["videoFailures"])
        assertEquals("Layla", p["greetingName"])
        assertEquals(setOf("x.y/.Z"), p["hiddenApps"])
        assertEquals("HASH", p["lockPinHash"])
        val after = state()
        assertNotEquals(before.files["wallpaper"], after.files["wallpaper"])
        for ((k, v) in before.files) if (k != "wallpaper") assertEquals(k, v, after.files[k])
        assertEquals(before.usage, after.usage)
        assertTrue(ShareSwap.hasUndo(app).let { io { it } })
        assertFalse(io { share("journal.json").exists() || share("undo.new").exists() })
        assertEquals(emptyList<String>(), io { share("").list()!!.filter { it.startsWith("staging-") || it == "incoming.zip" } })
    }

    @Test fun applyThemeWithLayoutsReplacesPages() {
        assertTrue(applyTheme(withLayouts = true, withPages = true))
        val left = io { File(files, "layouts").list()!!.sorted() }
        assertEquals(listOf("layout-landscape.json", "layout-portrait.json", "page-landscape-bbbb0001.json", "pages-landscape.json"), left)
        for (id in ids) assertTrue(io { share("undo/layouts/page-landscape-$id.json").isFile })
        assertEquals("Layla", prefs()["greetingName"])
    }

    @Test fun restoreReplacesEverything() {
        assertTrue(restore())
        val p = prefs()
        assertEquals("Omar", p["greetingName"])
        assertEquals(green, p["accent"])
        assertNull(p["wallpaperPath"])
        assertNull(p["hiddenApps"])
        assertFalse(io { File(files, "wallpaper").exists() })
        assertEquals(listOf("pppp0009.jpg"), io { File(files, "people").list()!!.toList() })
        assertEquals(listOf("ffff0008"), io { File(files, "frames").list()!!.toList() })
        assertTrue(io { File(files, "folders.json").readText() }.contains("ffff0009"))
        assertEquals("""{"lang":"en","digits":"latn"}""", io { File(files, "language.json").readText() })
        assertEquals(mapOf<String, Any?>("q.r/.S" to 9), io { app.getSharedPreferences("songhome_usage", 0).all })
        assertFalse(io { File(files, "layouts/pages-landscape.json").exists() })
        assertEquals("CLOCK", layout("layouts/layout-landscape.json").cards.single().type.name)
    }

    @Test fun restoreTurnsValetOffKeepsPin() {
        assertTrue(restore())
        val p = prefs()
        assertEquals("HASH", p["lockPinHash"])
        assertEquals("SALT", p["lockPinSalt"])
        assertEquals(false, p["valetOn"] ?: false)
        assertNull(p["layoutLocked"])
    }

    @Test fun restoreRefusedWhileLocked() {
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putBoolean("layoutLocked", true).commit() }
        val s = stage(backupFile(), ShareVolumes.Kind.BACKUP, true)
        val before = state()
        assertEquals(R.string.share_unlock_first, io { ShareSwap.gate(app) })
        assertFalse(io { ShareSwap.apply(app, s, Op.RESTORE) })
        assertEquals(before, state())
        assertFalse(io { ShareSwap.hasUndo(app) })
    }

    @Test fun applyRefusedInValet() {
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putBoolean("valetOn", true).commit() }
        val s = stage(themeFile(), ShareVolumes.Kind.THEME, false)
        val before = state()
        assertEquals(R.string.valet_on, io { ShareSwap.gate(app) })
        assertFalse(io { ShareSwap.apply(app, s, Op.APPLY_THEME) })
        assertEquals(before, state())
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().putBoolean("valetOn", false).commit() }
        assertFalse(undo())
    }

    @Test fun undoRestoresPreviousFilesAndPrefs() {
        val before = state()
        assertTrue(applyTheme(withLayouts = true, withPages = true))
        assertNotEquals(before, state())
        assertTrue(undo())
        assertEquals(before, state())
        assertFalse("absent before, absent again", prefs().containsKey("cardGlow"))
        // Restore and undo too.
        assertTrue(restore())
        assertTrue(undo())
        assertEquals(before, state())
    }

    @Test fun undoIsUndoable() {
        assertTrue(applyTheme(withLayouts = true))
        val applied = state()
        assertTrue(undo())
        assertTrue(undo())
        assertEquals(applied, state())
    }

    @Test fun crashDuringSwapRollsBack() {
        for (step in listOf(Step.JOURNAL, Step.SWAP_HALF, Step.SWAP_FIRST, Step.SWAPPED, Step.PREFS)) {
            for (op in listOf("theme", "restore", "undo")) {
                if (op == "undo") assertTrue(applyTheme(withLayouts = true, withPages = true))
                val before = state()
                val hadUndo = io { if (share("undo").exists()) share("undo").walkTopDown().filter { it.isFile }.associate { it.relativeTo(share("undo")).path to md5(it) } else emptyMap() }
                val staged = when (op) {
                    "theme" -> stage(themeFile(true), ShareVolumes.Kind.THEME, true)
                    "restore" -> stage(backupFile(), ShareVolumes.Kind.BACKUP, true)
                    else -> null
                }
                ShareSwap.crashAfter = step
                try {
                    io { if (staged != null) ShareSwap.apply(app, staged, if (op == "theme") Op.APPLY_THEME else Op.RESTORE) else ShareSwap.undo(app) }
                    fail("$op $step: no crash")
                } catch (e: ShareSwap.SimulatedCrash) {
                    // the process "died" here
                }
                ShareSwap.crashAfter = null
                ShareRecovery.resetForTest() // a new process
                io { ShareRecovery.recoverIfNeeded(app) }
                assertEquals("$op $step", before, state())
                assertFalse("$op $step", io { share("journal.json").exists() || share("undo.new").exists() })
                assertEquals("$op $step", emptyList<String>(), io { share("").list()!!.filter { it.startsWith("staging-") || it == "incoming.zip" } })
                assertTrue("$op $step", io { share("recovered.flag").exists() })
                val nowUndo = io { if (share("undo").exists()) share("undo").walkTopDown().filter { it.isFile }.associate { it.relativeTo(share("undo")).path to md5(it) } else emptyMap() }
                assertEquals("$op $step: the undo slot is intact", hadUndo, nowUndo)
                assertTrue(io { ShareRecovery.consumeRecoveredNotice(app) })
                assertFalse(io { ShareRecovery.consumeRecoveredNotice(app) })
                if (op == "undo") assertTrue(undo())
            }
        }
    }

    @Test fun crashAfterPrefsRollsForward() {
        assertTrue(applyTheme(withLayouts = true, withPages = true))
        val applied = state()
        assertTrue(undo())
        val s = stage(themeFile(true), ShareVolumes.Kind.THEME, true)
        ShareSwap.crashAfter = Step.PREFS_DONE
        try {
            io { ShareSwap.apply(app, s, Op.APPLY_THEME) }
            fail("no crash")
        } catch (e: ShareSwap.SimulatedCrash) { }
        ShareSwap.crashAfter = null
        ShareRecovery.resetForTest()
        io { ShareRecovery.recoverIfNeeded(app) }
        assertEquals(applied, state())
        assertFalse(io { share("journal.json").exists() || share("undo.new").exists() })
        assertTrue(io { share("undo/manifest.json").exists() })
        assertFalse(io { ShareRecovery.consumeRecoveredNotice(app) })
    }

    @Test fun applyAndUndoRefusedWhileJournalOrJournalBadExists() {
        assertTrue(applyTheme(withLayouts = true))
        val staged = stage(themeFile(true), ShareVolumes.Kind.THEME, true)
        ShareSwap.crashAfter = Step.JOURNAL
        try {
            io { ShareSwap.apply(app, staged, Op.APPLY_THEME) }
            fail("no crash")
        } catch (e: ShareSwap.SimulatedCrash) { }
        ShareSwap.crashAfter = null
        // no recovery ran in this process: journal and undo.new are still there
        val undoNew = io { share("undo.new").walkTopDown().filter { it.isFile }.map { it.name }.sorted().toList() }
        assertTrue(undoNew.isNotEmpty())
        assertFalse(undo())
        assertFalse(io { ShareSwap.apply(app, staged, Op.APPLY_THEME) })
        assertEquals(undoNew, io { share("undo.new").walkTopDown().filter { it.isFile }.map { it.name }.sorted().toList() })
        io { share("journal.json").renameTo(share("journal.bad")) }
        assertFalse(undo())
        assertEquals(undoNew, io { share("undo.new").walkTopDown().filter { it.isFile }.map { it.name }.sorted().toList() })
    }

    @Test fun recoveryCallersWaitForRecoveryInProgress() {
        ShareRecovery.resetForTest()
        val finished = java.util.concurrent.atomic.AtomicInteger()
        val threads = ArrayList<Thread>()
        ShareSwap.lock.lock() // stands for a recovery that is running
        try {
            repeat(2) { threads.add(Thread { ShareRecovery.recoverIfNeeded(app); finished.incrementAndGet() }.also { it.start() }) }
            Thread.sleep(400)
            assertEquals("nobody may return before the lock is free", 0, finished.get())
        } finally {
            ShareSwap.lock.unlock()
        }
        threads.forEach { it.join(5000) }
        assertEquals(2, finished.get())
    }

    @Test fun cleanupSkipsWhenSwapHoldsTheLock() {
        val result = java.util.concurrent.atomic.AtomicReference<Any?>("unset")
        val gotLock = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = Thread {
            ShareSwap.lock.lock()
            try { gotLock.countDown(); release.await() } finally { ShareSwap.lock.unlock() }
        }.also { it.start() }
        assertTrue(gotLock.await(5, TimeUnit.SECONDS))
        val t = Thread { result.set(ShareRecovery.whenNoSwap(app) { "ran" }) }.also { it.start() }
        t.join(3000)
        assertFalse("must not wait for the lock", t.isAlive)
        assertNull(result.get())
        release.countDown()
        holder.join(5000)
        io { assertEquals("ran", ShareRecovery.whenNoSwap(app) { "ran" }) }
    }

    @Test fun homeRecreatesAfterApply() {
        TestSupport.awaitPrefs(app)
        val v = Prefs.version
        assertTrue(applyTheme())
        assertTrue(Prefs.version > v)
        assertEquals(green, Prefs.get(app)!!.accent)
    }

    @Test fun layoutWritesSerialized() {
        val events = Collections.synchronizedList(ArrayList<String>())
        LayoutSaves.writer = { _, _, _ -> events.add("layout write") }
        val s = stage(themeFile(), ShareVolumes.Kind.THEME, true)
        ShareSwap.beforeSwap = {
            events.add("swap start")
            LayoutSaves.save(app, Orientation.LANDSCAPE, json.decodeFromString(HomeLayout.serializer(), PAGE1_LANDSCAPE))
            Thread.sleep(50)
            events.add("swap still running")
        }
        assertTrue(io { ShareSwap.onLayoutThread { ShareSwap.apply(app, s, Op.APPLY_THEME).also { events.add("applied") } } })
        io { ShareSwap.onLayoutThread { } } // the queued write has run
        assertEquals(listOf("swap start", "swap still running", "applied", "layout write"), events.toList())
    }

    @Test fun wallpaperInFlightSuperseded() {
        val c = WallpaperFiles.beginPick()
        val n = WallpaperFiles.beginNightPick()
        assertTrue(applyTheme())
        assertFalse(WallpaperFiles.isCurrent(c))
        assertFalse(WallpaperFiles.isNightCurrent(n))
    }

    @Test fun cleanupNeverTouchesShareDir() {
        assertTrue(applyTheme(withLayouts = true))
        val old = System.currentTimeMillis() - 3 * PersonalFiles.MAX_AGE_MS
        write("share/undo/people/abcd0001.jpg", byteArrayOf(1))
        write("share/undo/wallpaper.123.tmp", byteArrayOf(1))
        write("share/staging-9/slideshow.1.tmpdir/x", byteArrayOf(1))
        val before = io { share("").walkTopDown().filter { it.isFile }.onEach { it.setLastModified(old) }.map { it.path }.toSet() }
        PersonalFiles.cleanupOnce(app, { emptyList() })
        TestSupport.awaitPrefs(app)
        io { WallpaperFiles.reconcile(app, Prefs.get(app)!!) }
        assertEquals(before, io { share("").walkTopDown().filter { it.isFile }.map { it.path }.toSet() })
    }
}
