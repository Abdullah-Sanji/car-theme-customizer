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

/**
 * Lists images and MP4 videos on USB drives and in Pictures; tapping one makes it the wallpaper (videos are
 * checked against [VideoRules] first). Back cancels.
 */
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
                    "No pictures found. Put .jpg, .png, .webp or .mp4 files on a USB drive (top level or one folder down) " +
                        "or in the Pictures folder. If you have, check the storage permission in Settings."
                } else "Tap a picture or video to use it."
            }
        }
    }

    private fun choose(file: File) {
        if (busy) return
        busy = true
        if (VideoFiles.isVideo(file)) chooseVideo(file) else choosePicture(file)
    }

    private fun choosePicture(file: File) {
        status.text = "Copying ${file.name}…"
        val ctx = applicationContext
        Background.run(onError = {
            busy = false
            if (!isDestroyed) status.text = "Could not use ${file.name} (not a picture, or too big). Choose another picture."
        }) {
            val stored = WallpaperFiles.install(ctx, file)
            Background.post { installed(stored, isVideo = false) }
        }
    }

    /** Validation and the copy (up to 200 MB) run on the video thread, not the shared pool; a rejection keeps the current wallpaper. */
    private fun chooseVideo(file: File) {
        status.text = "Checking video…"
        val ctx = applicationContext
        val probe = VideoFiles.defaultProbe
        val decoders = VideoFiles.defaultDecoders
        VideoFiles.run(onError = {
            busy = false
            if (!isDestroyed) status.text = "Could not use ${file.name}. Choose another video."
        }) {
            val result = VideoFiles.install(ctx, file, probe, decoders)
            Background.post {
                val stored = result.getOrNull()
                if (stored != null) {
                    installed(stored, isVideo = true)
                } else {
                    busy = false
                    val e = result.exceptionOrNull()
                    if (!isDestroyed) {
                        status.text = if (e is VideoRejectedException) e.message else "Could not use ${file.name}. Choose another video."
                    }
                }
            }
        }
    }

    private fun installed(stored: File, isVideo: Boolean) {
        val ctx = applicationContext
        val prefs = Prefs.get(ctx)
        if (prefs == null) {
            // Cannot happen after the first seconds of the process; try again once loaded.
            Prefs.whenLoaded(ctx) { Prefs.get(ctx)?.setWallpaper(stored.absolutePath, isVideo) }
        } else {
            prefs.setWallpaper(stored.absolutePath, isVideo)
        }
        setResult(RESULT_OK)
        if (!isDestroyed) finish()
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
            val row = (convertView as? Row) ?: Row(ctx).apply { layoutParams = AbsListViewLP(ctx) }
            row.title.text = "${f.name}\n${f.parentFile?.path ?: ""}"
            row.videoTag.visibility = if (VideoFiles.isVideo(f)) View.VISIBLE else View.GONE
            return row
        }

        /** A list row: name and folder, plus a small "Video" tag for MP4 files. */
        class Row(ctx: android.content.Context) : LinearLayout(ctx) {
            val title = TextView(ctx).apply {
                setTextColor(Palette.textPrimary)
                textSize = 20f
            }
            val videoTag = TextView(ctx).apply {
                text = "Video"
                setTextColor(Palette.textPrimary)
                textSize = 14f
                setPadding(ctx.dpi(12), ctx.dpi(4), ctx.dpi(12), ctx.dpi(4))
                background = roundRect(0x33FFFFFF, ctx.dpi(12).toFloat())
            }

            init {
                orientation = HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                minimumHeight = ctx.dpi(72)
                setPadding(ctx.dpi(24), 0, ctx.dpi(24), 0)
                background = ripple(ctx.dpi(24).toFloat(), roundRect(Palette.card, ctx.dpi(24).toFloat()))
                addView(title, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(videoTag, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }

        @Suppress("FunctionName")
        private fun AbsListViewLP(ctx: android.content.Context) =
            android.widget.AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
