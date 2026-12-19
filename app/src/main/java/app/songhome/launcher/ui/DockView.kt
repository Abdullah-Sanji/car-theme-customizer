package app.songhome.launcher.ui

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import app.songhome.launcher.Background
import app.songhome.launcher.R
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppEntry
import app.songhome.launcher.apps.AppLauncher

/**
 * Bar along the bottom: up to [MAX_APPS] app icons (72 dp) and an "All apps" button in the last slot.
 * Slots are equally wide (a seventh of the bar) and the row is centred. Missing apps are dropped.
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
        setOnClickListener { onAllApps() }
    }

    /** Apps currently shown, in order. */
    var apps: List<AppEntry> = emptyList()
        private set

    private var entries: List<String> = emptyList()
    private val items = ArrayList<ImageView>()
    private val iconPx = dpi(72)
    private val barHeight = dpi(112)
    private var request = 0

    init {
        setBackgroundColor(Palette.dock)
        addView(allApps)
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
        if (wanted.isEmpty()) return show(emptyList(), force)
        val cat = catalog!!
        Background.run(onError = { if (r == request) show(emptyList(), force) }) {
            val resolved = cat.resolve(wanted).take(MAX_APPS)
            Background.post { if (r == request) show(resolved, force) }
        }
    }

    private fun show(list: List<AppEntry>, force: Boolean) {
        apps = list
        while (items.size < list.size) {
            val v = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = ripple(-1f)
                setOnClickListener { (tag as? AppEntry)?.let { AppLauncher.launch(context, it.component) } }
            }
            items.add(v)
            addView(v, childCount - 1) // keep All apps last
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
        requestLayout()
    }

    private fun tintAllApps() {
        allApps.imageTintList = ColorStateList.valueOf(Palette.accent)
        allApps.background = ripple(-1f, roundRect(Palette.placeholder, context.dp(20f)))
    }

    private var slotW = 0
    private val slots: List<View> get() = items + allApps

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else barHeight
        setMeasuredDimension(w, h)
        slotW = (w - paddingLeft - paddingRight) / (MAX_APPS + 1)
        val size = minOf(iconPx, slotW, h)
        for (v in items) v.measure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY))
        // The All apps glyph sits inside a 72 dp rounded tile.
        val pad = size / 5
        allApps.setPadding(pad, pad, pad, pad)
        allApps.measure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY))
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
    }

    companion object {
        const val MAX_APPS = 6
    }
}
