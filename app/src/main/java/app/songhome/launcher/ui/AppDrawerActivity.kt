package app.songhome.launcher.ui

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppEntry
import app.songhome.launcher.apps.AppLauncher

/** Every launchable app, alphabetical; 6 columns in landscape, 4 in portrait. Tap launches, Back closes. */
class AppDrawerActivity : Activity() {

    lateinit var grid: GridView
        private set

    val adapter = Adapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val catalog = AppCatalog.get(this)
        adapter.catalog = catalog
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.background)
        }
        root.addView(TextView(this).apply {
            text = "All apps"
            setTextColor(Palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            setPadding(dpi(40), dpi(28), dpi(40), dpi(8))
        })
        grid = GridView(this).apply {
            numColumns = columnsFor(resources.configuration.orientation)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            verticalSpacing = dpi(8)
            setPadding(dpi(24), dpi(8), dpi(24), dpi(24))
            clipToPadding = false
            selector = ColorDrawable(Color.TRANSPARENT) // tiles draw their own ripple
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            adapter = this@AppDrawerActivity.adapter
            setOnItemClickListener { _, _, pos, _ ->
                val e = this@AppDrawerActivity.adapter.getItem(pos)
                if (AppLauncher.launch(this@AppDrawerActivity, e.component)) finish()
            }
        }
        root.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        Background.run {
            val apps = try { catalog.launchable() } catch (e: RuntimeException) { emptyList() }
            Background.post { if (!isDestroyed) adapter.set(apps) }
        }
    }

    class Adapter : BaseAdapter() {
        internal var catalog: AppCatalog? = null
        var apps: List<AppEntry> = emptyList()
            private set

        fun set(list: List<AppEntry>) {
            apps = list
            notifyDataSetChanged()
        }

        override fun getCount() = apps.size
        override fun getItem(position: Int) = apps[position]
        override fun getItemId(position: Int) = apps[position].component.hashCode().toLong()
        override fun hasStableIds() = true

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val tile = (convertView as? AppTileView) ?: AppTileView(parent.context).apply {
                // Clicks go to the GridView's item listener.
                isClickable = false
                isFocusable = false
                layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, parent.context.dpi(150))
            }
            tile.bind(apps[position], catalog!!)
            return tile
        }
    }

    companion object {
        fun columnsFor(orientation: Int) = if (orientation == Configuration.ORIENTATION_PORTRAIT) 4 else 6
    }
}
