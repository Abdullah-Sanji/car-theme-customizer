package app.songhome.launcher.settings

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.roundRect

/**
 * Settings → Personal: the greeting card's name and second line, the quote of the day's set and (in later steps) the timer,
 * idle clock and valet mode. Every control writes its [Prefs] value at once; Home rebuilds when it resumes. Controls stay
 * disabled until the prefs have loaded (they load off the main thread). Nothing here touches the disk on the main thread.
 */
class PersonalActivity : Activity() {
    private val switches = HashMap<String, Switch>()
    private val switchReaders = HashMap<String, (Prefs) -> Boolean>()
    private val needsPrefs = ArrayList<View>()
    private val chipGroups = LinkedHashMap<String, ChipGroup>()
    private lateinit var nameField: EditText

    private class ChipGroup(val chips: List<Pair<TextView, String>>, val current: (Prefs) -> String)

    /** True while [refresh] sets the controls, so their listeners don't write the same values back. */
    private var applying = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.ensureLoading(this)
        setContentView(buildUi())
        setPrefsControls(false)
        Prefs.whenLoaded(this) {
            if (isDestroyed) return@whenLoaded
            setPrefsControls(true)
            refresh()
        }
    }

    private fun setPrefsControls(enabled: Boolean) {
        for (v in needsPrefs) { v.isEnabled = enabled; v.alpha = if (enabled) 1f else 0.4f }
    }

    /** Shows the stored values on the controls. */
    private fun refresh() {
        val p = Prefs.get(this) ?: return
        applying = true
        try {
            for (g in chipGroups.values) {
                val now = g.current(p)
                for ((chip, value) in g.chips) paintChip(chip, value == now)
            }
            for ((label, sw) in switches) sw.isChecked = switchReaders[label]?.invoke(p) ?: sw.isChecked
            if (nameField.text.toString() != p.greetingName) nameField.setText(p.greetingName)
        } finally { applying = false }
    }

    /** The chips of the row [row] ("Second line" or "Quote of the day") (tests). */
    fun chipsForTest(row: String): List<TextView> = chipGroups[row]?.chips?.map { it.first }.orEmpty()

    /** The switch whose label is [label] (tests). */
    fun switchForTest(label: String): Switch? = switches[label]

    /** The "Your name" field (tests). */
    fun nameFieldForTest(): EditText = nameField

    // ---- UI -----------------------------------------------------------------------------------

    private fun buildUi(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val width = minOf(resources.displayMetrics.widthPixels - dpi(32), dpi(760))
        col.addView(text(TITLE, 30f, Palette.textPrimary, bold = true), lp(top = 0, bottom = 8))

        col.addView(sectionTitle(SECTION_GREETING), lp(top = 24, bottom = 8))
        val greeting = group()
        greeting.addView(text(ROW_NAME, 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(16) })
        nameField = EditText(this).apply {
            hint = NAME_HINT
            setHintTextColor(Palette.textSecondary)
            setTextColor(Palette.textPrimary)
            textSize = 20f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            filters = arrayOf(InputFilter.LengthFilter(Prefs.MAX_GREETING_NAME))
            background = roundRect(Palette.placeholder, dpi(16).toFloat())
            setPadding(dpi(16), 0, dpi(16), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (!applying) Prefs.get(this@PersonalActivity)?.greetingName = s?.toString().orEmpty()
                }
            })
        }
        needsPrefs.add(nameField)
        greeting.addView(nameField, rowLp().apply { topMargin = dpi(8); height = dpi(64) })
        greeting.addView(text(ROW_LINE, 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(16) })
        greeting.addView(
            chipRow(ROW_LINE, listOf(CHIP_NONE to Prefs.LINE_NONE, CHIP_DATE to Prefs.LINE_DATE, CHIP_PRAYER to Prefs.LINE_PRAYER), { it.greetingLine }) { p, v -> p.greetingLine = v },
            rowLp().apply { topMargin = dpi(8) },
        )
        greeting.addView(View(this), LinearLayout.LayoutParams(1, dpi(16)))
        col.addView(greeting, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(SECTION_QUOTE), lp(top = 0, bottom = 8))
        val quote = group()
        quote.addView(
            chipRow(SECTION_QUOTE, listOf(CHIP_ALL to Prefs.QUOTES_ALL, CHIP_EN to Prefs.QUOTES_EN, CHIP_AR to Prefs.QUOTES_AR), { it.quoteSet }) { p, v -> p.quoteSet = v },
            rowLp().apply { topMargin = dpi(16); bottomMargin = dpi(16) },
        )
        col.addView(quote, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(SECTION_TIMER), lp(top = 0, bottom = 8))
        val timer = group()
        timer.addView(switchRow(ROW_BEEP, { it.timerBeep }) { p, v -> p.timerBeep = v }, rowLp().apply { topMargin = dpi(8); bottomMargin = dpi(8) })
        col.addView(timer, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(SECTION_IDLE), lp(top = 0, bottom = 8))
        val idle = group()
        idle.addView(text(ROW_IDLE, 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(16) })
        idle.addView(
            chipRow(ROW_IDLE, listOf(CHIP_OFF to 0, CHIP_1 to 1, CHIP_5 to 5, CHIP_10 to 10, CHIP_30 to 30).map { it.first to it.second.toString() }, { it.idleMinutes.toString() }) { p, v -> p.idleMinutes = v.toInt() },
            rowLp().apply { topMargin = dpi(8) },
        )
        idle.addView(text(IDLE_CAPTION, 18f, Palette.textSecondary), rowLp().apply { topMargin = dpi(12); bottomMargin = dpi(16) })
        col.addView(idle, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        val holder = FrameLayout(this)
        holder.addView(col, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        holder.setPadding(0, dpi(24), 0, 0)
        holder.isFocusableInTouchMode = true // the name field doesn't grab focus (and the keyboard) on open
        holder.post { holder.requestFocus() }
        return ScrollView(this).apply {
            setBackgroundColor(Palette.background)
            isFillViewport = true
            addView(holder)
        }
    }

    /** A row of single-choice chips: label → stored value. A tap writes at once and repaints the row. */
    private fun chipRow(key: String, options: List<Pair<String, String>>, current: (Prefs) -> String, write: (Prefs, String) -> Unit): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chips = ArrayList<Pair<TextView, String>>()
        for ((label, value) in options) {
            val chip = TextView(this).apply {
                text = label
                textSize = 20f
                gravity = Gravity.CENTER
                minWidth = dpi(72)
                minHeight = dpi(64)
                setPadding(dpi(20), 0, dpi(20), 0)
                isClickable = true
                setOnClickListener {
                    val p = Prefs.get(this@PersonalActivity) ?: return@setOnClickListener
                    write(p, value)
                    refresh()
                }
            }
            paintChip(chip, false)
            chips.add(chip to value)
            needsPrefs.add(chip)
            row.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dpi(8) })
        }
        chipGroups[key] = ChipGroup(chips, current)
        return row
    }

    /** A label with a switch at the end; a change writes at once. */
    private fun switchRow(label: String, current: (Prefs) -> Boolean, write: (Prefs, Boolean) -> Unit): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dpi(64) }
        row.addView(text(label, 22f, Palette.textPrimary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(this).apply {
            setOnCheckedChangeListener { _, checked ->
                if (!applying) Prefs.get(this@PersonalActivity)?.let { write(it, checked) }
            }
        }
        switches[label] = sw
        switchReaders[label] = current
        needsPrefs.add(sw)
        row.addView(sw)
        return row
    }

    private fun paintChip(chip: TextView, selected: Boolean) {
        chip.background = roundRect(if (selected) Palette.accent else Palette.placeholder, dpi(20).toFloat())
        chip.setTextColor(if (selected) Color.WHITE else Palette.textPrimary)
        chip.isSelected = selected
    }

    private fun lp(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dpi(top); bottomMargin = dpi(bottom) }

    private fun rowLp() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { leftMargin = dpi(20); rightMargin = dpi(20) }

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = sp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun sectionTitle(s: String) = text(s, 22f, Palette.textSecondary, bold = true).apply { setPadding(dpi(8), 0, 0, 0) }

    private fun group() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(Palette.card, dpi(24).toFloat())
    }

    companion object {
        const val TITLE = "Personal"
        const val SECTION_GREETING = "Greeting"
        const val ROW_NAME = "Your name"
        const val NAME_HINT = "Shown on the Greeting card"
        const val ROW_LINE = "Second line"
        const val CHIP_NONE = "None"
        const val CHIP_DATE = "Date"
        const val CHIP_PRAYER = "Next prayer"
        const val SECTION_QUOTE = "Quote of the day"
        const val CHIP_ALL = "All"
        const val CHIP_EN = "English"
        const val CHIP_AR = "Arabic proverbs"
        const val SECTION_TIMER = "Timer"
        const val ROW_BEEP = "Beep when a timer ends"
        const val SECTION_IDLE = "Idle clock"
        const val ROW_IDLE = "Show a dim clock after"
        const val CHIP_OFF = "Off"
        const val CHIP_1 = "1 min"
        const val CHIP_5 = "5 min"
        const val CHIP_10 = "10 min"
        const val CHIP_30 = "30 min"
        const val IDLE_CAPTION = "Only while Song Home is on screen. Touch to wake."
    }
}
