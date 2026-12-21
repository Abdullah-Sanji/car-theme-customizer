package app.songhome.launcher.ui.cards

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.R
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppEntry
import app.songhome.launcher.apps.AppLauncher
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple
import app.songhome.launcher.ui.roundRect

/**
 * Up to [MAX] music apps as pills (icon and name): one row for up to three, two rows of three for more. Entries
 * whose app is not installed are not shown. A tap opens the app; inert while editing. No apps: a hint.
 */
@SuppressLint("ViewConstructor")
class SourcesCardView(
    ctx: Context,
    val entries: List<String>,
    private val catalog: AppCatalog = AppCatalog.get(ctx),
) : CardView(ctx) {

    val hint = TextView(ctx).apply {
        text = EMPTY
        typeface = Style.typeface(typeface)
        setTextColor(Palette.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(ctx, 20f))
        gravity = Gravity.CENTER
    }

    /** One app: its icon and name. */
    class Pill(ctx: Context) : LinearLayout(ctx) {
        val icon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val label = TextView(ctx).apply {
            typeface = Style.typeface(typeface)
            setTextColor(Palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f * Style.textSize.scale)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        var entry: AppEntry? = null
            private set
        internal var token = Any()

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(8), dpi(4), dpi(12), dpi(4))
            background = ripple(ctx.dp(16f), roundRect(Palette.placeholder, ctx.dp(16f)))
            isClickable = true
            addView(icon, LayoutParams(dpi(36), dpi(36)))
            addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dpi(8) })
        }

        fun bind(e: AppEntry) {
            entry = e
            label.text = e.label
            contentDescription = e.label
        }

        fun fit(cellH: Int) {
            val d = (cellH - dpi(8)).coerceIn(dpi(24), dpi(48))
            (icon.layoutParams as LayoutParams).apply { width = d; height = d }
        }
    }

    /** Apps currently shown (after resolution). */
    var apps: List<AppEntry> = emptyList()
        private set

    private val pills = ArrayList<Pill>()
    private var request = 0
    private var editing = false
    private var cols = 1
    private var cellW = 0
    private var cellH = 0
    private val gap = dpi(8)

    /** The pills, in order. */
    fun pillsForTest(): List<View> = pills

    init {
        addView(hint)
        hint.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        load(force = false)
    }

    override fun onEditModeChanged(editing: Boolean) {
        this.editing = editing
        updateHint()
        pills.forEach { it.alpha = if (editing) EDIT_ALPHA else 1f }
    }

    private fun updateHint() {
        hint.visibility = if (apps.isEmpty() && !editing) View.VISIBLE else View.GONE
    }

    /** Re-resolves the entries and reloads icons (after an install, update or uninstall). */
    fun refresh() = load(force = true)

    private fun load(force: Boolean) {
        if (entries.isEmpty()) return show(emptyList(), force)
        val r = ++request
        val wanted = entries.take(MAX)
        Background.run(onError = { if (r == request) show(emptyList(), force) }) {
            val resolved = catalog.resolve(wanted).take(MAX)
            Background.post { if (r == request) show(resolved, force) }
        }
    }

    private fun show(list: List<AppEntry>, force: Boolean) {
        apps = list
        while (pills.size < list.size) {
            val p = Pill(context)
            p.alpha = if (editing) EDIT_ALPHA else 1f
            p.setOnClickListener { v ->
                if (!editing) (v as Pill).entry?.let { AppLauncher.launch(context, it.component) }
            }
            pills.add(p)
            addView(p)
        }
        while (pills.size > list.size) removeView(pills.removeAt(pills.size - 1))
        val px = dpi(48)
        list.forEachIndexed { i, e ->
            val p = pills[i]
            p.bind(e)
            val t = Any()
            p.token = t
            val cached = if (force) null else catalog.cachedIcon(e.component, px)
            if (cached != null) p.icon.setImageBitmap(cached) else {
                if (p.icon.drawable == null || force) p.icon.setImageResource(R.drawable.ic_app_placeholder)
                catalog.loadIcon(e.component, px) { bmp -> if (p.token === t && bmp != null) p.icon.setImageBitmap(bmp) }
            }
        }
        updateHint()
        requestLayout()
    }

    override fun measureContent(w: Int, h: Int) {
        hint.measureExactly(w, h)
        val n = pills.size
        if (n == 0) return
        cols = minOf(3, n)
        val rows = (n + 2) / 3
        cellW = (w - gap * (cols - 1)) / cols
        cellH = minOf((h - gap * (rows - 1)) / rows, dpi(88))
        for (p in pills) {
            p.fit(cellH)
            p.measureExactly(cellW, cellH)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        hint.place(pad, pad)
        val n = pills.size
        val rows = (n + 2) / 3
        val used = rows * cellH + (rows - 1) * gap
        val top = pad + maxOf(0, (b - t - 2 * pad - used) / 2)
        pills.forEachIndexed { i, v ->
            val x = pad + (i % cols) * (cellW + gap)
            val y = top + (i / cols) * (cellH + gap)
            v.layout(x, y, x + cellW, y + cellH)
        }
    }

    companion object {
        const val MAX = 6
        const val EMPTY = "No music apps yet. Long-press, then Edit apps."
        private const val EDIT_ALPHA = 0.3f
    }
}
