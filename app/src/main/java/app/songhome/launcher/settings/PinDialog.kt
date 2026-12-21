package app.songhome.launcher.settings

import android.app.Activity
import android.app.AlertDialog
import android.text.InputFilter
import android.text.InputType
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import app.songhome.launcher.ui.CopyText
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dpi

/**
 * The 4-digit PIN prompt. [Mode.ENTER] checks the PIN against [Lock] itself (showing "Wrong PIN" and the wait
 * message in the dialog) and calls `done(pin)` only when it is right; [Mode.NEW] asks twice ("New PIN", then
 * "Repeat PIN") and calls `done(pin)` when both match. Cancel calls `done(null)`.
 */
object PinDialog {
    enum class Mode { ENTER, NEW }

    const val TITLE_ENTER = "Enter PIN"
    const val TITLE_NEW = "New PIN"
    const val TITLE_REPEAT = "Repeat PIN"
    const val WRONG = "Wrong PIN"
    const val MISMATCH = "PINs don't match"
    const val WAIT = "Too many tries — wait 30 seconds"
    const val FORGOT = "Forgot PIN?"
    const val FORGOT_TEXT = "Works only if your ADB shell has root (it is often refused). Run this command, then open this screen again:"
    const val COPY = "Copy"
    const val HOLD_CLEAR = "Hold for 10 seconds to clear the PIN"
    const val HOLD_MS = 10_000L
    const val CONFIRM_CLEAR = "Clear the PIN and unlock the layout?"
    const val CLEARED = "PIN cleared — layout unlocked"

    /** A button that fires [onConfirmed] only after being held [HOLD_MS] and then confirmed in a dialog. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun holdToClear(activity: Activity, onConfirmed: () -> Unit): TextView {
        val handler = Handler(Looper.getMainLooper())
        val fire = Runnable {
            if (activity.isFinishing || activity.isDestroyed) return@Runnable
            AlertDialog.Builder(activity).setMessage(CONFIRM_CLEAR)
                .setPositiveButton("Clear") { _, _ -> onConfirmed() }
                .setNegativeButton("Cancel", null)
                .show()
        }
        return TextView(activity).apply {
            text = HOLD_CLEAR
            textSize = 16f
            setTextColor(Palette.textSecondary)
            setPadding(0, dpi(12), 0, dpi(12))
            isClickable = true
            setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { handler.removeCallbacks(fire); handler.postDelayed(fire, HOLD_MS) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(fire)
                }
                true
            }
        }
    }

    fun show(activity: Activity, mode: Mode, done: (String?) -> Unit): AlertDialog {
        val input = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(4))
            textSize = 28f
            isSingleLine = true
            contentDescription = "PIN"
        }
        val error = TextView(activity).apply { textSize = 18f; setTextColor(0xFFFF5A5F.toInt()); visibility = View.GONE }
        val extra = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(24), dpi(8), dpi(24), 0)
            addView(input)
            addView(error)
            addView(extra)
        }
        val title = if (mode == Mode.ENTER) TITLE_ENTER else TITLE_NEW
        val dialog = AlertDialog.Builder(activity).setTitle(title).setView(col)
            .setPositiveButton("OK", null)
            .setNegativeButton("Cancel") { _, _ -> done(null) }
            .setOnCancelListener { done(null) }
            .create()
        var first: String? = null
        var busy = false

        fun fail(msg: String) { error.text = msg; error.visibility = View.VISIBLE; input.setText(""); busy = false }

        if (mode == Mode.ENTER) {
            val forgot = TextView(activity).apply {
                text = FORGOT
                textSize = 18f
                setTextColor(Palette.accent)
                setPadding(0, dpi(16), 0, dpi(8))
                isClickable = true
                setOnClickListener {
                    visibility = View.GONE
                    // The main recovery (works without root): hold, then confirm.
                    extra.addView(holdToClear(activity) {
                        dialog.dismiss()
                        Lock.clearAll(activity)
                        Toast.makeText(activity, CLEARED, Toast.LENGTH_LONG).show()
                        done(null)
                    })
                    // Secondary: only works when the shell may enable the alias (needs root).
                    extra.addView(TextView(activity).apply { text = FORGOT_TEXT; textSize = 16f; setPadding(0, dpi(16), 0, 0) })
                    extra.addView(TextView(activity).apply { text = Lock.RESET_COMMAND; textSize = 16f; setTextIsSelectable(true) })
                    extra.addView(TextView(activity).apply {
                        text = COPY
                        textSize = 18f
                        setTextColor(Palette.accent)
                        setPadding(0, dpi(8), 0, dpi(8))
                        isClickable = true
                        setOnClickListener { CopyText.copy(activity, Lock.RESET_COMMAND) }
                    })
                }
            }
            extra.addView(forgot)
        }

        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (busy) return@setOnClickListener
            val pin = input.text.toString()
            if (!Lock.isValidPin(pin)) return@setOnClickListener fail(if (mode == Mode.ENTER) WRONG else "Enter 4 digits")
            when (mode) {
                Mode.ENTER -> {
                    busy = true
                    Lock.checkPin(activity, pin) { r ->
                        if (activity.isDestroyed) return@checkPin
                        when (r) {
                            Lock.Result.OK -> { dialog.dismiss(); done(pin) }
                            Lock.Result.WRONG -> fail(WRONG)
                            Lock.Result.WAIT -> fail(WAIT)
                        }
                    }
                }
                Mode.NEW -> {
                    val f = first
                    if (f == null) {
                        first = pin
                        error.visibility = View.GONE
                        input.setText("")
                        dialog.setTitle(TITLE_REPEAT)
                    } else if (f == pin) {
                        dialog.dismiss()
                        done(pin)
                    } else {
                        first = null
                        dialog.setTitle(TITLE_NEW)
                        fail(MISMATCH)
                    }
                }
            }
        }
        return dialog
    }
}
