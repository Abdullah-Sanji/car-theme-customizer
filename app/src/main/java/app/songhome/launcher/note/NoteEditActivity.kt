package app.songhome.launcher.note

import app.songhome.launcher.ui.applyLanguageDirection
import app.songhome.launcher.ui.userText
import app.songhome.launcher.util.Lang
import app.songhome.launcher.R
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.songhome.launcher.layout.Card
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple
import app.songhome.launcher.ui.roundRect

/**
 * Edits the sticky note of a NOTE card (up to [Card.MAX_TEXT] characters). Extras in: [EXTRA_TEXT], [EXTRA_CARD_ID],
 * [EXTRA_ORIENTATION]; Save returns the trimmed text with the same id and orientation, Cancel/back returns nothing.
 * The keyboard opens only when the field is tapped.
 */
class NoteEditActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))

    lateinit var editText: EditText
        private set
    lateinit var counter: TextView
        private set
    lateinit var saveButton: TextView
        private set
    lateinit var cancelButton: TextView
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initial = (savedInstanceState?.getString(EXTRA_TEXT) ?: intent.getStringExtra(EXTRA_TEXT) ?: "").take(Card.MAX_TEXT)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.background)
            isFocusableInTouchMode = true // keeps the field from taking focus (and the keyboard) on start
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dpi(40), dpi(8), dpi(24), dpi(8))
        }
        bar.addView(TextView(this).apply {
            text = getString(R.string.note_title)
            setTextColor(Palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        cancelButton = button(getString(R.string.btn_cancel), filled = false).apply {
            setOnClickListener { setResult(RESULT_CANCELED); finish() }
        }
        bar.addView(cancelButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(64)))
        saveButton = button(getString(R.string.btn_save), filled = true).apply { setOnClickListener { save() } }
        bar.addView(saveButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(64)).apply { marginStart = dpi(12) })
        root.addView(bar)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(40), dpi(8), dpi(40), dpi(24))
        }
        editText = EditText(this).apply {
            hint = getString(R.string.note_hint)
            setHintTextColor(Palette.textSecondary)
            setTextColor(Palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setMaxLines(8)
            gravity = Gravity.TOP or Gravity.START
            userText()
            filters = arrayOf(InputFilter.LengthFilter(Card.MAX_TEXT))
            background = roundRect(Palette.placeholder, dp(12f))
            setPadding(dpi(16), dpi(12), dpi(16), dpi(12))
            minHeight = dpi(160)
            setText(initial)
        }
        body.addView(editText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        counter = TextView(this).apply {
            setTextColor(Palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.END
        }
        body.addView(counter, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(8) })
        editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = showCount()
        })
        showCount()
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyLanguageDirection()
        root.requestFocus()
    }

    private fun showCount() {
        counter.text = Lang.digits(this, getString(R.string.note_counter, editText.text.length, Card.MAX_TEXT))
    }

    private fun save() {
        setResult(RESULT_OK, Intent()
            .putExtra(EXTRA_TEXT, editText.text.toString().trim().take(Card.MAX_TEXT))
            .putExtra(EXTRA_CARD_ID, intent.getStringExtra(EXTRA_CARD_ID))
            .putExtra(EXTRA_ORIENTATION, intent.getStringExtra(EXTRA_ORIENTATION)))
        finish()
    }

    override fun onBackPressed() {
        setResult(RESULT_CANCELED)
        super.onBackPressed()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_TEXT, editText.text.toString())
    }

    private fun button(label: String, filled: Boolean) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setPadding(dpi(32), 0, dpi(32), 0)
        val r = dp(32f)
        if (filled) {
            setTextColor(Palette.background)
            background = ripple(r, roundRect(Palette.accent, r))
        } else {
            setTextColor(Palette.textPrimary)
            background = ripple(r, roundRect(Palette.placeholder, r))
        }
        isClickable = true
    }

    companion object {
        const val EXTRA_TEXT = "app.songhome.launcher.extra.NOTE_TEXT"
        const val EXTRA_CARD_ID = "app.songhome.launcher.extra.CARD_ID"
        const val EXTRA_ORIENTATION = "app.songhome.launcher.extra.ORIENTATION"
    }
}
