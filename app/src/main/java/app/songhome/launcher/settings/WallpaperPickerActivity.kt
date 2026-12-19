package app.songhome.launcher.settings

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple
import app.songhome.launcher.ui.roundRect
import java.io.File

/** Lists images on USB drives and in Pictures; tapping one makes it the wallpaper. Back cancels. */
class WallpaperPickerActivity : Activity() {
    lateinit var list: ListView
        private set
    private lateinit var status: TextView
    val adapter = Adapter()
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.ensureLoading(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.background)
            setPadding(dpi(40), dpi(24), dpi(40), dpi(16))
        }
        root.addView(TextView(this).apply {
            text = "Choose wallpaper"
            setTextColor(Palette.textPrimary)
            textSize = 28f
        })
        status = TextView(this).apply {
            text = "Looking for pictures…"
            setTextColor(Palette.textSecondary)
            textSize = 18f
            setPadding(0, dpi(12), 0, dpi(12))
        }
        root.addView(status)
        list = ListView(this).apply {
            divider = android.graphics.drawable.ColorDrawable(0)
            dividerHeight = dpi(8)
            selector = android.graphics.drawable.ColorDrawable(0)
            adapter = this@WallpaperPickerActivity.adapter
            setOnItemClickListener { _, _, pos, _ -> choose(this@WallpaperPickerActivity.adapter.files[pos]) }
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        val finder = WallpaperFiles.factory()
        Background.run(onError = { if (!isDestroyed) status.text = "Could not read the pictures" }) {
            val files = finder.list()
            Background.post {
                if (isDestroyed) return@post
                adapter.set(files)
                status.text = if (files.isEmpty()) {
                    "No pictures found. Put .jpg, .png or .webp files on a USB drive (top level or one folder down) " +
                        "or in the Pictures folder. If you have, check the storage permission in Settings."
                } else "Tap a picture to use it."
            }
        }
    }

    private fun choose(file: File) {
        if (busy) return
        busy = true
        status.text = "Copying ${file.name}…"
        val ctx = applicationContext
        Background.run(onError = {
            busy = false
            if (!isDestroyed) status.text = "Could not use ${file.name} (not a picture, or too big). Choose another picture."
        }) {
            val stored = WallpaperFiles.install(ctx, file)
            Background.post {
                val prefs = Prefs.get(ctx)
                if (prefs == null) {
                    // Cannot happen after the first seconds of the process; try again once loaded.
                    Prefs.whenLoaded(ctx) { Prefs.get(ctx)?.wallpaperPath = stored.absolutePath }
                } else {
                    prefs.wallpaperPath = stored.absolutePath
                }
                setResult(RESULT_OK)
                if (!isDestroyed) finish()
            }
        }
    }

    class Adapter : BaseAdapter() {
        var files: List<File> = emptyList()
            private set

        fun set(list: List<File>) { files = list; notifyDataSetChanged() }

        override fun getCount() = files.size
        override fun getItem(position: Int) = files[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val ctx = parent.context
            val f = files[position]
            val row = (convertView as? TextView) ?: TextView(ctx).apply {
                setTextColor(Palette.textPrimary)
                textSize = 20f
                gravity = android.view.Gravity.CENTER_VERTICAL
                minHeight = ctx.dpi(72)
                setPadding(ctx.dpi(24), 0, ctx.dpi(24), 0)
                background = ripple(ctx.dpi(24).toFloat(), roundRect(Palette.card, ctx.dpi(24).toFloat()))
                layoutParams = AbsListViewLP(ctx)
            }
            row.text = "${f.name}\n${f.parentFile?.path ?: ""}"
            return row
        }

        @Suppress("FunctionName")
        private fun AbsListViewLP(ctx: android.content.Context) =
            android.widget.AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
