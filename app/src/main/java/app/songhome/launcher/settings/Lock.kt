package app.songhome.launcher.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Base64
import app.songhome.launcher.Background
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Layout lock and the optional 4-digit PIN. The lock only stops edit mode, long-press menus and app-list edits; it
 * never gates "Use BYD home screen", hand-back, the USB rescue file or any other safety path. The PIN only guards the
 * Lock section of Home screen options. It is stored as a salted PBKDF2 hash (hashing runs off the main thread).
 * Recovery: enabling the disabled `.PinReset` alias from Remote ADB Shell ([checkResetBlocking]).
 */
object Lock {
    const val MAX_TRIES = 5
    const val WAIT_MS = 30_000L
    const val RESET_ALIAS = "app.songhome.launcher.PinReset"
    const val RESET_COMMAND = "pm enable app.songhome.launcher/.PinReset"
    private const val ITERATIONS = 10_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private val PIN_RE = Regex("^[0-9]{4}$")

    enum class Result { OK, WRONG, WAIT }

    /** Clock seam for the wrong-PIN wait. */
    @Volatile internal var now: () -> Long = { System.currentTimeMillis() }

    /** Called at the start of every hash (tests assert it is off the main thread). */
    @Volatile internal var onHash: () -> Unit = {}

    private var wrongTries = 0
    private var waitUntil = 0L

    /** Cached prefs; before they are loaded the answer is "unlocked". Safe on the main thread. */
    fun isLocked(ctx: Context): Boolean = Prefs.get(ctx)?.let { it.layoutLocked || it.valetOn } == true

    enum class LockReason { NONE, LAYOUT, VALET }

    /** Why the layout is locked (valet wins when both are on: it is the one the driver sees). */
    fun lockedBy(ctx: Context): LockReason {
        val p = Prefs.get(ctx) ?: return LockReason.NONE
        return if (p.valetOn) LockReason.VALET else if (p.layoutLocked) LockReason.LAYOUT else LockReason.NONE
    }

    fun isValidPin(pin: String) = PIN_RE.matches(app.songhome.launcher.util.Lang.asciiDigits(pin))

    /** PBKDF2WithHmacSHA1, 10 000 iterations, 256 bits, Base64 (NO_WRAP). Off the main thread only. */
    fun hashBlocking(pin: String, salt: ByteArray): String {
        onHash()
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, KEY_BITS)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
            return Base64.encodeToString(bytes, Base64.NO_WRAP)
        } finally {
            spec.clearPassword()
        }
    }

    /** Stores a new PIN. [done] runs on the main thread: false for anything but four digits, or on failure. */
    fun setPin(ctx: Context, rawPin: String, done: (Boolean) -> Unit) {
        val pin = app.songhome.launcher.util.Lang.asciiDigits(rawPin) // typed in Arabic digits or ASCII: the same PIN
        if (!isValidPin(pin)) return done(false)
        val app = ctx.applicationContext
        Background.run(onError = { done(false) }) {
            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
            val hash = hashBlocking(pin, salt)
            val saltText = Base64.encodeToString(salt, Base64.NO_WRAP)
            Background.post {
                val p = Prefs.get(app)
                if (p == null) done(false) else {
                    p.lockPinSalt = saltText
                    p.lockPinHash = hash
                    wrongTries = 0
                    waitUntil = 0L
                    done(true)
                }
            }
        }
    }

    /** Checks [pin]; five wrong tries in a row make every try answer WAIT for 30 s. [done] runs on the main thread. */
    fun checkPin(ctx: Context, rawPin: String, done: (Result) -> Unit) {
        val pin = app.songhome.launcher.util.Lang.asciiDigits(rawPin)
        if (now() < waitUntil) return done(Result.WAIT)
        val p = Prefs.get(ctx) ?: return done(Result.WRONG)
        val hash = p.lockPinHash
        val salt = p.lockPinSalt
        if (hash.isEmpty() || salt.isEmpty()) return done(Result.OK)
        Background.run(onError = { done(Result.WRONG) }) {
            val ok = isValidPin(pin) && constantEq(hashBlocking(pin, Base64.decode(salt, Base64.NO_WRAP)), hash)
            Background.post {
                if (ok) {
                    wrongTries = 0
                    done(Result.OK)
                } else {
                    if (++wrongTries >= MAX_TRIES) { wrongTries = 0; waitUntil = now() + WAIT_MS }
                    done(Result.WRONG)
                }
            }
        }
    }

    private fun constantEq(a: String, b: String) =
        java.security.MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    /** Removes the PIN (the lock itself is unchanged). */
    fun clearPin(ctx: Context) {
        Prefs.get(ctx)?.let { it.lockPinHash = ""; it.lockPinSalt = "" }
    }

    /** Fallback recovery (hold-to-clear in the PIN dialog): unlocks the layout, turns valet mode off and removes the PIN. */
    fun clearAll(ctx: Context) {
        Prefs.get(ctx)?.let { it.layoutLocked = false; it.valetOn = false; it.lockPinHash = ""; it.lockPinSalt = "" }
        wrongTries = 0
        waitUntil = 0L
    }

    /**
     * Off the main thread: if `.PinReset` was enabled (from Remote ADB Shell), unlocks, turns valet mode off, clears the PIN and disables
     * the alias again. Returns true when it did.
     */
    fun checkResetBlocking(ctx: Context): Boolean {
        val app = ctx.applicationContext
        val pm = app.packageManager
        val alias = ComponentName(app, RESET_ALIAS)
        if (pm.getComponentEnabledSetting(alias) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return false
        val p = Prefs.get(app) ?: Prefs.load(app)
        p.layoutLocked = false
        p.valetOn = false
        p.lockPinHash = ""
        p.lockPinSalt = ""
        pm.setComponentEnabledSetting(alias, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        wrongTries = 0
        waitUntil = 0L
        return true
    }

    internal fun resetForTest() {
        now = { System.currentTimeMillis() }
        onHash = {}
        wrongTries = 0
        waitUntil = 0L
    }
}
