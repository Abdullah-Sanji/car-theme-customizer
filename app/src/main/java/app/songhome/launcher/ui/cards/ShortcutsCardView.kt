package app.songhome.launcher.ui.cards

import app.songhome.launcher.R
import app.songhome.launcher.util.Lang
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppEntry
import app.songhome.launcher.apps.AppLauncher
import app.songhome.launcher.ui.AppDrawerActivity
import app.songhome.launcher.ui.AppTileView
import app.songhome.launcher.ui.FolderPanel
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple

/**
 * A panel of app shortcuts: as many columns as fit (cells at least 120 dp wide) and as many rows as fit.
 * Entries whose app is not installed are not shown. No apps: "Long-press to add apps".
 */
@SuppressLint("ViewConstructor")
class ShortcutsCardView(
    ctx: Context,
    val entries: List<String>,
    private val catalog: AppCatalog = AppCatalog.get(ctx),
) : CardView(ctx) {

    val hint = TextView(ctx).apply {
        text = ctx.getString(HINT)
        typeface = Style.typeface(typeface)
        setTextColor(Palette.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(ctx, 20f))
        gravity = Gravity.CENTER
    }

    /** Apps currently shown (after resolution). */
    var apps: List<AppEntry> = emptyList()
        private set

    private val tiles = ArrayList<AppTileView>()
    private val minCell = dpi(120)
    private var request = 0

    /** Shown in the last visible cell when there are more apps than fit: "+N", opens the app drawer. */
    val more = TextView(ctx).apply {
        typeface = Style.typeface(typeface)
        setTextColor(Palette.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(ctx, 24f))
        gravity = Gravity.CENTER
        background = ripple(ctx.dp(16f))
        visibility = View.INVISIBLE
        setOnClickListener { AppLauncher.start(context, Intent(context, AppDrawerActivity::class.java)) }
    }

    init {
        addView(hint)
        addView(more)
        hint.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        load(force = false)
    }

    private var editing = false

    /** While editing the hint makes way for the "Edit apps" button and the tiles dim behind it. */
    override fun onEditModeChanged(editing: Boolean) {
        this.editing = editing
        updateHint()
        tiles.forEach { it.alpha = if (editing) EDIT_ALPHA else 1f }
        more.alpha = if (editing) EDIT_ALPHA else 1f
    }

    private fun updateHint() {
        hint.visibility = if (apps.isEmpty() && !editing) View.VISIBLE else View.GONE
    }

    /** Re-resolves the entries and reloads icons (after an install, update or uninstall). */
    fun refresh() = load(force = true)

    private fun load(force: Boolean) {
        if (entries.isEmpty()) return show(emptyList(), force)
        val r = ++request
        // A failed resolve shows the hint rather than an empty card.
        Background.run(onError = { if (r == request) show(emptyList(), force) }) {
            val resolved = catalog.resolve(entries)
            Background.post { if (r == request) show(resolved, force) }
        }
    }

    private fun show(list: List<AppEntry>, force: Boolean) {
        apps = list
        while (tiles.size < list.size) {
            val t = AppTileView(
                context,
                showLabel = Style.showLabels,
                iconDp = Style.iconSize.dp,
                labelSp = 18f * Style.textSize.scale,
                labelTypeface = Style.typeface(null),
            )
            t.alpha = if (editing) EDIT_ALPHA else 1f
            t.setOnClickListener { v ->
                (v as AppTileView).entry?.let { if (!FolderPanel.tryOpen(v, it.component, catalog)) AppLauncher.launch(context, it.component) }
            }
            tiles.add(t)
            addView(t)
        }
        while (tiles.size > list.size) removeView(tiles.removeAt(tiles.size - 1))
        list.forEachIndexed { i, e -> tiles[i].bind(e, catalog, force) }
        updateHint()
        requestLayout()
    }

    private var cols = 1
    private var rows = 1
    private var cellW = 0
    private var cellH = 0

    /** The hidden count [more] currently shows; -1 = not set yet. */
    private var shownHidden = -1

    /** Tiles that get a cell; the rest are summed up in [more]. */
    var visibleTiles = 0
        private set

    override fun measureContent(w: Int, h: Int) {
        hint.measureExactly(w, h)
        cols = maxOf(1, w / minCell)
        cellW = w / cols
        // A row is as tall as a full tile if it fits, else the whole height (tiles shrink their icon).
        val natural = if (tiles.isEmpty()) h else run {
            tiles[0].measure(MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            tiles[0].measuredHeight
        }
        rows = maxOf(1, h / maxOf(1, natural))
        // More apps than fit at full size: squeeze rows (smaller icons) down to 88 dp before hiding any.
        val squeezed = maxOf(1, h / dpi(88))
        if (tiles.size > cols * rows && squeezed > rows) rows = minOf(squeezed, (tiles.size + cols - 1) / cols)
        cellH = h / rows
        val capacity = cols * rows
        visibleTiles = if (tiles.size > capacity) capacity - 1 else tiles.size
        val hidden = tiles.size - visibleTiles
        if (hidden != shownHidden) {
            // setText during measure requests another layout pass; only do it when the count changes.
            shownHidden = hidden
            more.text = "+" + Lang.number(context, hidden)
            more.contentDescription = Lang.digits(context, context.getString(R.string.shortcuts_more, hidden))
        }
        more.visibility = if (hidden > 0) View.VISIBLE else View.INVISIBLE
        more.measureExactly(cellW, cellH)
        tiles.forEachIndexed { i, t ->
            t.visibility = if (i < visibleTiles) View.VISIBLE else View.INVISIBLE
            t.measureExactly(cellW, cellH)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        hint.place(pad, pad)
        // Centre a partly filled single row so a few icons don't hug the left edge.
        val offset = if (tiles.size < cols) ((r - l) - 2 * pad - tiles.size * cellW) / 2 else 0
        fun cell(i: Int, v: View) {
            val x = pad + offset + (i % cols) * cellW
            val y = pad + (i / cols) * cellH
            v.layout(x, y, x + cellW, y + cellH)
        }
        tiles.forEachIndexed { i, tile -> if (i < visibleTiles) cell(i, tile) else tile.layout(0, 0, 0, 0) }
        if (more.visibility == View.VISIBLE) cell(visibleTiles, more) else more.layout(0, 0, 0, 0)
    }

    companion object {
        val HINT = R.string.long_press_add_apps
        private const val EDIT_ALPHA = 0.3f
    }
}
