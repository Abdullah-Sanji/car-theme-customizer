package app.songhome.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import app.songhome.launcher.apps.IconPackInfo
import app.songhome.launcher.apps.IconPacks
import app.songhome.launcher.islamic.PrayerTimes
import app.songhome.launcher.look.DayNight
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.WallpaperFiles
import app.songhome.launcher.settings.WallpaperPickerActivity
import app.songhome.launcher.ui.Corner
import app.songhome.launcher.ui.Font
import app.songhome.launcher.ui.IconShape
import app.songhome.launcher.ui.IconSize
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.TextSize
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple
import app.songhome.launcher.ui.roundRect

/**
 * Settings → Style: how cards, their text and (in later versions) icons and backgrounds look. Every control
 * writes its [Prefs] value at once; Home picks the change up when it resumes. Controls stay disabled until the
 * prefs have loaded (they load off the main thread). Nothing here touches the disk on the main thread.
 */
class StyleActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))

    private class Chips(val row: String, val views: List<TextView>, val select: (Prefs) -> Int)

    private val chipRows = ArrayList<Chips>()
    private val switches = HashMap<String, Switch>()
    private val switchValue = HashMap<String, (Prefs) -> Boolean>()
    private val needsPrefs = ArrayList<View>()
    private var resetDialog: AlertDialog? = null
    private var packDialog: AlertDialog? = null
    private var packStatus: TextView? = null
    private var packRequest = 0
    private var slideshowSection: View? = null
    private var sunLine: TextView? = null
    private var nightStatus: TextView? = null
    private val nightSwatches = ArrayList<Pair<Int, View>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.ensureLoading(this)
        setContentView(buildUi())
        setPrefsControls(false)
        showSunTimes()
        Prefs.whenLoaded(this) {
            if (isDestroyed) return@whenLoaded
            setPrefsControls(true)
            refresh()
        }
    }

    override fun onDestroy() {
        resetDialog?.dismiss()
        resetDialog = null
        packDialog?.dismiss()
        packDialog = null
        super.onDestroy()
    }

    private fun setPrefsControls(enabled: Boolean) {
        for (v in needsPrefs) { v.isEnabled = enabled; v.alpha = if (enabled) 1f else 0.4f }
    }

    /** Shows the stored values on the chips and switches. */
    private fun refresh() {
        val p = Prefs.get(this) ?: return
        for (c in chipRows) {
            val sel = c.select(p)
            c.views.forEachIndexed { i, v -> styleChip(v, i == sel) }
        }
        for ((row, sw) in switches) {
            val want = switchValue.getValue(row)(p)
            if (sw.isChecked != want) sw.isChecked = want
        }
        refreshPackStatus(p.iconPack)
        slideshowSection?.visibility = if (p.wallpaperMode == "slideshow") View.VISIBLE else View.GONE
        nightStatus?.text = if (p.nightWallpaperPath != null) NIGHT_SET else NIGHT_NONE
        for ((color, v) in nightSwatches) styleNightSwatch(v, color, color == p.nightAccent)
    }

    @Deprecated("Activity result API (androidx.activity) is not on the classpath")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (Prefs.get(this) != null) refresh()
    }

    /** "Today in Amman: sunrise …, sunset …": the times are formatted off the main thread (the 12/24-hour setting is a binder read). */
    private fun showSunTimes() {
        Background.run {
            val now = System.currentTimeMillis()
            val sun = DayNight.sun(PrayerTimes.cityDate(now))
            val line = if (sun == null) SUN_NONE else {
                val fmt = android.text.format.DateFormat.getTimeFormat(this).apply {
                    timeZone = java.util.TimeZone.getTimeZone("GMT+03:00") // Amman, as the prayer times are
                }
                String.format(java.util.Locale.ROOT, SUN_LINE, fmt.format(java.util.Date(sun.first)), fmt.format(java.util.Date(sun.second)))
            }
            Background.post { if (!isDestroyed) sunLine?.text = line }
        }
    }

    private fun styleNightSwatch(v: View, color: Int, selected: Boolean) {
        if (v is TextView) { styleChip(v, selected); return }
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            if (selected) setStroke(dpi(5), Color.WHITE) else setStroke(dpi(2), 0x44FFFFFF)
        }
    }

    /** "None", the pack's label, or the missing text; the label needs PackageManager, so it is read off the main thread. */
    private fun refreshPackStatus(pkg: String) {
        val view = packStatus ?: return
        if (pkg.isEmpty()) { view.text = PACK_NONE; return }
        val r = ++packRequest
        Background.run {
            val label = IconPacks.installed(this).firstOrNull { it.pkg == pkg }?.label
            Background.post { if (r == packRequest && !isDestroyed) view.text = label ?: PACK_MISSING }
        }
    }

    private fun askIconPack() {
        Background.run {
            val packs = IconPacks.installed(this)
            Background.post { if (!isDestroyed) showIconPackDialog(packs) }
        }
    }

    private fun showIconPackDialog(packs: List<IconPackInfo>) {
        packDialog?.dismiss()
        val b = AlertDialog.Builder(this).setTitle(ROW_ICON_PACK)
        if (packs.isEmpty()) {
            b.setMessage(NO_PACKS).setPositiveButton("OK", null)
        } else {
            val rows = (listOf(PACK_NONE_ROW) + packs.map { it.label }).toTypedArray()
            b.setItems(rows) { _, which -> pick { p -> p.iconPack = if (which == 0) "" else packs[which - 1].pkg } }
        }
        packDialog = b.show()
    }

    // ---- test seams ---------------------------------------------------------------------------

    fun chipsForTest(row: String): List<TextView> = chipRows.first { it.row == row }.views

    fun switchForTest(row: String): Switch = switches.getValue(row)

    fun iconPackDialogOrNull(): AlertDialog? = packDialog?.takeIf { it.isShowing }

    fun iconPackStatusForTest(): String = packStatus?.text?.toString() ?: ""

    fun resetDialogOrNull(): AlertDialog? = resetDialog?.takeIf { it.isShowing }

    fun nightAccentSwatchesForTest(): List<View> = nightSwatches.map { it.second }

    fun nightPictureStatusForTest(): String = nightStatus?.text?.toString() ?: ""

    // ---- UI -----------------------------------------------------------------------------------

    private fun buildUi(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val dm = resources.displayMetrics
        val width = minOf(dm.widthPixels - dpi(32), dpi(760))
        col.addView(text(TITLE, 30f, Palette.textPrimary, bold = true), lp(top = 0, bottom = 8))

        col.addView(sectionTitle(SECTION_CARDS), lp(top = 24, bottom = 8))
        val cards = group()
        cards.addView(chipRow(ROW_CORNER, listOf("Square", "Small", "Medium", "Large")) { p -> Corner.values().indexOf(p.cardCorner) }
            .also { it.second.forEachIndexed { i, v -> v.setOnClickListener { pick { p -> p.cardCorner = Corner.values()[i] } } } }
            .first)
        cards.addView(switchRow(ROW_GLOW, { it.cardGlow }) { p, on -> p.cardGlow = on })
        cards.addView(switchRow(ROW_SHADOW, { it.cardShadow }) { p, on -> p.cardShadow = on })
        cards.addView(text(SHADOW_CAPTION, 16f, Palette.textSecondary), rowLp())
        cards.addView(text(CARD_CAPTION, 16f, Palette.textSecondary), rowLp().apply { topMargin = dpi(8); bottomMargin = dpi(16) })
        col.addView(cards, lp())

        col.addView(sectionTitle(SECTION_TEXT), lp(top = 24, bottom = 8))
        val textGroup = group()
        val fonts = chipRow(ROW_FONT, listOf("Default", "Light", "Medium", "Condensed", "Serif", "Mono")) { p -> Font.values().indexOf(p.cardFont) }
        fonts.second.forEachIndexed { i, v ->
            v.typeface = Font.values()[i].family?.let { Typeface.create(it, Typeface.NORMAL) } ?: v.typeface
            v.setOnClickListener { pick { p -> p.cardFont = Font.values()[i] } }
        }
        textGroup.addView(fonts.first)
        val sizes = chipRow(ROW_TEXT_SIZE, listOf("Normal", "Large", "Extra large")) { p -> TextSize.values().indexOf(p.cardTextSize) }
        sizes.second.forEachIndexed { i, v -> v.setOnClickListener { pick { p -> p.cardTextSize = TextSize.values()[i] } } }
        textGroup.addView(sizes.first)
        col.addView(textGroup, lp())

        col.addView(sectionTitle(SECTION_ICONS), lp(top = 24, bottom = 8))
        val icons = group()
        val iconSizes = chipRow(ROW_ICON_SIZE, listOf("Small", "Medium", "Large")) { p -> IconSize.values().indexOf(p.iconSize) }
        iconSizes.second.forEachIndexed { i, v -> v.setOnClickListener { pick { p -> p.iconSize = IconSize.values()[i] } } }
        icons.addView(iconSizes.first)
        val shapes = chipRow(ROW_ICON_SHAPE, listOf("Original", "Round", "Squircle", "Square")) { p -> IconShape.values().indexOf(p.iconShape) }
        shapes.second.forEachIndexed { i, v -> v.setOnClickListener { pick { p -> p.iconShape = IconShape.values()[i] } } }
        icons.addView(shapes.first)
        icons.addView(switchRow(ROW_LABELS, { it.iconLabels }) { p, on -> p.iconLabels = on })
        val status = text(PACK_NONE, 18f, Palette.textSecondary).also { packStatus = it }
        val choose = button(CHOOSE) { askIconPack() }
        needsPrefs.add(choose)
        icons.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dpi(72)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(ROW_ICON_PACK, 22f, Palette.textPrimary))
                addView(status)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(choose)
            layoutParams = rowLp().apply { topMargin = dpi(12); bottomMargin = dpi(12) }
        })
        col.addView(icons, lp())

        // Only while the wallpaper is a slideshow.
        val show = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        show.addView(sectionTitle(SECTION_SLIDESHOW), lp(top = 24, bottom = 8))
        val showGroup = group()
        val intervals = chipRow(ROW_INTERVAL, listOf("1 min", "5 min", "15 min", "1 hour")) { p -> SLIDESHOW_MINUTES.indexOf(p.slideshowMinutes) }
        intervals.second.forEachIndexed { i, v -> v.setOnClickListener { pick { p -> p.slideshowMinutes = SLIDESHOW_MINUTES[i] } } }
        showGroup.addView(intervals.first)
        show.addView(showGroup, lp())
        show.visibility = View.GONE
        slideshowSection = show
        col.addView(show, lp())

        col.addView(sectionTitle(SECTION_DAY_NIGHT), lp(top = 24, bottom = 8))
        val dn = group()
        dn.addView(switchRow(ROW_SUNSET, { it.dayNight }) { p, on -> p.dayNight = on })
        sunLine = text("", 16f, Palette.textSecondary).also { dn.addView(it, rowLp()) }
        val nightChoose = button(CHOOSE) { chooseNightPicture() }
        val nightRemove = button(REMOVE) { Prefs.get(this)?.let { WallpaperFiles.removeNight(applicationContext, it); refresh() } }
        needsPrefs.add(nightChoose)
        needsPrefs.add(nightRemove)
        val nightStatusView = text(NIGHT_NONE, 18f, Palette.textSecondary).also { nightStatus = it }
        dn.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dpi(72)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(ROW_NIGHT_PICTURE, 22f, Palette.textPrimary))
                addView(nightStatusView)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(nightChoose, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dpi(12) })
            addView(nightRemove)
            layoutParams = rowLp().apply { topMargin = dpi(12) }
        })
        dn.addView(text(ROW_NIGHT_ACCENT, 22f, Palette.textPrimary), rowLp().apply { topMargin = dpi(12) })
        val sw = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val same = chip(SAME_AS_DAY).apply { contentDescription = SAME_AS_DAY; setOnClickListener { pick { p -> p.nightAccent = 0 } } }
        nightSwatches.add(0 to same)
        needsPrefs.add(same)
        sw.addView(same, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dpi(16) })
        for (a in Prefs.ACCENTS) {
            val v = View(this).apply {
                contentDescription = a.name
                isClickable = true
                isFocusable = true
                setOnClickListener { pick { p -> p.nightAccent = a.color } }
            }
            nightSwatches.add(a.color to v)
            needsPrefs.add(v)
            sw.addView(v, LinearLayout.LayoutParams(dpi(64), dpi(64)).apply { marginEnd = dpi(16) })
        }
        dn.addView(sw, rowLp().apply { topMargin = dpi(8); bottomMargin = dpi(16) })
        col.addView(dn, lp())

        val reset = button(RESET) { askReset() }
        needsPrefs.add(reset)
        col.addView(reset, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dpi(32); bottomMargin = dpi(32); gravity = Gravity.CENTER_HORIZONTAL })

        val holder = FrameLayout(this)
        holder.addView(col, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        holder.setPadding(0, dpi(24), 0, 0)
        return ScrollView(this).apply {
            setBackgroundColor(Palette.background)
            isFillViewport = true
            addView(holder)
        }
    }

    private fun chooseNightPicture() {
        startActivityForResult(
            Intent(this, WallpaperPickerActivity::class.java).putExtra(WallpaperPickerActivity.EXTRA_TARGET, WallpaperPickerActivity.TARGET_NIGHT),
            REQ_NIGHT,
        )
    }

    private fun pick(write: (Prefs) -> Unit) {
        val p = Prefs.get(this) ?: return
        write(p)
        refresh()
    }

    /** A label over a row of chips; returns the row view and its chips. Registered under [row]. */
    private fun chipRow(row: String, labels: List<String>, selected: (Prefs) -> Int): Pair<View, List<TextView>> {
        val chips = labels.map { chip(it) }
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chips.forEach { c ->
            needsPrefs.add(c)
            line.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dpi(8) })
        }
        chipRows.add(Chips(row, chips, selected))
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            minimumHeight = dpi(72)
            addView(text(row, 22f, Palette.textPrimary))
            addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dpi(8); bottomMargin = dpi(8) })
            layoutParams = rowLp().apply { topMargin = dpi(12) }
        }
        return box to chips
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
            setOnCheckedChangeListener { _, checked -> Prefs.get(this@StyleActivity)?.let { write(it, checked) } }
            layoutParams = rowLp()
        }
        switches[row] = sw
        switchValue[row] = value
        needsPrefs.add(sw)
        return sw
    }

    private fun chip(label: String) = TextView(this).apply {
        text = label
        textSize = 18f
        gravity = Gravity.CENTER
        minHeight = dpi(56)
        setPadding(dpi(14), 0, dpi(14), 0)
        isClickable = true
        isFocusable = true
    }

    /** The chosen chip is filled with the accent; the others are plain. */
    private fun styleChip(b: TextView, selected: Boolean) {
        b.isSelected = selected
        val r = dpi(28).toFloat()
        if (selected) {
            b.setTextColor(onAccent(Palette.accent))
            b.background = ripple(r, roundRect(Palette.accent, r))
        } else {
            b.setTextColor(Palette.textPrimary)
            b.background = ripple(r, roundRect(Palette.placeholder, r))
        }
    }

    private fun askReset() {
        resetDialog?.dismiss()
        resetDialog = AlertDialog.Builder(this)
            .setMessage(RESET_CONFIRM)
            .setPositiveButton("Reset") { _, _ ->
                Prefs.get(this)?.resetStyle()
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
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

    private fun sectionTitle(s: String) = text(s, 22f, Palette.textSecondary, bold = true).apply { setPadding(dpi(8), 0, 0, 0) }

    private fun group() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(Palette.card, dpi(24).toFloat())
    }

    private fun button(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 20f
        gravity = Gravity.CENTER
        minHeight = dpi(56)
        minimumWidth = dpi(96)
        setPadding(dpi(24), 0, dpi(24), 0)
        isClickable = true
        isFocusable = true
        setTextColor(onAccent(Palette.accent))
        background = ripple(dpi(28).toFloat(), roundRect(Palette.accent, dpi(28).toFloat()))
        setOnClickListener { onClick() }
    }

    private fun onAccent(c: Int) = if (Color.luminance(c) > 0.45f) 0xFF0E1116.toInt() else Color.WHITE

    companion object {
        const val TITLE = "Style"
        const val SECTION_CARDS = "Cards"
        const val SECTION_TEXT = "Text on cards"
        const val ROW_CORNER = "Corner roundness"
        const val ROW_GLOW = "Border glow"
        const val ROW_SHADOW = "Shadow"
        const val ROW_FONT = "Font"
        const val ROW_TEXT_SIZE = "Text size"
        const val SHADOW_CAPTION = "Shadows show on cards that are at most 40 % see-through."
        const val CARD_CAPTION = "To change one card's colour or see-through: long-press Home, then tap Style on the card."
        const val SECTION_ICONS = "App icons"
        const val ROW_ICON_SIZE = "Icon size"
        const val ROW_ICON_SHAPE = "Icon shape"
        const val ROW_LABELS = "Show app names"
        const val ROW_ICON_PACK = "Icon pack"
        const val CHOOSE = "Choose"
        const val PACK_NONE = "None"
        const val PACK_NONE_ROW = "None (app icons)"
        const val NO_PACKS = "No icon packs installed. Icon packs that support Nova or ADW launcher work here."
        const val PACK_MISSING = "Icon pack not installed — using app icons"
        const val SECTION_SLIDESHOW = "Slideshow"
        const val ROW_INTERVAL = "Slideshow interval"
        private val SLIDESHOW_MINUTES = listOf(1, 5, 15, 60)
        const val SECTION_DAY_NIGHT = "Day and night"
        const val ROW_SUNSET = "Change look at sunset"
        const val SUN_LINE = "Today in Amman: sunrise %s, sunset %s"
        const val SUN_NONE = "Today in Amman: no sunrise or sunset"
        const val ROW_NIGHT_PICTURE = "Night picture"
        const val NIGHT_NONE = "None"
        const val NIGHT_SET = "Set"
        const val REMOVE = "Remove"
        const val ROW_NIGHT_ACCENT = "Night accent colour"
        const val SAME_AS_DAY = "Same as day"
        private const val REQ_NIGHT = 1
        const val RESET = "Reset style"
        const val RESET_CONFIRM = "Reset all style settings to the original look? Wallpaper, layouts and single-card colours are kept."
    }
}
