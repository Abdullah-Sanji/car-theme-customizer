package app.songhome.launcher.settings

import app.songhome.launcher.util.Lang
import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Looper
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import app.songhome.launcher.TestSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class LockTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val alias = ComponentName(app, Lock.RESET_ALIAS)

    @Before fun setUp() {
        TestSupport.reset()
        TestSupport.syncBackground()
        io { app.getSharedPreferences(Prefs.NAME, 0).edit().clear().commit(); Prefs.load(app) }
    }

    @After fun tearDown() = TestSupport.reset()

    private fun <T> io(block: () -> T): T {
        var r: Result<T>? = null
        Thread { r = runCatching(block) }.apply { start(); join() }
        return r!!.getOrThrow()
    }

    private val prefs get() = Prefs.get(app)!!

    private fun setPin(pin: String): Boolean {
        var out: Boolean? = null
        Lock.setPin(app, pin) { out = it }
        TestSupport.idleMain()
        return out!!
    }

    private fun check(pin: String): Lock.Result {
        var out: Lock.Result? = null
        Lock.checkPin(app, pin) { out = it }
        TestSupport.idleMain()
        return out!!
    }

    @Test fun pinTypedInArabicOrPersianDigitsIsTheSamePin() {
        assertTrue(setPin("1234"))
        assertEquals(Lock.Result.OK, check("١٢٣٤"))
        assertEquals(Lock.Result.OK, check("۱۲۳۴"))
        Lock.clearPin(app)
        assertTrue(setPin("٤٣٢١"))
        assertEquals(Lock.Result.OK, check("4321"))
        assertTrue(Lock.isValidPin("٠٩٨٧"))
        assertEquals(false, Lock.isValidPin("12٣"))
    }

    @Test fun pinTypedInArabicOrPersianDigitsIsTheSamePinHelper() {
        assertEquals("0123456789", Lang.asciiDigits("٠١٢٣٤٥٦٧٨٩"))
        assertEquals("0123456789", Lang.asciiDigits("۰۱۲۳۴۵۶۷۸۹"))
        assertEquals("a1+b", Lang.asciiDigits("a١+b"))
    }

    @Test fun pinIsStoredHashedNotPlain() {
        assertTrue(setPin("1234"))
        val hash = prefs.lockPinHash
        assertNotEquals("1234", hash)
        assertFalse(hash.contains("1234"))
        assertEquals(32, Base64.decode(hash, Base64.NO_WRAP).size)
        assertEquals(16, Base64.decode(prefs.lockPinSalt, Base64.NO_WRAP).size)
        assertTrue(prefs.hasPin)
        val salt1 = prefs.lockPinSalt
        assertTrue(setPin("1234"))
        assertNotEquals(salt1, prefs.lockPinSalt)
        // nothing in the prefs file holds the plain PIN
        assertFalse(app.getSharedPreferences(Prefs.NAME, 0).all.values.any { it.toString() == "1234" })
    }

    @Test fun checkPinOkAndWrong() {
        setPin("1234")
        assertEquals(Lock.Result.OK, check("1234"))
        assertEquals(Lock.Result.WRONG, check("4321"))
    }

    @Test fun fiveWrongTriesWait30s() {
        setPin("1234")
        var t = 1_000_000L
        Lock.now = { t }
        repeat(5) { assertEquals(Lock.Result.WRONG, check("0000")) }
        assertEquals(Lock.Result.WAIT, check("1234"))
        t += 29_000
        assertEquals(Lock.Result.WAIT, check("1234"))
        t += 1_001
        assertEquals(Lock.Result.OK, check("1234"))
    }

    @Test fun rejectsNonFourDigit() {
        for (bad in listOf("123", "12a4", "12345", "")) {
            assertFalse(bad, setPin(bad))
            assertEquals("", prefs.lockPinHash)
            assertEquals("", prefs.lockPinSalt)
        }
    }

    @Test fun hashRunsOffMain() {
        var onMain: Boolean? = null
        Lock.onHash = { onMain = Looper.myLooper() == Looper.getMainLooper() }
        setPin("1234")
        assertEquals(false, onMain)
        onMain = null
        check("1234")
        assertEquals(false, onMain)
    }

    @Test fun isLockedFalseBeforePrefsLoadAndFollowsPref() {
        Prefs.resetForTest()
        assertFalse(Lock.isLocked(app))
        io { Prefs.load(app) }
        assertFalse(Lock.isLocked(app))
        prefs.layoutLocked = true
        assertTrue(Lock.isLocked(app))
    }

    @Test fun pinResetAliasClearsLock() {
        setPin("1234")
        prefs.layoutLocked = true
        val pm = app.packageManager
        // default state: nothing happens
        assertFalse(io { Lock.checkResetBlocking(app) })
        assertTrue(prefs.layoutLocked)
        assertTrue(prefs.hasPin)

        pm.setComponentEnabledSetting(alias, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, 0)
        assertTrue(io { Lock.checkResetBlocking(app) })
        assertFalse(prefs.layoutLocked)
        assertFalse(prefs.hasPin)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, pm.getComponentEnabledSetting(alias))
        assertEquals(PackageManager.DONT_KILL_APP, shadowOf(pm).getComponentEnabledSettingFlags(alias))
        assertFalse(io { Lock.checkResetBlocking(app) })
    }

    @Test fun pinResetAlsoTurnsValetOff() {
        setPin("1234")
        prefs.valetOn = true
        assertTrue(Lock.isLocked(app))
        assertEquals(Lock.LockReason.VALET, Lock.lockedBy(app))
        app.packageManager.setComponentEnabledSetting(alias, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, 0)
        assertTrue(io { Lock.checkResetBlocking(app) })
        assertFalse(prefs.valetOn)
        assertFalse(Lock.isLocked(app))
        assertEquals(Lock.LockReason.NONE, Lock.lockedBy(app))
    }

    @Test fun holdToClearPathAlsoTurnsValetOff() {
        setPin("1234")
        prefs.valetOn = true
        prefs.layoutLocked = true
        Lock.clearAll(app)
        assertFalse(prefs.valetOn)
        assertFalse(prefs.layoutLocked)
        assertFalse(prefs.hasPin)
    }

    @Test fun lockedByReasons() {
        assertEquals(Lock.LockReason.NONE, Lock.lockedBy(app))
        prefs.layoutLocked = true
        assertEquals(Lock.LockReason.LAYOUT, Lock.lockedBy(app))
        prefs.valetOn = true
        assertEquals(Lock.LockReason.VALET, Lock.lockedBy(app)) // valet wins for the message
        assertTrue(Lock.isLocked(app))
        prefs.layoutLocked = false
        assertTrue(Lock.isLocked(app))
        prefs.valetOn = false
        assertFalse(Lock.isLocked(app))
    }
}
