package app.songhome.launcher.ui

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import app.songhome.launcher.Background
import app.songhome.launcher.R
import app.songhome.launcher.SettingsActivity
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppEntry
import app.songhome.launcher.apps.AppLauncher
import app.songhome.launcher.apps.ShortcutResolver

/**
 * Bar along the bottom: up to [MAX_APPS] app icons (72 dp) an "All apps" button and a Song Home settings button in the last two slots.
 * Slots are equally wide (an eighth of the bar) and the row is centred. Missing apps are dropped.
 * In [editMode] apps get a remove button ([onRemove]) and empty slots up to [MAX_APPS] a "+" ([onAdd]);
 * icons and All apps do nothing then.
 */
class DockView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : ViewGroup(ctx, attrs) {

    var catalog: AppCatalog? = null
        get() = field ?: AppCatalog.get(context).also { field = it }

    /** Opens the app drawer; replaceable for tests. */
    var onAllApps: () -> Unit = { AppLauncher.start(context, Intent(context, AppDrawerActivity::class.java)) }

    val allApps = ImageView(ctx).apply {
        setImageResource(R.drawable.ic_all_apps)
        contentDescription = "All apps"
        scaleType = ImageView.ScaleType.FIT_CENTER
        setOnClickListener { if (!editMode) onAllApps() }
    }

    /** Opens Song Home's own settings; replaceable for tests. */
    var onSettings: () -> Unit = { AppLauncher.start(context, Intent(context, SettingsActivity::class.java)) }

    val settingsButton = ImageView(ctx).apply {
        setImageResource(R.drawable.ic_song_settings)
        contentDescription = "Song Home settings"
        scaleType = ImageView.ScaleType.FIT_CENTER
        setOnClickListener { if (!editMode) onSettings() }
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
    private val barHeight = dpi(112)
    private var request = 0

    init {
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
            return show(emptyList(), emptyList(), force)
        }
        val cat = catalog!!
        Background.run(onError = {
            if (r == request) {
                resolvedFor = null
                show(emptyList(), emptyList(), force)
            }
        }) {
            val all = ShortcutResolver.targets(wanted, cat)
            val targets = all.take(MAX_APPS)
            val resolved = targets.map { AppEntry(it.component, cat.label(it.component)) }
            Background.post {
                if (r == request) {
                    resolvedFor = wanted
                    resolvedEntries = all.map { it.entry }
                    show(resolved, targets.map { it.entry }, force)
                }
            }
        }
    }

    private fun show(list: List<AppEntry>, shown: List<String>, force: Boolean) {
        apps = list
        shownEntries = shown
        while (items.size < list.size) {
            val v = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = ripple(-1f)
                setOnClickListener { if (!editMode) (tag as? AppEntry)?.let { AppLauncher.launch(context, it.component) } }
            }
            addView(v, items.size) // apps first, All apps after them
            items.add(v)
        }
        while (items.size > list.size) removeView(items.removeAt(items.size - 1))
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
            repeat(MAX_APPS - items.size) {
                val slot = AddSlot(context).apply { setOnClickListener { onAdd() } }
                addSlots.add(slot)
                addView(slot, indexOfChild(allApps))
            }
            apps.forEachIndexed { i, e ->
                val b = RemoveBadge(context).apply {
                    contentDescription = "Remove ${e.label} from dock"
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
    private val slots: List<View> get() = items + addSlots + allApps + settingsButton
    private val badgePx = dpi(64)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else barHeight
        setMeasuredDimension(w, h)
        slotW = (w - paddingLeft - paddingRight) / (MAX_APPS + 2)
        val size = minOf(iconPx, slotW, h)
        for (v in items + addSlots) v.measure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY))
        // The All apps glyph sits inside a 72 dp rounded tile.
        val pad = size / 5
        allApps.setPadding(pad, pad, pad, pad)
        allApps.measure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY))
        settingsButton.setPadding(pad, pad, pad, pad)
        settingsButton.measure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY))
        val badge = MeasureSpec.makeMeasureSpec(minOf(badgePx, h), MeasureSpec.EXACTLY)
        for (b in removeBadges) b.measure(badge, badge)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val all = slots
        val rowW = all.size * slotW
        var x = paddingLeft + ((r - l) - paddingLeft - paddingRight - rowW) / 2
        val h = b - t
        for (v in all) {
            val cx = x + (slotW - v.measuredWidth) / 2
            val cy = (h - v.measuredHeight) / 2
            v.layout(cx, cy, cx + v.measuredWidth, cy + v.measuredHeight)
            x += slotW
        }
        // Remove button centred on the icon's top-right corner, kept inside the bar.
        removeBadges.forEachIndexed { i, b ->
            val icon = items.getOrNull(i) ?: return@forEachIndexed
            val bx = icon.right - b.measuredWidth / 2
            val by = maxOf(0, icon.top - b.measuredHeight / 2)
            b.layout(bx, by, bx + b.measuredWidth, by + b.measuredHeight)
        }
    }

    companion object {
        const val MAX_APPS = 6
    }
}
