package app.songhome.launcher.settings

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
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.UsageCounts
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.roundRect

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
        col.addView(text(TITLE, 30f, Palette.textPrimary, bold = true), lp(top = 0, bottom = 8))
        col.addView(text(PAGES_CAPTION, 16f, Palette.textSecondary), lp(top = 0, bottom = 8).apply { marginStart = dpi(8) })

        col.addView(sectionTitle(SECTION_GESTURES), lp(top = 24, bottom = 8))
        val gestures = group()
        gestures.addView(switchRow(ROW_SWIPE_UP, { it.swipeUpApps }) { p, on -> p.swipeUpApps = on })
        gestures.addView(switchRow(ROW_DOUBLE_TAP, { it.doubleTapDim }) { p, on -> p.doubleTapDim = on })
        gestures.addView(text(DOUBLE_TAP_CAPTION, 16f, Palette.textSecondary), rowLp())
        gestures.addView(switchRow(ROW_QUICK, { it.cardQuickOptions }) { p, on -> p.cardQuickOptions = on })
        gestures.addView(View(this), LinearLayout.LayoutParams(1, dpi(12)))
        col.addView(gestures, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(SECTION_DOCK), lp(top = 0, bottom = 8))
        val dockGroup = group()
        dockGroup.addView(text(ROW_SLOTS, 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(16) })
        dockGroup.addView(
            chipRow((4..8).map { it.toString() to it.toString() }, { it.dockSlots.toString() }) { p, v -> p.dockSlots = v.toInt() },
            rowLp().apply { topMargin = dpi(8) },
        )
        dockGroup.addView(switchRow(ROW_LABELS, { it.dockLabels }) { p, on -> p.dockLabels = on })
        dockGroup.addView(text(ROW_POSITION, 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(8) })
        dockGroup.addView(
            chipRow(listOf(CHIP_BOTTOM to Prefs.DOCK_BOTTOM, CHIP_LEFT to Prefs.DOCK_LEFT), { it.dockPortraitPosition }) { p, v -> p.dockPortraitPosition = v },
            rowLp().apply { topMargin = dpi(8) },
        )
        dockGroup.addView(View(this), LinearLayout.LayoutParams(1, dpi(16)))
        col.addView(dockGroup, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(SECTION_APP_LIST), lp(top = 0, bottom = 8))
        val appList = group()
        appList.addView(text(ROW_SORT, 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(16) })
        appList.addView(
            chipRow(listOf(CHIP_AZ to Prefs.SORT_AZ, CHIP_USED to Prefs.SORT_USED), { it.appSort }) { p, v -> p.appSort = v },
            rowLp().apply { topMargin = dpi(8) },
        )
        hiddenTitle = text(hiddenTitleText(0), 22f, Palette.textPrimary)
        appList.addView(buttonRow(hiddenTitle, BTN_MANAGE) { toggleHidden() }, rowLp().apply { topMargin = dpi(16) })
        hiddenList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        appList.addView(hiddenList, rowLp())
        appList.addView(buttonRow(text(ROW_CLEAR, 22f, Palette.textPrimary), BTN_CLEAR) { UsageCounts.clear(this) }, rowLp().apply { topMargin = dpi(8) })
        appList.addView(View(this), LinearLayout.LayoutParams(1, dpi(16)))
        col.addView(appList, lp())
        col.addView(View(this), LinearLayout.LayoutParams(1, dpi(32)))

        col.addView(sectionTitle(SECTION_LOCK), lp(top = 0, bottom = 8))
        val lockGroup = group()
        lockGroup.addView(switchRow(ROW_LOCK, { it.layoutLocked }) { p, on -> p.layoutLocked = on })
        needsPrefs.remove(switches.getValue(ROW_LOCK)) // enabled by applyLockState instead
        lockGroup.addView(text(LOCK_CAPTION, 16f, Palette.textSecondary), rowLp())
        lockGroup.addView(lockButton(BTN_SET_PIN) { PinDialog.show(this, PinDialog.Mode.NEW) { pin -> if (pin != null) Lock.setPin(this, pin) { refresh() } } })
        lockGroup.addView(lockButton(BTN_CHANGE_PIN) { PinDialog.show(this, PinDialog.Mode.NEW) { pin -> if (pin != null) Lock.setPin(this, pin) { refresh() } } })
        lockGroup.addView(lockButton(BTN_REMOVE_PIN) { Lock.clearPin(this); pinUnlocked = false; refresh() })
        lockGroup.addView(lockButton(BTN_UNLOCK) {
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

    private fun hiddenTitleText(n: Int) = "Hidden apps ($n)"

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
            hiddenList.addView(buttonRow(text(labelCache[c] ?: c, 20f, Palette.textPrimary), BTN_SHOW) {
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
        switches[ROW_LOCK]?.let { it.isEnabled = open; it.alpha = if (open) 1f else 0.4f }
        fun show(label: String, visible: Boolean, enabled: Boolean) {
            val b = lockButtons[label] ?: return
            b.visibility = if (visible) View.VISIBLE else View.GONE
            b.isEnabled = enabled
            b.alpha = if (enabled) 1f else 0.4f
        }
        show(BTN_SET_PIN, !hasPin, prefsReady)
        show(BTN_CHANGE_PIN, hasPin, open)
        show(BTN_REMOVE_PIN, hasPin, open)
        show(BTN_UNLOCK, hasPin && !pinUnlocked, prefsReady)
    }

    /** `.PinReset` enabled from Remote ADB Shell: Lock clears the lock and the PIN (off main); say so. */
    private fun checkPinReset() {
        val app = applicationContext
        Background.run {
            if (Lock.checkResetBlocking(app)) Background.post {
                if (isDestroyed) return@post
                pinUnlocked = false
                Toast.makeText(this, PinDialog.CLEARED, Toast.LENGTH_LONG).show()
                refresh()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        checkPinReset()
    }

    private fun sectionTitle(s: String) = text(s, 22f, Palette.textSecondary, bold = true).apply { setPadding(dpi(8), 0, 0, 0) }

    private fun group() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(Palette.card, dpi(24).toFloat())
    }

    companion object {
        const val TITLE = "Home screen options"
        const val PAGES_CAPTION = "Add or remove pages from edit mode: long-press the home screen, then Pages."
        const val SECTION_GESTURES = "Gestures"
        const val ROW_SWIPE_UP = "Swipe up for all apps"
        const val ROW_DOUBLE_TAP = "Double-tap to dim"
        const val DOUBLE_TAP_CAPTION = "Double-tap an empty spot to darken Song Home. Tap again to undo."
        const val ROW_QUICK = "Long-press a card for quick options"
        const val SECTION_DOCK = "Dock"
        const val ROW_SLOTS = "App slots"
        const val ROW_LABELS = "Show app names"
        const val ROW_POSITION = "Dock position (portrait)"
        const val CHIP_BOTTOM = "Bottom"
        const val CHIP_LEFT = "Left side"
        const val SECTION_APP_LIST = "App list"
        const val ROW_SORT = "Sort"
        const val CHIP_AZ = "A–Z"
        const val CHIP_USED = "Most used"
        const val BTN_MANAGE = "Manage"
        const val BTN_SHOW = "Show"
        const val ROW_CLEAR = "Clear launch counts"
        const val BTN_CLEAR = "Clear"
        const val SECTION_LOCK = "Lock"
        const val ROW_LOCK = "Lock layout"
        const val LOCK_CAPTION = "Stops edit mode and long-press menus. Settings and \"Use BYD home screen\" always work."
        const val BTN_SET_PIN = "Set PIN…"
        const val BTN_CHANGE_PIN = "Change PIN…"
        const val BTN_REMOVE_PIN = "Remove PIN"
        const val BTN_UNLOCK = "Unlock settings"
    }
}
