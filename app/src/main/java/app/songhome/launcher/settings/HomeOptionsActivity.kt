package app.songhome.launcher.settings

import app.songhome.launcher.ui.applyLanguageDirection
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import app.songhome.launcher.Background
import app.songhome.launcher.R
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.UsageCounts
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.roundRect
import app.songhome.launcher.util.Lang

/**
 * Settings → Home screen options: gestures, dock and the app list (sort, hidden apps, launch counts) and the lock (with an optional PIN that guards only that section). Every control
 * writes its [Prefs] value at once; Home picks the change up when it resumes. Controls stay disabled until the
 * prefs have loaded (they load off the main thread). Nothing here touches the disk on the main thread.
 */
class HomeOptionsActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))

    private val switches = HashMap<String, Switch>()
    private val switchValue = HashMap<String, (Prefs) -> Boolean>()
    private val needsPrefs = ArrayList<View>()
    private val chipGroups = ArrayList<ChipGroup>()

    private class ChipGroup(val chips: List<Pair<TextView, String>>, val current: (Prefs) -> String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.ensureLoading(this)
        setContentView(buildUi())
        applyLanguageDirection()
        setPrefsControls(false)
        Prefs.whenLoaded(this) {
            if (isDestroyed) return@whenLoaded
            setPrefsControls(true)
            prefsReady = true
            refresh()
        }
    }

    private fun setPrefsControls(enabled: Boolean) {
        for (v in needsPrefs) { v.isEnabled = enabled; v.alpha = if (enabled) 1f else 0.4f }
    }

    /** True while [refresh] sets the switches, so their listeners don't write the same values back. */
    private var applying = false

    /** Shows the stored values on the switches. */
    private fun refresh() {
        val p = Prefs.get(this) ?: return
        for (g in chipGroups) {
            val now = g.current(p)
            for ((chip, value) in g.chips) paintChip(chip, value == now)
        }
        if (::hiddenTitle.isInitialized) {
            hiddenTitle.text = hiddenTitleText(p.hiddenApps.size)
            if (hiddenOpen) loadHiddenLabels()
        }
        applying = true
        try {
            for ((row, sw) in switches) {
                val want = switchValue.getValue(row)(p)
                if (sw.isChecked != want) sw.isChecked = want
            }
        } finally { applying = false }
        applyLockState()
    }

    internal fun refreshForTest() = refresh()

    /** The chip labelled [label] under the "App slots" / "Dock position (portrait)" rows (tests). */
    fun chipForTest(label: String): TextView? = chipGroups.flatMap { it.chips }.firstOrNull { it.first.text == label }?.first

    /** The switch whose label is [label] (tests). */
    fun switchForTest(label: String): Switch? = switches[label]

    // ---- UI -----------------------------------------------------------------------------------

    private fun buildUi(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val width = minOf(resources.displayMetrics.widthPixels - dpi(32), dpi(760))
        col.addView(text(getString(TITLE), 30f, Palette.textPrimary, bold = true), lp(top = 0, bottom = 8))
        col.addView(text(getString(PAGES_CAPTION), 16f, Palette.textSecondary), lp(top = 0, bottom = 8).apply { marginStart = dpi(8) })

        col.addView(sectionTitle(getString(SECTION_GESTURES)), lp(top = 24, bottom = 8))
        val gestures = group()
        gestures.addView(switchRow(getString(ROW_SWIPE_UP), { it.swipeUpApps }) { p, on -> p.swipeUpApps = on })
        gestures.addView(switchRow(getString(ROW_DOUBLE_TAP), { it.doubleTapDim }) { p, on -> p.doubleTapDim = on })
        gestures.addView(text(getString(DOUBLE_TAP_CAPTION), 16f, Palette.textSecondary), rowLp())
        gestures.addView(switchRow(getString(ROW_QUICK), { it.cardQuickOptions }) { p, on -> p.cardQuickOptions = on })
        gestures.addView(View(this), LinearLayout.LayoutParams(1, dpi(12)))
        col.addView(gestures, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(getString(SECTION_DOCK)), lp(top = 0, bottom = 8))
        val dockGroup = group()
        dockGroup.addView(text(getString(ROW_SLOTS), 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(16) })
        dockGroup.addView(
            chipRow((4..8).map { Lang.number(this, it) to it.toString() }, { it.dockSlots.toString() }) { p, v -> p.dockSlots = v.toInt() },
            rowLp().apply { topMargin = dpi(8) },
        )
        dockGroup.addView(switchRow(getString(ROW_LABELS), { it.dockLabels }) { p, on -> p.dockLabels = on })
        dockGroup.addView(text(getString(ROW_POSITION), 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(8) })
        dockGroup.addView(
            chipRow(listOf(getString(CHIP_BOTTOM) to Prefs.DOCK_BOTTOM, getString(CHIP_LEFT) to Prefs.DOCK_LEFT), { it.dockPortraitPosition }) { p, v -> p.dockPortraitPosition = v },
            rowLp().apply { topMargin = dpi(8) },
        )
        dockGroup.addView(View(this), LinearLayout.LayoutParams(1, dpi(16)))
        col.addView(dockGroup, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(getString(SECTION_APP_LIST)), lp(top = 0, bottom = 8))
        val appList = group()
        appList.addView(text(getString(ROW_SORT), 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(16) })
        appList.addView(
            chipRow(listOf(getString(CHIP_AZ) to Prefs.SORT_AZ, getString(CHIP_USED) to Prefs.SORT_USED), { it.appSort }) { p, v -> p.appSort = v },
            rowLp().apply { topMargin = dpi(8) },
        )
        hiddenTitle = text(hiddenTitleText(0), 22f, Palette.textPrimary)
        appList.addView(buttonRow(hiddenTitle, getString(BTN_MANAGE)) { toggleHidden() }, rowLp().apply { topMargin = dpi(16) })
        hiddenList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        appList.addView(hiddenList, rowLp())
        appList.addView(buttonRow(text(getString(ROW_CLEAR), 22f, Palette.textPrimary), getString(BTN_CLEAR)) { UsageCounts.clear(this) }, rowLp().apply { topMargin = dpi(8) })
        appList.addView(View(this), LinearLayout.LayoutParams(1, dpi(16)))
        col.addView(appList, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(getString(SECTION_LOCK)), lp(top = 0, bottom = 8))
        val lockGroup = group()
        lockGroup.addView(switchRow(getString(ROW_LOCK), { it.layoutLocked }) { p, on -> p.layoutLocked = on })
        needsPrefs.remove(switches.getValue(getString(ROW_LOCK))) // enabled by applyLockState instead
        lockGroup.addView(text(getString(LOCK_CAPTION), 16f, Palette.textSecondary), rowLp())
        lockGroup.addView(lockButton(getString(BTN_SET_PIN)) { PinDialog.show(this, PinDialog.Mode.NEW) { pin -> if (pin != null) Lock.setPin(this, pin) { refresh() } } })
        lockGroup.addView(lockButton(getString(BTN_CHANGE_PIN)) { PinDialog.show(this, PinDialog.Mode.NEW) { pin -> if (pin != null) Lock.setPin(this, pin) { refresh() } } })
        lockGroup.addView(lockButton(getString(BTN_REMOVE_PIN)) { Lock.clearPin(this); pinUnlocked = false; refresh() })
        lockGroup.addView(lockButton(getString(BTN_UNLOCK)) {
            PinDialog.show(this, PinDialog.Mode.ENTER) { pin -> if (pin != null) pinUnlocked = true; refresh() }
        })
        lockGroup.addView(View(this), LinearLayout.LayoutParams(1, dpi(12)))
        col.addView(lockGroup, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        val holder = FrameLayout(this)
        holder.addView(col, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        holder.setPadding(0, dpi(24), 0, 0)
        return ScrollView(this).apply {
            setBackgroundColor(Palette.background)
            isFillViewport = true
            addView(holder)
        }
    }

    // ---- app list: hidden apps ---------------------------------------------------------------------------------

    private lateinit var hiddenTitle: TextView
    private lateinit var hiddenList: LinearLayout
    private var hiddenOpen = false
    private val labelCache = HashMap<String, String>()

    private fun hiddenTitleText(n: Int) = Lang.digits(this, getString(R.string.opt_hidden_apps, n))

    private fun toggleHidden() {
        hiddenOpen = !hiddenOpen
        hiddenList.visibility = if (hiddenOpen) View.VISIBLE else View.GONE
        if (hiddenOpen) loadHiddenLabels()
    }

    /** Looks up the names of the hidden apps off the main thread, then lists them. */
    private fun loadHiddenLabels() {
        val hidden = Prefs.get(this)?.hiddenApps ?: return
        val missing = hidden.filter { it !in labelCache }
        if (missing.isEmpty()) return showHidden()
        val catalog = AppCatalog.get(this)
        Background.run {
            val found = missing.associateWith { catalog.label(it) }
            Background.post { if (!isDestroyed) { labelCache.putAll(found); showHidden() } }
        }
    }

    private fun showHidden() {
        val hidden = Prefs.get(this)?.hiddenApps ?: return
        hiddenTitle.text = hiddenTitleText(hidden.size)
        hiddenList.removeAllViews()
        if (!hiddenOpen || hidden.any { it !in labelCache }) return
        for (c in hidden.sortedBy { (labelCache[it] ?: it).lowercase() }) {
            hiddenList.addView(buttonRow(text(labelCache[c] ?: c, 20f, Palette.textPrimary), getString(BTN_SHOW)) {
                Prefs.get(this)?.let { p -> p.hiddenApps = p.hiddenApps - c }
                showHidden()
            }, rowLp().apply { marginStart = 0; marginEnd = 0; topMargin = dpi(4) })
        }
    }

    /** [label] on the left, a button on the right. */
    private fun buttonRow(label: TextView, buttonText: String, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val b = TextView(this).apply {
            text = buttonText
            textSize = 20f
            gravity = Gravity.CENTER
            minWidth = dpi(96)
            minHeight = dpi(64)
            setPadding(dpi(20), 0, dpi(20), 0)
            isClickable = true
            setTextColor(Palette.textPrimary)
            background = roundRect(Palette.placeholder, dpi(20).toFloat())
            setOnClickListener { onClick() }
        }
        needsPrefs.add(b)
        row.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return row
    }

    private fun switchRow(row: String, value: (Prefs) -> Boolean, write: (Prefs, Boolean) -> Unit): View {
        val sw = Switch(this).apply {
            text = row
            textSize = 22f
            setTextColor(Palette.textPrimary)
            minHeight = dpi(72)
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Palette.accent, 0xFFBDBDBD.toInt())
            )
            // Not a click listener: a thumb drag calls setChecked and never performs a click.
            setOnCheckedChangeListener { _, checked -> if (!applying) Prefs.get(this@HomeOptionsActivity)?.let { write(it, checked) } }
            layoutParams = rowLp()
        }
        switches[row] = sw
        switchValue[row] = value
        needsPrefs.add(sw)
        return sw
    }

    /** A row of single-choice chips: label → stored value. A tap writes at once and repaints the row. */
    private fun chipRow(options: List<Pair<String, String>>, current: (Prefs) -> String, write: (Prefs, String) -> Unit): View {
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
                    val p = Prefs.get(this@HomeOptionsActivity) ?: return@setOnClickListener
                    write(p, value)
                    refresh()
                }
            }
            paintChip(chip, false)
            chips.add(chip to value)
            needsPrefs.add(chip)
            row.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dpi(8) })
        }
        chipGroups.add(ChipGroup(chips, current))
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

    // ---- lock ----------------------------------------------------------------------------------------------

    private val lockButtons = LinkedHashMap<String, TextView>()
    private var prefsReady = false
    private var pinUnlocked = false

    private fun lockButton(label: String, onClick: () -> Unit): View {
        val b = TextView(this).apply {
            text = label
            textSize = 20f
            gravity = Gravity.CENTER
            minHeight = dpi(64)
            setPadding(dpi(20), 0, dpi(20), 0)
            isClickable = true
            setTextColor(Palette.textPrimary)
            background = roundRect(Palette.placeholder, dpi(20).toFloat())
            setOnClickListener { onClick() }
        }
        lockButtons[label] = b
        return b.also { it.layoutParams = rowLp().apply { topMargin = dpi(8) } }
    }

    /** With a PIN set, the Lock rows stay disabled until "Unlock settings" has been answered. Only this section is behind the PIN. */
    private fun applyLockState() {
        val p = Prefs.get(this)
        val hasPin = p?.hasPin == true
        val open = prefsReady && (!hasPin || pinUnlocked)
        switches[getString(ROW_LOCK)]?.let { it.isEnabled = open; it.alpha = if (open) 1f else 0.4f }
        fun show(label: String, visible: Boolean, enabled: Boolean) {
            val b = lockButtons[label] ?: return
            b.visibility = if (visible) View.VISIBLE else View.GONE
            b.isEnabled = enabled
            b.alpha = if (enabled) 1f else 0.4f
        }
        show(getString(BTN_SET_PIN), !hasPin, prefsReady)
        show(getString(BTN_CHANGE_PIN), hasPin, open)
        show(getString(BTN_REMOVE_PIN), hasPin, open)
        show(getString(BTN_UNLOCK), hasPin && !pinUnlocked, prefsReady)
    }

    /** `.PinReset` enabled from Remote ADB Shell: Lock clears the lock and the PIN (off main); say so. */
    private fun checkPinReset() {
        val app = applicationContext
        Background.run {
            if (Lock.checkResetBlocking(app)) Background.post {
                if (isDestroyed) return@post
                pinUnlocked = false
                Toast.makeText(this, getString(PinDialog.CLEARED), Toast.LENGTH_LONG).show()
                refresh()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        checkPinReset()
    }

    private fun sectionTitle(s: String) = text(s, 22f, Palette.textSecondary, bold = true).apply { setPaddingRelative(dpi(8), 0, 0, 0) }

    private fun group() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(Palette.card, dpi(24).toFloat())
    }

    companion object {
        val TITLE = R.string.opt_title
        val PAGES_CAPTION = R.string.opt_pages_caption
        val SECTION_GESTURES = R.string.opt_sec_gestures
        val ROW_SWIPE_UP = R.string.opt_swipe_up
        val ROW_DOUBLE_TAP = R.string.opt_double_tap
        val DOUBLE_TAP_CAPTION = R.string.opt_double_tap_caption
        val ROW_QUICK = R.string.opt_quick_options
        val SECTION_DOCK = R.string.opt_sec_dock
        val ROW_SLOTS = R.string.opt_dock_slots
        val ROW_LABELS = R.string.opt_dock_names
        val ROW_POSITION = R.string.opt_dock_position
        val CHIP_BOTTOM = R.string.opt_dock_bottom
        val CHIP_LEFT = R.string.opt_dock_left
        val SECTION_APP_LIST = R.string.opt_sec_applist
        val ROW_SORT = R.string.opt_sort
        val CHIP_AZ = R.string.opt_sort_az
        val CHIP_USED = R.string.opt_sort_used
        val BTN_MANAGE = R.string.btn_manage
        val BTN_SHOW = R.string.btn_show
        val ROW_CLEAR = R.string.opt_clear_counts
        val BTN_CLEAR = R.string.btn_clear
        val SECTION_LOCK = R.string.opt_sec_lock
        val ROW_LOCK = R.string.opt_lock_layout
        val LOCK_CAPTION = R.string.opt_lock_caption
        val BTN_SET_PIN = R.string.opt_set_pin
        val BTN_CHANGE_PIN = R.string.opt_change_pin
        val BTN_REMOVE_PIN = R.string.opt_remove_pin
        val BTN_UNLOCK = R.string.opt_unlock_settings
    }
}
