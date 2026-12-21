package app.songhome.launcher.util

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.StrictMode
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.R
import app.songhome.launcher.TestSupport
import app.songhome.launcher.settings.Prefs
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class LangTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val file get() = File(app.filesDir, "language.json")

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        TestSupport.offMain { file.delete() }
        Lang.resetForTest()
    }

    @After fun tearDown() {
        TestSupport.offMain { file.delete() }
        TestSupport.reset()
    }

    private fun write(text: String) = TestSupport.offMain { file.writeText(text) }

    private fun load() { Lang.ensureLoaded(app) }

    @Test fun missingFileIsSystemLatn() {
        load()
        assertEquals(Lang.Choice.SYSTEM, Lang.choice())
        assertEquals(Lang.Digits.WESTERN, Lang.digits())
    }

    @Test fun corruptFileIsSystemLatn() {
        write("not json at all {{{")
        load()
        assertEquals(Lang.Choice.SYSTEM, Lang.choice())
        assertEquals(Lang.Digits.WESTERN, Lang.digits())
        Lang.resetForTest()
        write("{\"lang\":\"ar\",\"digits\":\"arab\",\"pad\":\"" + "x".repeat(300) + "\"}")
        load()
        assertEquals(Lang.Choice.SYSTEM, Lang.choice())
        assertEquals(Lang.Digits.WESTERN, Lang.digits())
    }

    @Test fun unknownValuesFallBack() {
        write("{\"lang\":\"fr\",\"digits\":\"deva\"}")
        load()
        assertEquals(Lang.Choice.SYSTEM, Lang.choice())
        assertEquals(Lang.Digits.WESTERN, Lang.digits())
    }

    @Test fun systemEnglishReturnsBaseContext() {
        assertSame(app, Lang.wrap(app))
    }

    @Test fun arabicWrapsWithRtlAndLatnDigits() {
        write("{\"lang\":\"ar\",\"digits\":\"latn\"}")
        val w = Lang.wrap(app)
        val cfg = w.resources.configuration
        assertEquals("ar-JO-u-nu-latn", cfg.locales[0].toLanguageTag())
        assertEquals(Configuration.SCREENLAYOUT_LAYOUTDIR_RTL, cfg.screenLayout and Configuration.SCREENLAYOUT_LAYOUTDIR_MASK)
        assertEquals(android.view.View.LAYOUT_DIRECTION_RTL, cfg.layoutDirection)
        assertEquals("إعدادات Song Home", w.getString(R.string.settings_title))
        assertTrue(Lang.isRtl(w))
    }

    @Test fun arabicDigitsTag() {
        write("{\"lang\":\"ar\",\"digits\":\"arab\"}")
        assertEquals("ar-JO-u-nu-arab", Lang.wrap(app).resources.configuration.locales[0].toLanguageTag())
    }

    @Test fun englishOnArabicSystemIsLtr() {
        Lang.systemLocaleForTest = Locale("ar", "JO")
        write("{\"lang\":\"en\",\"digits\":\"latn\"}")
        val w = Lang.wrap(app)
        assertEquals("en", w.resources.configuration.locales[0].toLanguageTag())
        assertEquals(android.view.View.LAYOUT_DIRECTION_LTR, w.resources.configuration.layoutDirection)
        assertEquals("Song Home Settings", w.getString(R.string.settings_title))
        assertFalse(Lang.isRtl(w))
    }

    @Test fun systemArabicAppliesDigitsChoice() {
        Lang.systemLocaleForTest = Locale("ar", "SA")
        write("{\"lang\":\"system\",\"digits\":\"arab\"}")
        val w = Lang.wrap(app)
        assertNotSame(app, w)
        assertEquals("ar-SA-u-nu-arab", w.resources.configuration.locales[0].toLanguageTag())
        assertEquals("١٢", Lang.digits(w, "12"))
    }

    @Test fun digitsHelper() {
        write("{\"lang\":\"ar\",\"digits\":\"arab\"}")
        assertEquals("١٢:٠٥", Lang.digits(app, "12:05"))
        assertEquals("٧", Lang.number(app, 7))
        Lang.resetForTest()
        write("{\"lang\":\"ar\",\"digits\":\"latn\"}")
        assertEquals("12:05", Lang.digits(app, "12:05"))
        Lang.resetForTest()
        write("{\"lang\":\"en\",\"digits\":\"arab\"}")
        assertEquals("12:05", Lang.digits(app, "12:05"))
        assertEquals("7", Lang.number(app, 7))
    }

    @Test fun langReadHappensOncePerProcess() {
        var reads = 0
        Lang.fileReader = { f -> reads++; f.takeIf { it.exists() }?.readText() }
        repeat(3) { Lang.wrap(app) }
        assertEquals(1, reads)
    }

    @Test fun langReadIsInsideTheDiskReadPermit() {
        var inside: String? = null
        Lang.fileReader = { _ -> inside = StrictMode.getThreadPolicy().toString(); null }
        val before = StrictMode.getThreadPolicy().toString()
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectDiskReads().build())
        val strict = StrictMode.getThreadPolicy().toString()
        try {
            Lang.wrap(app)
        } finally {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.LAX)
        }
        assertNotNull(inside)
        assertNotEquals("the read must run under a policy that allows disk reads", strict, inside)
        assertEquals(strict.length > 0, true)
        assertNotNull(before)
    }

    @Test fun saveIsAtomicAndBumpsVersion() {
        val v0 = Prefs.version
        var done = false
        Lang.save(app, Lang.Choice.AR, Lang.Digits.WESTERN) { done = true }
        TestSupport.idleMain()
        assertTrue(done)
        assertEquals(v0 + 1, Prefs.version)
        TestSupport.offMain {
            assertEquals("{\"lang\":\"ar\",\"digits\":\"latn\"}", file.readText())
            assertEquals(listOf("language.json"), app.filesDir.list()!!.filter { it.startsWith("language") })
        }
        assertEquals(Lang.Choice.AR, Lang.choice())
    }

    @Test fun saveTouchesTheDiskOffMainOnly() {
        val onMain = ArrayList<String>()
        val spy = object : android.content.ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File {
                if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) onMain.add("filesDir")
                return super.getFilesDir()
            }
        }
        Lang.save(spy, Lang.Choice.AR, Lang.Digits.ARABIC) {}
        TestSupport.idleMain()
        assertEquals(emptyList<String>(), onMain)
        assertEquals(Lang.Digits.ARABIC, Lang.digits())
    }

    @Test fun firstReadNeverResolvesFilesDirOnMain() {
        val onMain = ArrayList<String>()
        val spy = object : android.content.ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File {
                if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) onMain.add("filesDir")
                return super.getFilesDir()
            }
        }
        write("{\"lang\":\"ar\",\"digits\":\"latn\"}")
        Lang.ensureLoaded(spy)
        assertEquals(emptyList<String>(), onMain)
        assertEquals(Lang.Choice.AR, Lang.choice())
    }

    @Test fun failedSaveReportsError() {
        TestSupport.offMain {
            File(app.filesDir, "language.json").mkdirs() // a folder in the way: the rename cannot succeed
            File(app.filesDir, "language.json/x").writeText("x")
        }
        var failed = false
        var done = false
        Lang.save(app, Lang.Choice.AR, Lang.Digits.WESTERN, onError = { failed = true }) { done = true }
        TestSupport.idleMain()
        TestSupport.offMain { File(app.filesDir, "language.json").deleteRecursively() }
        assertTrue(failed)
        assertFalse(done)
        assertEquals(Lang.Choice.SYSTEM, Lang.choice())
    }

    @Test fun localeDefaultNeverChanges() {
        val before = Locale.getDefault()
        write("{\"lang\":\"ar\",\"digits\":\"arab\"}")
        Lang.wrap(app)
        Lang.save(app, Lang.Choice.EN, Lang.Digits.WESTERN) {}
        TestSupport.idleMain()
        Lang.wrap(app)
        assertEquals(before, Locale.getDefault())
    }
}
