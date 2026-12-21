package app.songhome.launcher.people

import app.songhome.launcher.ui.applyLanguageDirection
import app.songhome.launcher.ui.ltrText
import app.songhome.launcher.ui.userText
import app.songhome.launcher.R
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.songhome.launcher.Background
import app.songhome.launcher.layout.CallApp
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.settings.WallpaperPickerActivity
import app.songhome.launcher.ui.EditController
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple
import app.songhome.launcher.ui.roundRect
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Edits the (up to six) favourite people of a CONTACTS card: name, phone number, a picture and whether the tap
 * dials or opens WhatsApp. Extras in and out: [EXTRA_CONTACTS] (JSON list of [Contact]), [EXTRA_CARD_ID],
 * [EXTRA_ORIENTATION]. Save returns the cleaned list; Cancel/back returns nothing. A picture is chosen in the
 * wallpaper picker's "pickPicture" mode and copied (192 x 192) off the main thread.
 */
class ContactsEditActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))


    /** One editable row, exposed for tests. */
    inner class Row {
        lateinit var name: EditText
        lateinit var number: EditText
        lateinit var hint: TextView
        lateinit var photoButton: TextView
        lateinit var removeButton: TextView
        lateinit var spinner: ProgressBar
        lateinit var thumb: ImageView
        private val choices = HashMap<CallApp, TextView>()
        var photo: String = ""
            private set
        var app: CallApp = CallApp.PHONE
            private set

        fun choose(a: CallApp) {
            app = a
            choices.forEach { (k, v) -> style(v, k == a) }
            updateHint()
        }

        internal fun registerChoice(a: CallApp, v: TextView) { choices[a] = v }

        fun setPhoto(p: String) {
            photo = if (Contact.PHOTO_NAME.matches(p)) p else ""
            photoButton.text = getString(if (photo.isEmpty()) R.string.people_photo else R.string.people_change_photo)
            removeButton.visibility = if (photo.isEmpty()) View.GONE else View.VISIBLE
            thumb.setImageBitmap(null)
            if (photo.isNotEmpty()) PeoplePhotos.load(this@ContactsEditActivity, photo, dpi(64)) { bmp: Bitmap? ->
                if (!isDestroyed && photo == p && bmp != null) thumb.setImageBitmap(bmp)
            }
        }

        fun updateHint() {
            val n = number.text.toString()
            hint.visibility = if (app == CallApp.WHATSAPP && n.isNotBlank() && Phone.whatsappDigits(n) == null) View.VISIBLE else View.GONE
        }

        fun toContact() = Contact(name.text.toString(), number.text.toString(), photo, app)
    }

    private val rows = ArrayList<Row>()
    private var pickingRow = -1
    lateinit var saveButton: TextView
        private set
    lateinit var cancelButton: TextView
        private set

    fun rowsForTest(): List<Row> = rows

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raw = savedInstanceState?.getString(EXTRA_CONTACTS) ?: intent.getStringExtra(EXTRA_CONTACTS)
        val initial = try {
            raw?.let { Json { ignoreUnknownKeys = true }.decodeFromString(SER, it) }.orEmpty()
        } catch (e: Exception) {
            emptyList()
        }
        pickingRow = savedInstanceState?.getInt(STATE_PICKING, -1) ?: -1

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.background)
            isFocusableInTouchMode = true
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dpi(40), dpi(8), dpi(24), dpi(8))
        }
        bar.addView(TextView(this).apply {
            text = getString(R.string.people_title)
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

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(40), dpi(8), dpi(40), dpi(24))
        }
        for (i in 0 until Contact.MAX) {
            val row = Row()
            rows.add(row)
            list.addView(buildRow(row, initial.getOrNull(i)))
        }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyLanguageDirection()
    }

    private fun buildRow(row: Row, c: Contact?): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dpi(8), 0, dpi(8))
        }
        val line = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.thumb = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = roundRect(Palette.placeholder, dp(32f))
            clipToOutline = true
        }
        line.addView(row.thumb, LinearLayout.LayoutParams(dpi(64), dpi(64)).apply { marginEnd = dpi(12) })
        row.name = field(getString(R.string.people_hint_name), Contact.MAX_NAME)
        row.number = field(getString(R.string.people_hint_number), Contact.MAX_NUMBER).apply {
            inputType = InputType.TYPE_CLASS_PHONE
            ltrText() // a phone number is always left-to-right
            filters = arrayOf(app.songhome.launcher.util.Lang.asciiDigitsFilter, InputFilter.LengthFilter(Contact.MAX_NUMBER))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { row.updateHint() }
            })
        }
        line.addView(row.name, LinearLayout.LayoutParams(0, dpi(64), 1f).apply { marginEnd = dpi(12) })
        line.addView(row.number, LinearLayout.LayoutParams(0, dpi(64), 1.3f).apply { marginEnd = dpi(12) })
        for ((app, label) in listOf(CallApp.PHONE to getString(R.string.people_call), CallApp.WHATSAPP to getString(R.string.people_whatsapp))) {
            val ch = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setPadding(dpi(20), 0, dpi(20), 0)
                isClickable = true
                setOnClickListener { row.choose(app) }
            }
            row.registerChoice(app, ch)
            line.addView(ch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(64)).apply { marginEnd = dpi(6) })
        }
        box.addView(line)

        val photoLine = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.photoButton = smallButton(getString(R.string.people_photo)).apply { setOnClickListener { pickPhoto(row) } }
        row.removeButton = smallButton(getString(R.string.people_remove_photo)).apply {
            visibility = View.GONE
            setOnClickListener { row.setPhoto("") }
        }
        row.spinner = ProgressBar(this).apply { isIndeterminate = true; visibility = View.GONE }
        photoLine.addView(row.photoButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(64)).apply { marginEnd = dpi(12) })
        photoLine.addView(row.removeButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(64)).apply { marginEnd = dpi(12) })
        photoLine.addView(row.spinner, LinearLayout.LayoutParams(dpi(40), dpi(40)))
        box.addView(photoLine, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(4) })

        row.hint = TextView(this).apply {
            text = getString(WA_HINT)
            setTextColor(Palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            visibility = View.GONE
        }
        box.addView(row.hint)

        if (c != null) {
            row.name.setText(c.name)
            row.number.setText(c.number)
            row.setPhoto(c.photo)
            row.choose(c.app)
        } else {
            row.setPhoto("")
            row.choose(CallApp.PHONE)
        }
        return box
    }

    private fun pickPhoto(row: Row) {
        val i = rows.indexOf(row)
        if (i < 0 || row.spinner.visibility == View.VISIBLE) return
        pickingRow = i
        try {
            startActivityForResult(
                Intent(this, WallpaperPickerActivity::class.java).putExtra(WallpaperPickerActivity.EXTRA_TARGET, WallpaperPickerActivity.TARGET_PICK),
                EditController.REQ_CONTACT_PHOTO,
            )
        } catch (e: ActivityNotFoundException) {
            toast(BAD_PICTURE)
        }
    }

    @Deprecated("Activity result API (androidx.activity) is not on the classpath")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != EditController.REQ_CONTACT_PHOTO) return
        val row = rows.getOrNull(pickingRow)
        pickingRow = -1
        val path = data?.getStringExtra(WallpaperPickerActivity.EXTRA_PICKED_PATH)
        if (row == null || resultCode != RESULT_OK || path == null) return
        row.spinner.visibility = View.VISIBLE
        val app = applicationContext
        Background.run(onError = { finishImport(row, null) }) {
            val name = PeoplePhotos.import(app, path)
            Background.post { finishImport(row, name) }
        }
    }

    private fun finishImport(row: Row, name: String?) {
        if (isDestroyed) return
        row.spinner.visibility = View.GONE
        if (name == null) toast(BAD_PICTURE) else row.setPhoto(name)
    }

    private fun toast(@androidx.annotation.StringRes msg: Int) = Toast.makeText(this, getString(msg), Toast.LENGTH_SHORT).show()

    private fun field(hintText: String, max: Int) = EditText(this).apply {
        hint = hintText
        setHintTextColor(Palette.textSecondary)
        setTextColor(Palette.textPrimary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT
        userText()
        filters = arrayOf(InputFilter.LengthFilter(max))
        background = roundRect(Palette.placeholder, dp(12f))
        setPadding(dpi(16), 0, dpi(16), 0)
    }

    private fun save() {
        val cleaned = clean(rows.map { it.toContact() })
        setResult(RESULT_OK, Intent()
            .putExtra(EXTRA_CONTACTS, Json.encodeToString(SER, cleaned))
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
        outState.putString(EXTRA_CONTACTS, Json.encodeToString(SER, rows.map { it.toContact() }))
        outState.putInt(STATE_PICKING, pickingRow)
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

    private fun smallButton(label: String) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setTextColor(Palette.textPrimary)
        setPadding(dpi(24), 0, dpi(24), 0)
        background = ripple(dp(24f), roundRect(Palette.placeholder, dp(24f)))
        isClickable = true
    }

    private fun style(v: TextView, selected: Boolean) {
        val r = dp(16f)
        v.setTextColor(if (selected) Palette.background else Palette.textPrimary)
        v.background = ripple(r, roundRect(if (selected) Palette.accent else Palette.placeholder, r))
    }

    companion object {
        const val EXTRA_CONTACTS = "app.songhome.launcher.extra.CONTACTS"
        const val EXTRA_CARD_ID = "app.songhome.launcher.extra.CARD_ID"
        const val EXTRA_ORIENTATION = "app.songhome.launcher.extra.ORIENTATION"
        val WA_HINT = R.string.people_wa_hint
        val BAD_PICTURE = R.string.picture_unusable
        private const val STATE_PICKING = "pickingRow"
        private val SER = ListSerializer(Contact.serializer())

        /**
         * The saved list: rows with no digit in the number are dropped, a blank name becomes the number, texts are
         * trimmed and cut to their limits, a photo name that is not `<8>.jpg` is dropped; at most [Contact.MAX].
         */
        fun clean(list: List<Contact>): List<Contact> = list
            .filter { Phone.digitCount(it.number) > 0 }
            .map {
                val number = app.songhome.launcher.util.Lang.asciiDigits(it.number).trim().take(Contact.MAX_NUMBER)
                Contact(
                    name = it.name.trim().ifBlank { number }.take(Contact.MAX_NAME),
                    number = number,
                    photo = if (Contact.PHOTO_NAME.matches(it.photo)) it.photo else "",
                    app = it.app,
                )
            }
            .take(Contact.MAX)
    }
}
