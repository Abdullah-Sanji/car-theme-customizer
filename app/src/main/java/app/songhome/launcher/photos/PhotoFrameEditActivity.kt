package app.songhome.launcher.photos

import app.songhome.launcher.ui.applyLanguageDirection
import app.songhome.launcher.util.Lang
import app.songhome.launcher.R
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.layout.Card
import app.songhome.launcher.settings.SlideImporter
import app.songhome.launcher.settings.Slideshow
import app.songhome.launcher.settings.WallpaperCancelledException
import app.songhome.launcher.settings.WallpaperFiles
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple
import app.songhome.launcher.ui.roundRect
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Edits a PHOTOS card: the folder its pictures come from and the seconds per picture. "Choose folder…" lists the
 * folders with at least two pictures; picking one copies up to [PhotoFrames.MAX] of them (1280 px JPEGs) into
 * `files/frames/<id>.tmpdir` on the "songhome-frames" thread and renames it to `files/frames/<id>` when done. Back or
 * Cancel during the copy cancels it and removes the temp folder; leaving without saving also removes a folder made here.
 * Extras in: [EXTRA_FRAME] (current folder id, "" = none), [EXTRA_SECONDS], [EXTRA_CARD_ID], [EXTRA_ORIENTATION];
 * Save returns the same keys (the new id if a folder was chosen, else the old one).
 */
class PhotoFrameEditActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))

    private lateinit var status: TextView
    private lateinit var folderBox: LinearLayout
    private val chips = ArrayList<Pair<Int, TextView>>()
    lateinit var chooseButton: TextView
        private set
    lateinit var saveButton: TextView
        private set
    lateinit var cancelButton: TextView
        private set

    private var seconds = 60
    private var originalFrame = ""
    /** The folder copied by this editor and not yet saved; deleted if the editor is left without saving. */
    private var newFrame: String? = null
    private var copying: Job? = null
    private var listGeneration = 0
    private val folderRows = ArrayList<TextView>()
    private var folders: List<Pair<File, Int>> = emptyList()

    fun foldersForTest(): List<String> = folders.map { it.first.name }
    fun folderRowsForTest(): List<TextView> = folderRows
    fun statusText(): String = status.text.toString()
    fun chipsForTest(): List<TextView> = chips.map { it.second }

    /** One copy: cancelled by [cancel]; the rename and the cancel are serialised so no folder is left behind. */
    private class Job(val id: String) {
        val lock = Any()
        @Volatile var cancelled = false
        fun cancel() = synchronized(lock) { cancelled = true }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s = savedInstanceState
        originalFrame = (intent.getStringExtra(EXTRA_FRAME) ?: "").takeIf { Card.FRAME_NAME.matches(it) } ?: ""
        seconds = (s?.getInt(EXTRA_SECONDS, 0) ?: intent.getIntExtra(EXTRA_SECONDS, 0)).let { if (it in Card.FRAME_SECONDS) it else 60 }
        newFrame = s?.getString(STATE_NEW)?.takeIf { Card.FRAME_NAME.matches(it) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.background)
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dpi(40), dpi(8), dpi(24), dpi(8))
        }
        bar.addView(TextView(this).apply {
            text = getString(R.string.photos_title)
            setTextColor(Palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        cancelButton = button(getString(R.string.btn_cancel), filled = false).apply { setOnClickListener { leave() } }
        bar.addView(cancelButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(64)))
        saveButton = button(getString(R.string.btn_save), filled = true).apply { setOnClickListener { save() } }
        bar.addView(saveButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(64)).apply { marginStart = dpi(12) })
        root.addView(bar)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(40), dpi(8), dpi(40), dpi(24))
        }
        status = TextView(this).apply {
            setTextColor(Palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding(0, dpi(8), 0, dpi(12))
        }
        body.addView(status)
        chooseButton = button(getString(R.string.photos_choose_folder), filled = false).apply { setOnClickListener { listFolders() } }
        body.addView(chooseButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(64)))

        val chipRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        for ((secs, label) in listOf(10 to getString(R.string.dur_sec, 10), 30 to getString(R.string.dur_sec, 30), 60 to getString(R.string.dur_min, 1), 300 to getString(R.string.dur_min, 5)).map { it.first to Lang.digits(this, it.second) }) {
            val c = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                setPadding(dpi(24), 0, dpi(24), 0)
                isClickable = true
                setOnClickListener { seconds = secs; styleChips() }
            }
            chips.add(secs to c)
            chipRow.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(56)).apply { marginEnd = dpi(8) })
        }
        styleChips()
        body.addView(chipRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(16) })

        folderBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(ScrollView(this).apply { addView(folderBox) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dpi(16) })
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyLanguageDirection()

        showCount(newFrame ?: originalFrame)
    }

    /** "<n> photos" for the folder [id] (counted off main), or nothing for none. */
    private fun showCount(id: String) {
        status.text = ""
        if (id.isEmpty()) return
        val app = applicationContext
        Background.run {
            val n = PhotoFrames.slides(app, id).size
            Background.post { if (!isDestroyed && copying == null && status.text.isEmpty() && n > 0) status.text = Lang.digits(this, getString(R.string.photos_count, n)) }
        }
    }

    private fun styleChips() {
        val r = dp(16f)
        for ((secs, v) in chips) {
            val sel = secs == seconds
            v.setTextColor(if (sel) Palette.background else Palette.textPrimary)
            v.background = ripple(r, roundRect(if (sel) Palette.accent else Palette.placeholder, r))
        }
    }

    private fun listFolders() {
        if (copying != null) return
        val gen = ++listGeneration
        status.text = getString(R.string.wp_looking_folders)
        val finder = WallpaperFiles.factory()
        Background.run(onError = { if (!isDestroyed && gen == listGeneration) status.text = getString(R.string.wp_folders_read_failed) }) {
            val found = finder.folders()
            Background.post {
                if (isDestroyed || gen != listGeneration || copying != null) return@post
                folders = found
                showFolders()
                status.text = getString(if (found.isEmpty()) R.string.wp_no_folders else R.string.photos_tap_folder)
            }
        }
    }

    private fun showFolders() {
        folderBox.removeAllViews()
        folderRows.clear()
        for ((dir, n) in folders) {
            val row = TextView(this).apply {
                text = Lang.format(this@PhotoFrameEditActivity, R.string.wp_folder_row, dir.name, Lang.ltr(this@PhotoFrameEditActivity, dir.parentFile?.path ?: ""), n)
                setTextColor(Palette.textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dpi(72)
                setPadding(dpi(24), dpi(8), dpi(24), dpi(8))
                background = ripple(dp(24f), roundRect(Palette.card, dp(24f)))
                isClickable = true
                setOnClickListener { copyFrom(dir) }
            }
            folderRows.add(row)
            folderBox.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dpi(8) })
        }
    }

    // ---- copy ------------------------------------------------------------------------------------

    private fun copyFrom(folder: File) {
        if (copying != null) return
        val job = Job(PhotoFrames.newId())
        copying = job
        listGeneration++
        folderBox.removeAllViews()
        folderRows.clear()
        saveButton.alpha = 0.5f
        status.text = progressText(0, 0)
        val dropped = newFrame // a folder copied earlier in this session is replaced
        val app = applicationContext
        executor.execute {
            val tmp = PhotoFrames.tmpDir(app, job.id) // filesDir is a disk call: off main
            val dest = PhotoFrames.dir(app, job.id)
            var error: Throwable? = null
            var count = 0
            try {
                dropped?.let { PhotoFrames.dir(app, it).deleteRecursively() }
                tmp.deleteRecursively()
                tmp.mkdirs()
                count = SlideImporter.importInto(folder, tmp, PhotoFrames.MAX_SIDE, PhotoFrames.MAX, { !job.cancelled }) { done, total ->
                    Background.post { if (!isDestroyed && copying === job) status.text = progressText(done, total) }
                    progressSeam?.invoke(done, total)
                }
                if (count < 2) throw IOException(Slideshow.NO_USABLE_ERROR)
                synchronized(job.lock) {
                    if (job.cancelled) throw WallpaperCancelledException()
                    move(tmp, dest)
                }
            } catch (t: Throwable) {
                error = t
            } finally {
                if (error != null || tmp.exists()) tmp.deleteRecursively()
            }
            Background.post { finished(job, count, error) }
        }
    }

    private fun finished(job: Job, count: Int, error: Throwable?) {
        if (copying !== job) return
        copying = null
        saveButton.alpha = 1f
        if (isDestroyed) return
        if (error == null) {
            newFrame = job.id
            status.text = Lang.digits(this, getString(R.string.photos_count, count))
        } else {
            newFrame = null
            if (error is WallpaperCancelledException) return
            status.text = getString(if (error is IOException && error.message == Slideshow.NO_USABLE_ERROR) R.string.slideshow_no_usable else R.string.wp_folder_failed)
        }
    }

    private fun progressText(done: Int, total: Int) = Lang.digits(this, getString(R.string.wp_copying_progress, done, total))

    private fun move(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath())
        }
    }

    // ---- leaving -----------------------------------------------------------------------------------

    private fun save() {
        if (copying != null) return
        setResult(RESULT_OK, Intent()
            .putExtra(EXTRA_FRAME, newFrame ?: originalFrame)
            .putExtra(EXTRA_SECONDS, seconds)
            .putExtra(EXTRA_CARD_ID, intent.getStringExtra(EXTRA_CARD_ID))
            .putExtra(EXTRA_ORIENTATION, intent.getStringExtra(EXTRA_ORIENTATION)))
        newFrame = null // kept: the card uses it now
        finish()
    }

    /** Cancel / Back: stop a copy in progress, remove what this editor made, return nothing. */
    private fun leave() {
        setResult(RESULT_CANCELED)
        discard()
        finish()
    }

    /** Stops a copy in progress and removes the folder (and temp folder) this editor made; safe to call twice. */
    private fun discard() {
        val job = copying
        job?.cancel()
        copying = null
        val orphan = newFrame ?: job?.id
        newFrame = null
        if (orphan != null) {
            val app = applicationContext
            executor.execute {
                PhotoFrames.tmpDir(app, orphan).deleteRecursively()
                PhotoFrames.dir(app, orphan).deleteRecursively()
            }
        }
    }

    @Deprecated("Activity result API (androidx.activity) is not on the classpath")
    override fun onBackPressed() = leave()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(EXTRA_SECONDS, seconds)
        newFrame?.let { outState.putString(STATE_NEW, it) }
    }

    override fun onDestroy() {
        // A copy in progress belongs to this instance: stop it (rotation too; its temp folder goes with it).
        copying?.cancel()
        copying = null
        listGeneration++
        if (isFinishing) discard()
        super.onDestroy()
    }

    private fun button(label: String, filled: Boolean) = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setPadding(dpi(32), 0, dpi(32), 0)
        val r = dp(32f)
        if (filled) {
            setTextColor(Palette.background)
            background = ripple(r, roundRect(Palette.accent, r))
        } else {
            setTextColor(Palette.textPrimary)
            background = ripple(r, roundRect(Palette.placeholder, r))
        }
        isClickable = true
    }

    companion object {
        const val EXTRA_FRAME = "app.songhome.launcher.extra.FRAME"
        const val EXTRA_SECONDS = "app.songhome.launcher.extra.SECONDS"
        const val EXTRA_CARD_ID = "app.songhome.launcher.extra.CARD_ID"
        const val EXTRA_ORIENTATION = "app.songhome.launcher.extra.ORIENTATION"
        private const val STATE_NEW = "newFrame"

        private val serial: Executor = Executors.newSingleThreadExecutor { r ->
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                r.run()
            }, "songhome-frames").apply { isDaemon = true }
        }

        /** Where copies and deletes run: one thread of its own. Tests replace it. */
        @Volatile internal var executor: Executor = serial

        /** Tests: called on the copy thread after each picture (done, total). */
        @Volatile internal var progressSeam: ((Int, Int) -> Unit)? = null

        internal fun resetForTest() { executor = serial; progressSeam = null }
    }
}
