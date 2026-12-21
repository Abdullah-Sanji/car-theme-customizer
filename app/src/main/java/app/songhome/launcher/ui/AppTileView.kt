package app.songhome.launcher.ui

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import app.songhome.launcher.R
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppEntry

/**
 * App icon (up to [iconDp], 72 by default) over an 18 sp label ([labelSp]), centered in whatever cell it gets. Smaller cells shrink the
 * icon; very small ones drop the label. The icon loads off the UI thread.
 */
class AppTileView(
    ctx: Context,
    private val showLabel: Boolean = true,
    iconDp: Int = 72,
    labelSp: Float = 18f,
    labelTypeface: Typeface? = null,
) : ViewGroup(ctx) {
    val icon = ImageView(ctx).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setImageResource(R.drawable.ic_app_placeholder)
    }
    val label = TextView(ctx).apply {
        setTextColor(Palette.textPrimary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, labelSp)
        if (labelTypeface != null) typeface = labelTypeface
        gravity = Gravity.CENTER_HORIZONTAL
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG // an app or folder name: its own first letter decides
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    var entry: AppEntry? = null
        private set

    private val maxIcon = dpi(iconDp)
    private val minIconWithLabel = dpi(40)
    private val gap = dpi(6)

    init {
        addView(icon)
        addView(label)
        background = ripple(ctx.dp(16f))
        isClickable = true
        isFocusable = true
    }

    /** Pixel size icons are loaded at (same key everywhere, so the cache is shared). */
    val iconPx: Int get() = maxIcon

    private var load = 0

    /** [force] reloads the icon even for the same entry (the app was updated). */
    fun bind(e: AppEntry, catalog: AppCatalog, force: Boolean = false) {
        if (entry == e && !force) return
        entry = e
        val token = ++load
        label.text = e.label
        contentDescription = e.label
        val cached = catalog.cachedIcon(e.component, iconPx)
        if (cached != null) {
            icon.setImageBitmap(cached)
            return
        }
        icon.setImageResource(R.drawable.ic_app_placeholder)
        catalog.loadIcon(e.component, iconPx) { bmp ->
            if (token == load && bmp != null) icon.setImageBitmap(bmp)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val inner = w - 2 * gap
        label.measure(MeasureSpec.makeMeasureSpec(maxOf(0, inner), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val labelH = label.measuredHeight
        val natural = gap + maxIcon + (if (showLabel) gap + labelH else 0) + gap
        val h = if (hMode == MeasureSpec.UNSPECIFIED) natural else MeasureSpec.getSize(heightMeasureSpec)
        var withLabel = showLabel
        var iconSize = minOf(maxIcon, inner, h - 2 * gap - (if (withLabel) gap + labelH else 0))
        if (withLabel && iconSize < minIconWithLabel) {
            withLabel = false
            iconSize = minOf(maxIcon, inner, h - 2 * gap)
        }
        label.visibility = if (withLabel) VISIBLE else GONE
        iconSize = maxOf(0, iconSize)
        icon.measure(MeasureSpec.makeMeasureSpec(iconSize, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(iconSize, MeasureSpec.EXACTLY))
        setMeasuredDimension(w, if (hMode == MeasureSpec.AT_MOST) minOf(h, natural) else h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        val h = b - t
        val labelH = if (label.visibility == VISIBLE) gap + label.measuredHeight else 0
        val block = icon.measuredHeight + labelH
        val top = maxOf(0, (h - block) / 2)
        val ix = (w - icon.measuredWidth) / 2
        icon.layout(ix, top, ix + icon.measuredWidth, top + icon.measuredHeight)
        if (labelH > 0) {
            val lx = (w - label.measuredWidth) / 2
            val ly = top + icon.measuredHeight + gap
            label.layout(lx, ly, lx + label.measuredWidth, ly + label.measuredHeight)
        }
    }
}
