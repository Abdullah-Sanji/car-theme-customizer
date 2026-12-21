package app.songhome.launcher.ui

import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppEntry
import app.songhome.launcher.apps.AppLauncher
import app.songhome.launcher.apps.Folder
import app.songhome.launcher.apps.Folders
import app.songhome.launcher.settings.Valet

/**
 * The small panel that opens when a folder tile is tapped: the folder's name and its apps (4 per row). Tapping an app
 * closes the panel and calls `onLaunch`; a tap outside, the anchor leaving the screen or [dismissAll] (activity stop)
 * closes it too. With `onLongPress` (the app list only) holding a member calls it after closing the panel. One panel at a time. Member names are looked up off the main thread, so the apps appear a moment later.
 */
object FolderPanel {
    private const val COLUMNS = 4
    private var current: PopupWindow? = null

    fun show(anchor: View, folder: Folder, catalog: AppCatalog, onLongPress: ((String) -> Unit)? = null, onLaunch: (String) -> Unit): PopupWindow {
        dismissAll()
        val ctx = anchor.context
        val rows = maxOf(1, (folder.apps.size + COLUMNS - 1) / COLUMNS)
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(Palette.card, ctx.dp(24f))
            setPadding(ctx.dpi(16), ctx.dpi(12), ctx.dpi(16), ctx.dpi(16))
        }
        content.addView(TextView(ctx).apply {
            text = folder.name
            setTextColor(Palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            gravity = Gravity.CENTER
            maxLines = 1
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dpi(56)))
        val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        content.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val width = ctx.dpi(16 * 2 + COLUMNS * 120)
        val height = ctx.dpi(12 + 16 + 56 + rows * 136)
        val popup = PopupWindow(content, width, height, true)
        popup.isOutsideTouchable = true
        popup.elevation = ctx.dp(8f)
        val detach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { safeDismiss(popup) }
        }
        popup.setOnDismissListener {
            anchor.removeOnAttachStateChangeListener(detach)
            if (current === popup) current = null
        }
        anchor.addOnAttachStateChangeListener(detach)
        current = popup
        try {
            popup.showAtLocation(anchor, Gravity.CENTER, 0, 0)
        } catch (e: RuntimeException) {
            current = null // no window to show in (the screen is going away)
            return popup
        }
        Background.run {
            val members = folder.apps.filter { !Valet.hidesComponent(ctx, it) && catalog.hasActivity(it) }.map { AppEntry(it, catalog.label(it)) }
            Background.post { if (popup.isShowing) fill(grid, members, catalog, onLongPress?.let { lp -> { entry: AppEntry -> safeDismiss(popup); lp(entry.component) } }) { entry -> safeDismiss(popup); onLaunch(entry.component) } }
        }
        return popup
    }

    /**
     * A tile tap: if [component] is a "folder:<id>" ref, opens that folder's panel (members launch with [AppLauncher]) and
     * returns true; otherwise false and nothing happens.
     */
    fun tryOpen(anchor: View, component: String, catalog: AppCatalog): Boolean {
        val id = Folders.idOf(component) ?: return false
        val folder = Folders.find(id) ?: return true // the folder is gone: nothing to launch either
        show(anchor, folder, catalog) { AppLauncher.launch(anchor.context, it) }
        return true
    }

    private fun fill(grid: LinearLayout, members: List<AppEntry>, catalog: AppCatalog, onHold: ((AppEntry) -> Unit)?, onTap: (AppEntry) -> Unit) {
        val ctx = grid.context
        members.chunked(COLUMNS).forEach { chunk ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            for (e in chunk) {
                val tile = AppTileView(ctx).apply {
                    bind(e, catalog)
                    setOnClickListener { onTap(e) }
                    if (onHold != null) setOnLongClickListener { onHold(e); true }
                }
                row.addView(tile, LinearLayout.LayoutParams(ctx.dpi(120), ctx.dpi(136)))
            }
            grid.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun safeDismiss(p: PopupWindow) {
        try { p.dismiss() } catch (e: RuntimeException) { /* window already gone */ }
    }

    /** Closes the open panel, if any (Home and the app list call this when they stop). */
    fun dismissAll() {
        current?.let { safeDismiss(it) }
        current = null
    }

    /** A folder popup is open. */
    fun isOpen(): Boolean = current?.isShowing == true

    internal fun currentForTest(): PopupWindow? = current
}
