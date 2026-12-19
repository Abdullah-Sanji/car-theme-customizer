package app.songhome.launcher.ui.cards

import android.annotation.SuppressLint
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppEntry
import app.songhome.launcher.apps.AppLauncher
import app.songhome.launcher.ui.AppTileView
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dpi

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
        text = HINT
        setTextColor(Palette.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        gravity = Gravity.CENTER
    }

    /** Apps currently shown (after resolution). */
    var apps: List<AppEntry> = emptyList()
        private set

    private val tiles = ArrayList<AppTileView>()
    private val minCell = dpi(120)
    private var request = 0

    init {
        addView(hint)
        hint.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        refresh()
    }

    /** Re-resolves the entries off the UI thread (after an install or uninstall). */
    fun refresh() {
        if (entries.isEmpty()) return show(emptyList())
        val r = ++request
        Background.run {
            val resolved = catalog.resolve(entries)
            Background.post { if (r == request) show(resolved) }
        }
    }

    private fun show(list: List<AppEntry>) {
        apps = list
        while (tiles.size < list.size) {
            val t = AppTileView(context)
            t.setOnClickListener { v -> (v as AppTileView).entry?.let { AppLauncher.launch(context, it.component) } }
            tiles.add(t)
            addView(t)
        }
        while (tiles.size > list.size) removeView(tiles.removeAt(tiles.size - 1))
        list.forEachIndexed { i, e -> tiles[i].bind(e, catalog) }
        hint.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        requestLayout()
    }

    private var cols = 1
    private var rows = 1
    private var cellW = 0
    private var cellH = 0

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
        cellH = h / rows
        for (t in tiles) t.measureExactly(cellW, cellH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        hint.place(pad, pad)
        val capacity = cols * rows
        // Centre a partly filled single row so a few icons don't hug the left edge.
        val used = minOf(tiles.size, cols)
        val offset = if (tiles.size < cols) ((r - l) - 2 * pad - used * cellW) / 2 else 0
        tiles.forEachIndexed { i, tile ->
            if (i >= capacity) {
                tile.visibility = View.INVISIBLE
                tile.layout(0, 0, 0, 0)
                return@forEachIndexed
            }
            tile.visibility = View.VISIBLE
            val x = pad + offset + (i % cols) * cellW
            val y = pad + (i / cols) * cellH
            tile.layout(x, y, x + cellW, y + cellH)
        }
    }

    companion object {
        const val HINT = "Long-press to add apps"
    }
}
