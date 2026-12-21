package app.songhome.launcher.settings

import app.songhome.launcher.ui.applyLanguageDirection
import app.songhome.launcher.ui.userText
import android.app.Activity
import android.app.AlertDialog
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
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.R
import app.songhome.launcher.util.Lang
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.roundRect

/**
 * Settings → Personal: the greeting card's name and second line, the quote of the day's set and (in later steps) the timer,
 * idle clock and valet mode. Every control writes its [Prefs] value at once; Home rebuilds when it resumes. Controls stay
 * disabled until the prefs have loaded (they load off the main thread). Nothing here touches the disk on the main thread.
 */
class PersonalActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))

    private val switches = HashMap<String, Switch>()
    private val switchReaders = HashMap<String, (Prefs) -> Boolean>()
    private val needsPrefs = ArrayList<View>()
    private val chipGroups = LinkedHashMap<String, ChipGroup>()
    private lateinit var nameField: EditText
    private lateinit var valetSwitch: Switch
    private val cardChecks = ArrayList<CheckBox>()
    private lateinit var appsTitle: TextView
    private lateinit var chooseButton: TextView
    private lateinit var unlockButton: TextView
    private var appsDialog: AlertDialog? = null

    /** The PIN was entered on this screen (for as long as it stays open): the card list and app chooser may change. */
    private var unlocked = false

    private class ChipGroup(val chips: List<Pair<TextView, String>>, val current: (Prefs) -> String)

    /** True while [refresh] sets the controls, so their listeners don't write the same values back. */
    private var applying = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.ensureLoading(this)
        setContentView(buildUi())
        applyLanguageDirection()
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
            valetSwitch.isChecked = p.valetOn
            val picks = p.valetCards
            for (c in cardChecks) c.isChecked = (c.tag as String) in picks
            appsTitle.text = hiddenAppsTitle(p.valetApps.size)
            val listOpen = !p.hasPin || unlocked
            for (c in cardChecks) { c.isEnabled = listOpen; c.alpha = if (listOpen) 1f else 0.4f }
            chooseButton.isEnabled = listOpen
            chooseButton.alpha = if (listOpen) 1f else 0.4f
            unlockButton.visibility = if (listOpen) View.GONE else View.VISIBLE
        } finally { applying = false }
    }

    /** The valet switch (tests). */
    fun valetSwitchForTest(): Switch = valetSwitch

    /** The "Hidden cards" checkboxes, in Settings order (tests). */
    fun cardChecksForTest(): List<CheckBox> = cardChecks

    /** The "Hidden apps" chooser while it is open (tests). */
    fun appsDialogOrNull(): AlertDialog? = appsDialog?.takeIf { it.isShowing }

    override fun onDestroy() {
        appsDialog?.dismiss()
        super.onDestroy()
    }

    /** Valet mode on: never needs the PIN. Off: needs it when one is set. */
    private fun onValetToggled(checked: Boolean) {
        val p = Prefs.get(this) ?: return
        if (checked) { p.valetOn = true; return }
        if (!p.hasPin || unlocked) { p.valetOn = false; return }
        applying = true
        valetSwitch.isChecked = true // stays on until the PIN is right
        applying = false
        askPin { Prefs.get(this)?.valetOn = false; refresh() }
    }

    /** Asks for the PIN; runs [then] only when it was right (and unlocks the rest of the valet controls). */
    private fun askPin(then: () -> Unit = {}) {
        PinDialog.show(this, PinDialog.Mode.ENTER) { pin ->
            if (isDestroyed) return@show
            // null = cancelled, or the hold-to-clear rescue already turned valet/PIN off: either way re-read the prefs.
            if (pin != null) { unlocked = true; then() }
            refresh()
        }
    }

    private fun hiddenAppsTitle(n: Int) = Lang.digits(this, getString(ROW_HIDDEN_APPS, n))

    /** Lists the installed apps (off the main thread) and lets the driver tick the ones valet mode hides. */
    private fun chooseApps() {
        val p = Prefs.get(this) ?: return
        if (p.hasPin && !unlocked) return
        val app = applicationContext
        Background.run {
            val entries = try {
                AppCatalog.get(app).launchable().filter { it.component.substringBefore('/') != app.packageName }
                    .distinctBy { it.component.substringBefore('/') }
            } catch (e: RuntimeException) { emptyList() }
            Background.post { if (!isDestroyed) showAppsDialog(entries.map { it.component.substringBefore('/') to it.label }) }
        }
    }

    private fun showAppsDialog(apps: List<Pair<String, String>>) {
        val p = Prefs.get(this) ?: return
        val chosen = p.valetApps
        val sorted = apps.sortedBy { it.second.lowercase() }
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(ROW_HIDDEN_APPS_DIALOG))
            .setMultiChoiceItems(sorted.map { it.second }.toTypedArray(), BooleanArray(sorted.size) { sorted[it].first in chosen }) { _, i, on ->
                val prefs = Prefs.get(this) ?: return@setMultiChoiceItems
                val pkg = sorted[i].first
                prefs.valetApps = if (on) prefs.valetApps + pkg else prefs.valetApps - pkg
                appsTitle.text = hiddenAppsTitle(prefs.valetApps.size)
            }
            .setPositiveButton(getString(DONE), null)
            .create()
        appsDialog?.dismiss()
        appsDialog = dialog
        dialog.show()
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
        col.addView(text(getString(TITLE), 30f, Palette.textPrimary, bold = true), lp(top = 0, bottom = 8))

        col.addView(sectionTitle(getString(SECTION_GREETING)), lp(top = 24, bottom = 8))
        val greeting = group()
        greeting.addView(text(getString(ROW_NAME), 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(16) })
        nameField = EditText(this).apply {
            hint = getString(NAME_HINT)
            setHintTextColor(Palette.textSecondary)
            setTextColor(Palette.textPrimary)
            textSize = 20f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            userText()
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
        greeting.addView(text(getString(ROW_LINE), 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(16) })
        greeting.addView(
            chipRow(getString(ROW_LINE), listOf(getString(CHIP_NONE) to Prefs.LINE_NONE, getString(CHIP_DATE) to Prefs.LINE_DATE, getString(CHIP_PRAYER) to Prefs.LINE_PRAYER), { it.greetingLine }) { p, v -> p.greetingLine = v },
            rowLp().apply { topMargin = dpi(8) },
        )
        greeting.addView(View(this), LinearLayout.LayoutParams(1, dpi(16)))
        col.addView(greeting, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(getString(SECTION_QUOTE)), lp(top = 0, bottom = 8))
        val quote = group()
        quote.addView(
            chipRow(getString(SECTION_QUOTE), listOf(getString(CHIP_ALL) to Prefs.QUOTES_ALL, getString(CHIP_EN) to Prefs.QUOTES_EN, getString(CHIP_AR) to Prefs.QUOTES_AR, getString(CHIP_QURAN) to Prefs.QUOTES_QURAN), { it.quoteSet }) { p, v -> p.quoteSet = v },
            rowLp().apply { topMargin = dpi(16); bottomMargin = dpi(16) },
        )
        quote.addView(text(getString(CAPTION_QURAN), 16f, Palette.textSecondary), rowLp().apply { bottomMargin = dpi(16) })
        col.addView(quote, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(getString(SECTION_TIMER)), lp(top = 0, bottom = 8))
        val timer = group()
        timer.addView(switchRow(getString(ROW_BEEP), { it.timerBeep }) { p, v -> p.timerBeep = v }, rowLp().apply { topMargin = dpi(8); bottomMargin = dpi(8) })
        col.addView(timer, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(getString(SECTION_IDLE)), lp(top = 0, bottom = 8))
        val idle = group()
        idle.addView(text(getString(ROW_IDLE), 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(16) })
        idle.addView(
            chipRow(getString(ROW_IDLE), listOf(0, 1, 5, 10, 30).map { (if (it == 0) getString(R.string.choice_off) else Lang.digits(this, getString(R.string.dur_min, it))) to it.toString() }, { it.idleMinutes.toString() }) { p, v -> p.idleMinutes = v.toInt() },
            rowLp().apply { topMargin = dpi(8) },
        )
        idle.addView(text(getString(IDLE_CAPTION), 18f, Palette.textSecondary), rowLp().apply { topMargin = dpi(12); bottomMargin = dpi(16) })
        col.addView(idle, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(getString(SECTION_VALET)), lp(top = 0, bottom = 8))
        val valet = group()
        valet.addView(valetRow(), rowLp().apply { topMargin = dpi(8) })
        valet.addView(text(getString(VALET_CAPTION), 18f, Palette.textSecondary), rowLp().apply { topMargin = dpi(4); bottomMargin = dpi(8) })
        valet.addView(text(getString(ROW_HIDDEN_CARDS), 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(12) })
        for ((type, label) in Valet.CARD_CHOICES) {
            val box = CheckBox(this).apply {
                text = getString(label)
                textSize = 20f
                setTextColor(Palette.textPrimary)
                tag = type.name
                minimumHeight = dpi(56)
                setOnCheckedChangeListener { _, on ->
                    if (applying) return@setOnCheckedChangeListener
                    val p = Prefs.get(this@PersonalActivity) ?: return@setOnCheckedChangeListener
                    p.valetCards = if (on) p.valetCards + type.name else p.valetCards - type.name
                }
            }
            cardChecks.add(box)
            needsPrefs.add(box)
            valet.addView(box, rowLp())
        }
        val appsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dpi(64) }
        appsTitle = text(hiddenAppsTitle(2), 22f, Palette.textPrimary)
        appsRow.addView(appsTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        chooseButton = pillButton(getString(BTN_CHOOSE)) { chooseApps() }
        appsRow.addView(chooseButton)
        valet.addView(appsRow, rowLp().apply { topMargin = dpi(12) })
        unlockButton = pillButton(getString(BTN_UNLOCK)) { askPin() }
        unlockButton.visibility = View.GONE
        valet.addView(unlockButton, rowLp().apply { topMargin = dpi(8); bottomMargin = dpi(16) })
        col.addView(valet, lp())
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
            row.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dpi(8) })
        }
        chipGroups[key] = ChipGroup(chips, current)
        return row
    }

    private fun valetRow(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dpi(64) }
        row.addView(text(getString(ROW_VALET), 22f, Palette.textPrimary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        valetSwitch = Switch(this).apply { setOnCheckedChangeListener { _, checked -> if (!applying) onValetToggled(checked) } }
        switches[getString(ROW_VALET)] = valetSwitch
        needsPrefs.add(valetSwitch)
        row.addView(valetSwitch)
        return row
    }

    private fun pillButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 20f
        gravity = Gravity.CENTER
        minWidth = dpi(96)
        minHeight = dpi(64)
        setPadding(dpi(24), 0, dpi(24), 0)
        setTextColor(Palette.textPrimary)
        background = roundRect(Palette.placeholder, dpi(20).toFloat())
        isClickable = true
        setOnClickListener { if (isEnabled) onClick() }
        needsPrefs.add(this)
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
            .apply { marginStart = dpi(20); marginEnd = dpi(20) }

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = sp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun sectionTitle(s: String) = text(s, 22f, Palette.textSecondary, bold = true).apply { setPaddingRelative(dpi(8), 0, 0, 0) }

    private fun group() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(Palette.card, dpi(24).toFloat())
    }

    companion object {
        val TITLE = R.string.personal_title
        val SECTION_GREETING = R.string.personal_sec_greeting
        val ROW_NAME = R.string.personal_your_name
        val NAME_HINT = R.string.personal_name_hint
        val ROW_LINE = R.string.personal_second_line
        val CHIP_NONE = R.string.line_none
        val CHIP_DATE = R.string.line_date
        val CHIP_PRAYER = R.string.line_prayer
        val SECTION_QUOTE = R.string.personal_sec_quote
        val CHIP_ALL = R.string.quotes_all
        val CHIP_EN = R.string.quotes_english
        val CHIP_AR = R.string.quotes_arabic
        val CHIP_QURAN = R.string.quotes_quran
        val CAPTION_QURAN = R.string.quotes_quran_credit
        val SECTION_TIMER = R.string.personal_sec_timer
        val ROW_BEEP = R.string.personal_timer_beep
        val SECTION_IDLE = R.string.personal_sec_idle
        val ROW_IDLE = R.string.personal_idle_after
        val CHIP_OFF = R.string.choice_off
        val IDLE_CAPTION = R.string.personal_idle_caption
        val SECTION_VALET = R.string.personal_sec_valet
        val ROW_VALET = R.string.valet_switch
        val VALET_CAPTION = R.string.valet_caption
        val ROW_HIDDEN_CARDS = R.string.valet_hidden_cards
        val ROW_HIDDEN_APPS = R.string.valet_hidden_apps
        val ROW_HIDDEN_APPS_DIALOG = R.string.valet_hidden_apps_title
        val BTN_CHOOSE = R.string.btn_choose
        val BTN_UNLOCK = R.string.valet_unlock
        val DONE = R.string.btn_done
    }
}
