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
import app.songhome.launcher.ui.scenes.Scenes
import java.io.File

/**
 * Lists images and MP4 videos on USB drives and in Pictures; tapping one makes it the wallpaper (videos are
 * checked against [VideoRules] first). Last choice wins: Back (leaving this screen) while a pick is still being
 * checked or copied cancels it, and nothing is applied; Default wallpaper in Settings, or a newer pick, also
 * supersedes it. The wallpaper is recorded only by the install itself, once its choice is still current.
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
            setOnItemClickListener { _, _, pos, _ ->
                if (pos < Adapter.HEADER_ROWS) chooseScene(Scenes.IDS[pos])
                else choose(this@WallpaperPickerActivity.adapter.files[pos - Adapter.HEADER_ROWS])
            }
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

    private fun chooseScene(id: String) {
        if (busy) return
        val prefs = Prefs.get(this) ?: return
        busy = true
        WallpaperFiles.cancelPendingPick()
        WallpaperFiles.chooseScene(applicationContext, prefs, id)
        setResult(RESULT_OK)
        finish()
    }

    private fun choose(file: File) {
        if (busy) return
        busy = true
        val choice = WallpaperFiles.beginPick()
        if (VideoFiles.isVideo(file)) chooseVideo(file, choice) else choosePicture(file, choice)
    }

    /**
     * Leaving the screen (Back) with a pick still in progress cancels it: the install sees its choice is stale.
     * The pick in progress is process-wide state, so this also works after the picker was recreated (rotation).
     */
    override fun onDestroy() {
        if (isFinishing) WallpaperFiles.cancelPendingPick()
        super.onDestroy()
    }

    private fun choosePicture(file: File, choice: Int) {
        status.text = "Copying ${file.name}…"
        val ctx = applicationContext
        WallpaperFiles.run(onError = { t ->
            busy = false
            WallpaperFiles.endPick(choice)
            if (t !is WallpaperCancelledException && !isDestroyed) {
                status.text = "Could not use ${file.name} (not a picture, or too big). Choose another picture."
            }
        }) {
            WallpaperFiles.install(ctx, file, choice)
            Background.post { installed(choice) }
        }
    }

    /**
     * Validation and the copy (up to 200 MB) run on the wallpaper thread, not the shared pool; a rejection keeps the
     * current wallpaper. The install records the wallpaper itself if this choice is still current.
     */
    private fun chooseVideo(file: File, choice: Int) {
        status.text = "Checking video…"
        val ctx = applicationContext
        val probe = VideoFiles.defaultProbe
        val decoders = VideoFiles.defaultDecoders
        WallpaperFiles.run(onError = {
            busy = false
            WallpaperFiles.endPick(choice)
            if (!isDestroyed) status.text = "Could not use ${file.name}. Choose another video."
        }) {
            val result = VideoFiles.install(ctx, file, probe, decoders, choice)
            Background.post {
                if (result.isSuccess) {
                    installed(choice)
                } else {
                    busy = false
                    WallpaperFiles.endPick(choice)
                    val e = result.exceptionOrNull()
                    if (!isDestroyed && e !is WallpaperCancelledException) {
                        status.text = if (e is VideoRejectedException) e.message else "Could not use ${file.name}. Choose another video."
                    }
                }
            }
        }
    }

    private fun installed(choice: Int) {
        WallpaperFiles.endPick(choice)
        setResult(RESULT_OK)
        if (!isDestroyed) finish()
    }

    class Adapter : BaseAdapter() {
        companion object {
            /** The animated scenes, listed before the files. */
            val HEADER_ROWS = Scenes.IDS.size
        }

        var files: List<File> = emptyList()
            private set

        fun set(list: List<File>) { files = list; notifyDataSetChanged() }

        override fun getCount() = HEADER_ROWS + files.size
        override fun getItem(position: Int): Any = if (position < HEADER_ROWS) Scenes.IDS[position] else files[position - HEADER_ROWS]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val ctx = parent.context
            val row = (convertView as? Row) ?: Row(ctx).apply { layoutParams = AbsListViewLP(ctx) }
            if (position < HEADER_ROWS) {
                val id = Scenes.IDS[position]
                row.title.text = Scenes.LABELS[id]
                row.videoTag.text = "Animated"
                row.videoTag.visibility = View.VISIBLE
                return row
            }
            val f = files[position - HEADER_ROWS]
            row.title.text = "${f.name}\n${f.parentFile?.path ?: ""}"
            row.videoTag.text = "Video"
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
