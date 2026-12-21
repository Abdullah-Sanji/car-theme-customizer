package app.songhome.launcher.settings

import app.songhome.launcher.ui.applyLanguageDirection
import app.songhome.launcher.util.Lang
import app.songhome.launcher.R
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
 * checked against [VideoRules] first). Above the files: the animated backgrounds and "Slideshow from a folder…"
 * (which lists the folders with at least two pictures). With [EXTRA_TARGET] = "night" it picks the night picture
 * instead: pictures only, nothing else. With "pickPicture" ([TARGET_PICK]) it also lists pictures only and just
 * returns the tapped file's path ([EXTRA_PICKED_PATH]); the caller copies it. Last choice wins: Back (leaving this screen) while a pick is still being
 * checked or copied cancels it, and nothing is applied; Default wallpaper in Settings, or a newer pick, also
 * supersedes it. The wallpaper is recorded only by the install itself, once its choice is still current.
 */
class WallpaperPickerActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))

    lateinit var list: ListView
        private set
    private lateinit var status: TextView
    private lateinit var title: TextView
    val adapter = Adapter()
    private var busy = false
    private val pick by lazy { intent?.getStringExtra(EXTRA_TARGET) == TARGET_PICK }
    /** Pictures only, no scenes or slideshow rows: the night picture and the "pick a picture" mode. */
    private val night by lazy { intent?.getStringExtra(EXTRA_TARGET) == TARGET_NIGHT || pick }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.ensureLoading(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.background)
            setPadding(dpi(40), dpi(24), dpi(40), dpi(16))
        }
        title = TextView(this).apply {
            text = getString(if (pick) TITLE_PICK else if (night) TITLE_NIGHT else TITLE)
            setTextColor(Palette.textPrimary)
            textSize = 28f
        }
        root.addView(title)
        adapter.night = night
        status = TextView(this).apply {
            text = getString(R.string.wp_looking)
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
            setOnItemClickListener { _, _, pos, _ -> onRowClick(pos) }
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyLanguageDirection()

        val finder = WallpaperFiles.factory()
        Background.run(onError = { if (!isDestroyed) status.text = getString(R.string.wp_read_failed) }) {
            val files = finder.list().let { all -> if (night) all.filter { !VideoFiles.isVideo(it) } else all }
            Background.post {
                if (isDestroyed) return@post
                adapter.set(files)
                showRootStatus()
            }
        }
    }

    private fun showRootStatus() {
        val files = adapter.files
        status.text = when {
            files.isEmpty() -> getString(if (night) R.string.wp_none_found_pictures else R.string.wp_none_found)
            pick -> getString(R.string.wp_tap_picture)
            night -> getString(R.string.wp_tap_night)
            else -> getString(R.string.wp_tap_to_use)
        }
    }

    private fun onRowClick(pos: Int) {
        when {
            adapter.showingFolders -> adapter.folders.getOrNull(pos)?.let { chooseFolder(it.first, it.second) }
            pick -> adapter.files.getOrNull(pos)?.let { returnPicked(it) }
            night -> adapter.files.getOrNull(pos)?.let { chooseNight(it) }
            pos < Scenes.IDS.size -> chooseScene(Scenes.IDS[pos])
            pos == Scenes.IDS.size -> openFolders()
            else -> adapter.files.getOrNull(pos - Adapter.HEADER_ROWS)?.let { choose(it) }
        }
    }

    /** "Slideshow from a folder…": lists the folders with at least two pictures (found off the main thread). */
    private fun openFolders() {
        if (busy) return
        val finder = WallpaperFiles.factory()
        title.text = getString(TITLE_FOLDER)
        status.text = getString(R.string.wp_looking_folders)
        adapter.setFolders(emptyList())
        Background.run(onError = { if (!isDestroyed) status.text = getString(R.string.wp_folders_read_failed) }) {
            val found = finder.folders()
            Background.post {
                if (isDestroyed || !adapter.showingFolders) return@post
                adapter.setFolders(found)
                status.text = getString(if (found.isEmpty()) R.string.wp_no_folders else R.string.wp_tap_folder)
            }
        }
    }

    private fun chooseFolder(folder: File, count: Int) {
        if (busy) return
        busy = true
        val choice = WallpaperFiles.beginPick()
        status.text = progressText(0, count)
        val ctx = applicationContext
        WallpaperFiles.run(onError = { t ->
            busy = false
            WallpaperFiles.endPick(choice)
            if (t !is WallpaperCancelledException && !isDestroyed) {
                status.text = getString(if (t is java.io.IOException && t.message == Slideshow.NO_USABLE_ERROR) R.string.slideshow_no_usable else R.string.wp_folder_failed)
            }
        }) {
            Slideshow.install(ctx, folder, choice) { done, total ->
                Background.post { if (!isDestroyed && busy) status.text = progressText(done, total) }
            }
            Background.post { installed(choice) }
        }
    }

    private fun progressText(done: Int, total: Int) = Lang.digits(this, getString(R.string.wp_copying_progress, done, total))

    /** Back in the folder list returns to the main list; Back there leaves (and cancels a copy in progress). */
    @Deprecated("Activity result API (androidx.activity) is not on the classpath")
    override fun onBackPressed() {
        if (adapter.showingFolders && !busy) {
            title.text = getString(TITLE)
            adapter.showRoot()
            showRootStatus()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    /** Hands the picture's path back to the caller; nothing is copied or installed here. */
    private fun returnPicked(file: File) {
        if (busy) return
        busy = true
        setResult(RESULT_OK, android.content.Intent().putExtra(EXTRA_PICKED_PATH, file.path))
        finish()
    }

    private fun chooseNight(file: File) {
        if (busy) return
        busy = true
        val choice = WallpaperFiles.beginNightPick()
        status.text = getString(R.string.wp_copying_file, file.name)
        val ctx = applicationContext
        WallpaperFiles.run(onError = { t ->
            busy = false
            WallpaperFiles.endNightPick(choice)
            if (t !is WallpaperCancelledException && !isDestroyed) {
                status.text = getString(R.string.wp_picture_failed, file.name)
            }
        }) {
            WallpaperFiles.installNight(ctx, file, choice)
            Background.post {
                WallpaperFiles.endNightPick(choice)
                setResult(RESULT_OK)
                if (!isDestroyed) finish()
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
        if (isFinishing && !pick) WallpaperFiles.cancelPendingPick()
        super.onDestroy()
    }

    private fun choosePicture(file: File, choice: Int) {
        status.text = getString(R.string.wp_copying_file, file.name)
        val ctx = applicationContext
        WallpaperFiles.run(onError = { t ->
            busy = false
            WallpaperFiles.endPick(choice)
            if (t !is WallpaperCancelledException && !isDestroyed) {
                status.text = getString(R.string.wp_picture_failed, file.name)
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
        status.text = getString(R.string.wp_checking_video)
        val ctx = applicationContext
        val probe = VideoFiles.defaultProbe
        val decoders = VideoFiles.defaultDecoders
        WallpaperFiles.run(onError = {
            busy = false
            WallpaperFiles.endPick(choice)
            if (!isDestroyed) status.text = getString(R.string.wp_video_failed, file.name)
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
                        status.text = if (e is VideoRejectedException) getString(e.reason) else getString(R.string.wp_video_failed, file.name)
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
            /** The animated scenes and the slideshow row, listed before the files. */
            val HEADER_ROWS = Scenes.IDS.size + 1
        }

        /** The night-picture picker: pictures only, no header rows. */
        var night = false

        var files: List<File> = emptyList()
            private set

        var folders: List<Pair<File, Int>> = emptyList()
            private set

        var showingFolders = false
            private set

        fun set(list: List<File>) { files = list; notifyDataSetChanged() }

        fun setFolders(list: List<Pair<File, Int>>) { folders = list; showingFolders = true; notifyDataSetChanged() }

        fun showRoot() { showingFolders = false; notifyDataSetChanged() }

        private fun header() = if (night) 0 else HEADER_ROWS

        override fun getCount() = if (showingFolders) folders.size else header() + files.size
        override fun getItem(position: Int): Any = when {
            showingFolders -> folders[position]
            position < Scenes.IDS.size && !night -> Scenes.IDS[position]
            position < header() -> SLIDESHOW_ROW
            else -> files[position - header()]
        }
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val ctx = parent.context
            val row = (convertView as? Row) ?: Row(ctx).apply { layoutParams = AbsListViewLP(ctx) }
            if (showingFolders) {
                val (dir, n) = folders[position]
                row.title.text = Lang.format(ctx, R.string.wp_folder_row, dir.name, Lang.ltr(ctx, dir.parentFile?.path ?: ""), n)
                row.videoTag.visibility = View.GONE
                return row
            }
            if (!night && position < Scenes.IDS.size) {
                val id = Scenes.IDS[position]
                row.title.text = Scenes.LABELS[id]?.let { ctx.getString(it) }
                row.videoTag.text = ctx.getString(R.string.scene_tag)
                row.videoTag.visibility = View.VISIBLE
                return row
            }
            if (!night && position < HEADER_ROWS) {
                row.title.text = ctx.getString(SLIDESHOW_ROW)
                row.videoTag.text = ctx.getString(R.string.wp_tag_slideshow)
                row.videoTag.visibility = View.VISIBLE
                return row
            }
            val f = files[position - header()]
            row.title.text = "${f.name}\n${f.parentFile?.path ?: ""}"
            row.videoTag.text = ctx.getString(R.string.wp_video_tag)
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
                text = ctx.getString(R.string.wp_video_tag)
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

    companion object {
        /** Intent extra: "night" picks the night picture instead of the wallpaper. */
        const val EXTRA_TARGET = "target"
        const val TARGET_NIGHT = "night"
        /** Pictures only; tapping one returns its path in [EXTRA_PICKED_PATH] and installs nothing. */
        const val TARGET_PICK = "pickPicture"
        const val EXTRA_PICKED_PATH = "app.songhome.launcher.extra.PICKED_PATH"
        val TITLE_PICK = R.string.wp_title_picture
        val TITLE = R.string.set_choose_wallpaper
        val TITLE_NIGHT = R.string.wp_title_night
        val TITLE_FOLDER = R.string.wp_title_folder
        val SLIDESHOW_ROW = R.string.wp_slideshow_row
    }
}
