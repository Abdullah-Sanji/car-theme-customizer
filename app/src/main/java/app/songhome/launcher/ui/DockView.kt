package app.songhome.launcher.ui

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.R
import app.songhome.launcher.SettingsActivity
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppEntry
import app.songhome.launcher.apps.AppLauncher
import app.songhome.launcher.apps.ShortcutResolver
import app.songhome.launcher.settings.Valet

/**
 * Bar along the bottom (or, with [vertical], a column): up to [maxApps] app icons (72 dp, smaller when the slots
 * get narrow), then an "All apps" button and a Song Home settings button in the last two slots — those two are
 * always shown. Slots are equally sized and the row is centred. Missing apps are dropped; apps beyond [maxApps]
 * stay in the saved list but are not shown. With [showLabels] each slot gets a one-line name.
 * In [editMode] apps get a remove button ([onRemove]) and empty slots up to [maxApps] a "+" ([onAdd]);
 * icons and All apps do nothing then.
 */
class DockView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ViewGroup(ctx, attrs) {

    var catalog: AppCatalog? = null
        get() = field ?: AppCatalog.get(context).also { field = it }

    /** Opens the app drawer; replaceable for tests. */
    var onAllApps: () -> Unit = { AppLauncher.start(context, Intent(context, AppDrawerActivity::class.java)) }

    val allApps = ImageView(ctx).apply {
        setImageResource(R.drawable.ic_all_apps)
        contentDescription = context.getString(R.string.dock_all_apps)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setOnClickListener { if (!editMode) onAllApps() }
    }

    /** Opens Song Home's own settings; replaceable for tests. */
    var onSettings: () -> Unit = { AppLauncher.start(context, Intent(context, SettingsActivity::class.java)) }

    val settingsButton = ImageView(ctx).apply {
        setImageResource(R.drawable.ic_song_settings)
        contentDescription = context.getString(R.string.dock_settings_desc)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setOnClickListener { if (!editMode) onSettings() }
    }

    /** How many apps show before the two fixed buttons (4..8; default 6). Entries beyond stay in the layout. */
    var maxApps: Int = MAX_APPS
        set(value) {
            if (field == value) return
            field = value
            if (resolvedFor == entries && resolvedFor != null) show(resolvedTargets.take(value), force = false)
            else requestLayout()
        }

    /** One-line names under the icons. */
    var showLabels: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            syncLabels()
            syncEditViews()
        }

    /** Stack the slots top to bottom (portrait side dock). */
    var vertical: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private val itemLabels = ArrayList<TextView>()
    private val allAppsLabel = makeLabel(context.getString(R.string.dock_all_apps))
    private val settingsLabel = makeLabel(context.getString(R.string.dock_song_home))

    /** Name views: the shown apps in order, then "All apps" and "Song Home". Attached only while [showLabels]. */
    val labels: List<TextView> get() = itemLabels + allAppsLabel + settingsLabel

    private fun makeLabel(s: String) = TextView(context).apply {
        text = s
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(Palette.textPrimary)
        maxLines = 1
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun syncLabels() {
        // Every label child goes (including ones just trimmed from itemLabels), then the current ones return.
        for (i in childCount - 1 downTo 0) if (getChildAt(i) is TextView) removeViewAt(i)
        if (showLabels) labels.forEach { addView(it) }
    }

    /** Icon edge for a slot [slotPx] along the row and a bar [barPx] across: min(cap, 0.8 × slot, bar). */
    fun iconSizeFor(slotPx: Int, barPx: Int): Int {
        val cap = if (showLabels) labelledIconPx else iconPx
        return minOf(cap, (slotPx * 0.8f).toInt(), barPx)
    }

    var editMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            syncEditViews()
        }

    /** Called with the layout entry (normalized) of the app whose remove button was tapped. */
    var onRemove: (String) -> Unit = {}
    var onAdd: () -> Unit = {}

    /** Sees every touch first (long-press to edit); returning true takes the gesture from the icons. */
    var touchInterceptor: ((MotionEvent) -> Boolean)? = null
    private val steal = TouchSteal()

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean =
        steal.dispatch(ev, touchInterceptor) { super.dispatchTouchEvent(it) }

    /** Edit mode only: one per shown app, in order. */
    val removeBadges = ArrayList<View>()

    /** Edit mode only: the empty slots up to [MAX_APPS]. */
    val addSlots = ArrayList<View>()

    /** The layout entries (normalized) of [apps], same order. */
    var shownEntries: List<String> = emptyList()
        private set

    private var resolvedFor: List<String>? = null
    private var resolvedEntries: List<String> = emptyList()

    /**
     * Every entry of [entries] that resolves to an installed app (normalized, in order; may exceed
     * [MAX_APPS]), or null if [entries] is not what was last resolved successfully.
     */
    fun resolvedEntriesFor(entries: List<String>): List<String>? = if (resolvedFor == entries) resolvedEntries else null

    /** Apps currently shown, in order. */
    var apps: List<AppEntry> = emptyList()
        private set

    private var entries: List<String> = emptyList()
    private val items = ArrayList<ImageView>()
    private val iconPx = dpi(72)
    private val labelledIconPx = dpi(56)
    private var resolvedTargets: List<app.songhome.launcher.apps.Target> = emptyList()
    private val barHeight = dpi(112)
    private var request = 0

    init {
        forceLtr()
        setBackgroundColor(Palette.dockColor())
        addView(allApps)
        addView(settingsButton)
        tintAllApps()
    }

    fun setApps(entries: List<String>) {
        this.entries = entries
        load(force = false)
    }

    /** Re-resolves the entries and reloads icons (after an install, update or uninstall). */
    fun refresh() = load(force = true)

    private fun load(force: Boolean) {
        val r = ++request
        val wanted = entries
        if (wanted.isEmpty()) {
            resolvedFor = wanted
            resolvedEntries = emptyList()
            resolvedTargets = emptyList()
            return show(emptyList(), force)
        }
        val cat = catalog!!
        Background.run(onError = {
            if (r == request) {
                resolvedFor = null
                resolvedTargets = emptyList()
                show(emptyList(), force)
            }
        }) {
            app.songhome.launcher.apps.Folders.ensureLoaded(context)
            val all = ShortcutResolver.targets(wanted, cat)
            val labelsFor = all.associate { it.component to cat.label(it.component) }
            Background.post {
                if (r == request) {
                    resolvedFor = wanted
                    resolvedEntries = all.map { it.entry }
                    resolvedTargets = all
                    labelOf = labelsFor
                    show(all.filterNot { t -> Valet.hidesComponent(context, t.entry) || Valet.hidesComponent(context, t.component) }.take(maxApps), force) // valet: the fixed buttons are not entries
                }
            }
        }
    }

    private var labelOf: Map<String, String> = emptyMap()

    private fun show(targets: List<app.songhome.launcher.apps.Target>, force: Boolean) {
        val list = targets.map { AppEntry(it.component, labelOf[it.component] ?: it.component) }
        val shown = targets.map { it.entry }
        apps = list
        shownEntries = shown
        while (items.size < list.size) {
            val v = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = ripple(-1f)
                setOnClickListener {
                    if (!editMode) (tag as? AppEntry)?.let { if (!FolderPanel.tryOpen(this, it.component, catalog!!)) AppLauncher.launch(context, it.component) }
                }
            }
            addView(v, items.size) // apps first, All apps after them
            items.add(v)
        }
        while (items.size > list.size) removeView(items.removeAt(items.size - 1))
        while (itemLabels.size < list.size) itemLabels.add(makeLabel(""))
        while (itemLabels.size > list.size) itemLabels.removeAt(itemLabels.size - 1)
        list.forEachIndexed { i, e -> itemLabels[i].text = e.label }
        syncLabels()
        val cat = catalog!!
        list.forEachIndexed { i, e ->
            val v = items[i]
            if (v.tag == e && !force) return@forEachIndexed
            val token = Any()
            v.tag = e
            v.setTag(R.id.dock_icon_load, token)
            v.contentDescription = e.label
            val cached = cat.cachedIcon(e.component, iconPx)
            if (cached != null) v.setImageBitmap(cached) else {
                v.setImageResource(R.drawable.ic_app_placeholder)
                cat.loadIcon(e.component, iconPx) { bmp ->
                    if (v.getTag(R.id.dock_icon_load) === token && bmp != null) v.setImageBitmap(bmp)
                }
            }
        }
        tintAllApps()
        syncEditViews()
    }

    private fun syncEditViews() {
        (removeBadges + addSlots).forEach { removeView(it) }
        removeBadges.clear()
        addSlots.clear()
        if (editMode) {
            repeat(maxOf(0, maxApps - items.size)) {
                val slot = AddSlot(context).apply { setOnClickListener { onAdd() } }
                addSlots.add(slot)
                addView(slot, indexOfChild(allApps))
            }
            apps.forEachIndexed { i, e ->
                val b = RemoveBadge(context).apply {
                    contentDescription = context.getString(R.string.dock_remove_app, e.label)
                    setOnClickListener { shownEntries.getOrNull(i)?.let { entry -> onRemove(ShortcutResolver.normalize(entry)) } }
                }
                removeBadges.add(b)
                addView(b) // drawn over the icons
            }
        }
        requestLayout()
    }

    private fun tintAllApps() {
        allApps.imageTintList = ColorStateList.valueOf(Palette.accent)
        allApps.background = ripple(-1f, roundRect(Palette.placeholder, context.dp(20f)))
        settingsButton.imageTintList = ColorStateList.valueOf(Palette.accent)
        settingsButton.background = ripple(-1f, roundRect(Palette.placeholder, context.dp(20f)))
    }

    private var slotW = 0
    private var slotH = 0
    private val slots: List<View> get() = items + addSlots + allApps + settingsButton
    private val badgePx = dpi(64)

    /** The labelled view of each slot (same order as [slots]); app slots without an app have none. */
    private fun labelFor(v: View): TextView? = when {
        !showLabels -> null
        v === allApps -> allAppsLabel
        v === settingsButton -> settingsLabel
        else -> items.indexOf(v).takeIf { it >= 0 }?.let { itemLabels.getOrNull(it) }
    }

    private fun exact(px: Int) = MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY || !vertical) MeasureSpec.getSize(widthMeasureSpec) else barHeight
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else if (vertical) 0 else barHeight
        setMeasuredDimension(w, h)
        val count = maxApps + 2
        val labelH = if (showLabels) labels.first().apply { measure(exact(1), MeasureSpec.UNSPECIFIED) }.measuredHeight else 0
        slotW = (w - paddingLeft - paddingRight) / (if (vertical) 1 else count)
        slotH = if (vertical) (h - paddingTop - paddingBottom) / count else h
        var size = if (vertical) iconSizeFor(slotH, w) else iconSizeFor(slotW, h)
        if (showLabels) size = minOf(size, (if (vertical) slotH else h) - labelH).coerceAtLeast(1)
        val sq = exact(size)
        for (v in items + addSlots) v.measure(sq, sq)
        // The All apps glyph sits inside a rounded tile as wide as the icons.
        val pad = size / 5
        allApps.setPadding(pad, pad, pad, pad)
        allApps.measure(sq, sq)
        settingsButton.setPadding(pad, pad, pad, pad)
        settingsButton.measure(sq, sq)
        val labelW = exact(if (vertical) w else slotW)
        for (l in labels) l.measure(labelW, MeasureSpec.makeMeasureSpec(labelH, MeasureSpec.EXACTLY))
        val badge = exact(minOf(badgePx, if (vertical) w else h))
        for (b in removeBadges) b.measure(badge, badge)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val all = slots
        val w = r - l
        val h = b - t
        val labelH = if (showLabels) labels.first().measuredHeight else 0
        if (vertical) {
            // Top to bottom; the unused slots (fewer apps than maxApps) leave a gap before the fixed buttons.
            val avail = h - paddingTop - paddingBottom
            val fixed = 2
            val appCount = all.size - fixed
            var y = paddingTop
            all.forEachIndexed { i, v ->
                if (i == appCount) y = paddingTop + avail - fixed * slotH // fixed buttons pinned to the bottom
                val group = v.measuredHeight + labelH.takeIf { labelFor(v) != null }.let { it ?: 0 }
                val top = y + (slotH - group) / 2
                val cx = (w - v.measuredWidth) / 2
                v.layout(cx, top, cx + v.measuredWidth, top + v.measuredHeight)
                labelFor(v)?.let { it.layout(0, v.bottom, w, v.bottom + labelH) }
                y += slotH
            }
        } else {
            val rowW = all.size * slotW
            var x = paddingLeft + (w - paddingLeft - paddingRight - rowW) / 2
            for (v in all) {
                val lab = labelFor(v)
                val group = v.measuredHeight + (if (lab != null) labelH else 0)
                val cx = x + (slotW - v.measuredWidth) / 2
                val cy = (h - group) / 2
                v.layout(cx, cy, cx + v.measuredWidth, cy + v.measuredHeight)
                lab?.layout(x, v.bottom, x + slotW, v.bottom + labelH)
                x += slotW
            }
        }
        // Remove button centred on the icon's top-right corner, kept inside the bar.
        removeBadges.forEachIndexed { i, bd ->
            val icon = items.getOrNull(i) ?: return@forEachIndexed
            val bx = minOf(icon.right - bd.measuredWidth / 2, w - bd.measuredWidth).coerceAtLeast(0)
            val by = maxOf(0, icon.top - bd.measuredHeight / 2)
            bd.layout(bx, by, bx + bd.measuredWidth, by + bd.measuredHeight)
        }
    }

    companion object {
        const val MAX_APPS = 6
    }
}
