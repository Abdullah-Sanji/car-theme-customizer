package app.songhome.launcher.places

import app.songhome.launcher.ui.applyLanguageDirection
import app.songhome.launcher.ui.userText
import app.songhome.launcher.R
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.songhome.launcher.layout.NavApp
import app.songhome.launcher.layout.Place
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple
import app.songhome.launcher.ui.roundRect
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Edits the (up to four) destinations of a Destinations card. Extras in and out: [EXTRA_PLACES] (JSON list
 * of [Place]), [EXTRA_CARD_ID], [EXTRA_ORIENTATION]. Save returns the cleaned list; Cancel/back returns nothing.
 */
class PlacesEditActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))


    /** One editable row, exposed for tests. */
    inner class Row {
        lateinit var name: EditText
        lateinit var address: EditText
        val chips = ArrayList<TextView>()
        private val choices = HashMap<NavApp, TextView>()
        var icon: String = Place.ICONS.last()
            private set
        var app: NavApp = NavApp.MAPS
            private set

        fun setIcon(i: String) {
            icon = i
            chips.forEach { it.isSelected = it.text.toString() == i; style(it, it.isSelected) }
        }

        fun choose(a: NavApp) {
            app = a
            choices.forEach { (k, v) -> style(v, k == a) }
        }

        internal fun registerChoice(a: NavApp, v: TextView) { choices[a] = v }

        fun toPlace() = Place(name.text.toString(), icon, address.text.toString(), app)
    }

    private val rows = ArrayList<Row>()
    lateinit var saveButton: TextView
        private set
    lateinit var cancelButton: TextView
        private set

    fun rowsForTest(): List<Row> = rows

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raw = savedInstanceState?.getString(EXTRA_PLACES) ?: intent.getStringExtra(EXTRA_PLACES)
        val initial = try {
            raw?.let { Json.decodeFromString(SER, it) }.orEmpty()
        } catch (e: Exception) {
            emptyList()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.background)
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dpi(40), dpi(8), dpi(24), dpi(8))
        }
        bar.addView(TextView(this).apply {
            text = getString(R.string.places_title)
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
        for (i in 0 until Place.MAX) {
            val row = Row()
            rows.add(row)
            list.addView(buildRow(row, initial.getOrNull(i)))
        }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyLanguageDirection()
    }

    private fun buildRow(row: Row, p: Place?): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dpi(8), 0, dpi(8))
        }
        val chips = LinearLayout(this)
        for (ic in Place.ICONS) {
            val chip = TextView(this).apply {
                text = ic
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                isClickable = true
                contentDescription = getString(R.string.places_icon_desc, ic)
                setOnClickListener { row.setIcon(ic) }
            }
            row.chips.add(chip)
            chips.addView(chip, LinearLayout.LayoutParams(dpi(64), dpi(64)).apply { marginEnd = dpi(6) })
        }
        box.addView(chips)
        val fields = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.name = field(getString(R.string.places_hint_name), Place.MAX_LABEL)
        row.address = field(getString(R.string.places_hint_query), Place.MAX_QUERY)
        fields.addView(row.name, LinearLayout.LayoutParams(0, dpi(64), 1f).apply { marginEnd = dpi(12) })
        fields.addView(row.address, LinearLayout.LayoutParams(0, dpi(64), 2f).apply { marginEnd = dpi(12) })
        for ((app, label) in listOf(NavApp.MAPS to R.string.nav_google_maps, NavApp.WAZE to R.string.nav_waze)) {
            val c = TextView(this).apply {
                text = getString(label)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setPadding(dpi(20), 0, dpi(20), 0)
                isClickable = true
                setOnClickListener { row.choose(app) }
            }
            row.registerChoice(app, c)
            fields.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(64)).apply { marginEnd = dpi(6) })
        }
        box.addView(fields)
        if (p != null) {
            row.name.setText(p.label)
            row.address.setText(p.query)
            row.setIcon(p.icon)
            row.choose(p.app)
        } else {
            row.setIcon(Place.ICONS.last())
            row.choose(NavApp.MAPS)
        }
        return box
    }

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
        val cleaned = rows.map { it.toPlace() }
            .filter { it.query.isNotBlank() }
            .map {
                val q = it.query.trim().take(Place.MAX_QUERY)
                it.copy(query = q, label = it.label.trim().ifBlank { q }.take(Place.MAX_LABEL))
            }
        setResult(RESULT_OK, Intent()
            .putExtra(EXTRA_PLACES, Json.encodeToString(SER, cleaned))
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
        outState.putString(EXTRA_PLACES, Json.encodeToString(SER, rows.map { it.toPlace() }))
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

    private fun style(v: TextView, selected: Boolean) {
        val r = dp(16f)
        if (v.text.length <= 2) { // emoji chip
            v.background = if (selected) roundRect(Palette.accent, r) else null
        } else {
            v.setTextColor(if (selected) Palette.background else Palette.textPrimary)
            v.background = ripple(r, roundRect(if (selected) Palette.accent else Palette.placeholder, r))
        }
    }

    companion object {
        const val EXTRA_PLACES = "app.songhome.launcher.extra.PLACES"
        const val EXTRA_CARD_ID = "app.songhome.launcher.extra.CARD_ID"
        const val EXTRA_ORIENTATION = "app.songhome.launcher.extra.ORIENTATION"
        private val SER = ListSerializer(Place.serializer())
    }
}
