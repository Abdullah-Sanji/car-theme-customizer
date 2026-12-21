package app.songhome.launcher.share

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.songhome.launcher.Background
import app.songhome.launcher.R
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.applyLanguageDirection
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple
import app.songhome.launcher.ui.roundRect
import app.songhome.launcher.ui.userText
import app.songhome.launcher.util.Lang
import java.text.DateFormat
import java.time.Instant
import java.util.Date

/**
 * Settings → Themes and backup. Saves the current look as a theme, or everything as a backup, to the USB stick's Song Home
 * folder, and lists the files found there; tapping one applies the theme or restores the backup after a confirmation, and
 * "Undo last change" brings the previous setup back. Apply, restore and undo are refused while the layout is locked or valet
 * mode is on. All disk and binder work runs on
 * [Background] (the scan) or the share jobs' thread; a running job belongs to the process ([ShareJobs]), so rotating the
 * screen keeps it. Controls stay disabled until the first USB scan has finished.
 */
class ShareActivity : Activity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(Lang.wrap(base))

    private lateinit var statusText: TextView
    private lateinit var refreshButton: TextView
    private lateinit var hintText: TextView
    private lateinit var progressText: TextView
    private lateinit var stopButton: TextView
    private lateinit var saveThemeButton: TextView
    private lateinit var backupButton: TextView
    private lateinit var themeList: LinearLayout
    private lateinit var backupList: LinearLayout
    private lateinit var undoButton: TextView
    private lateinit var undoCaption: TextView

    private var scanned = false
    private var hasUndo = false
    private var usb: List<UsbDir> = emptyList()
    private var scanToken = 0
    private var registered = false

    private val mediaReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = scan()
    }

    private val jobListener: (ShareJobs.State) -> Unit = { render(it) }

    /** What this screen was drawn with: when a theme apply, restore or undo changes either, the screen is rebuilt. */
    private var builtAccent = 0
    private var builtVersion = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        builtAccent = Palette.accent
        builtVersion = Prefs.version
        setContentView(buildUi())
        applyLanguageDirection()
        updateControls()
    }

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onResume() {
        super.onResume()
        registerReceiver(mediaReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addDataScheme("file")
        })
        registered = true
        ShareJobs.addListener(jobListener)
        render(ShareJobs.state)
        scan()
    }

    override fun onPause() {
        ShareJobs.removeListener(jobListener)
        if (registered) { unregisterReceiver(mediaReceiver); registered = false }
        scanToken++ // a scan in flight is no longer wanted
        super.onPause()
    }

    override fun onBackPressed() {
        if (ShareJobs.state is ShareJobs.State.Running) confirmStop() else super.onBackPressed()
    }

    // ---- scanning -----------------------------------------------------------------------------------

    private class Scan(
        val usb: List<UsbDir>, val themes: List<ShareFile>, val backups: List<ShareFile>,
        val hasUndo: Boolean = false, val recovered: Boolean = false,
    )

    private fun scan() {
        val token = ++scanToken
        val perm = checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        val app = applicationContext
        Background.run(onError = { if (token == scanToken && !isDestroyed) showScan(Scan(emptyList(), emptyList(), emptyList()), perm) }) {
            val v = volumesFactory(app)
            val dirs = v.writableDirs()
            val result = Scan(
                dirs, v.listFiles(ShareVolumes.Kind.THEME, perm), v.listFiles(ShareVolumes.Kind.BACKUP, perm),
                hasUndo = ShareSwap.hasUndo(app), recovered = ShareRecovery.consumeRecoveredNotice(app),
            )
            Background.post { if (token == scanToken && !isDestroyed) showScan(result, perm) }
        }
    }

    private fun showScan(s: Scan, perm: Boolean) {
        if (Palette.accent != builtAccent || Prefs.version != builtVersion) { recreate(); return }
        scanned = true
        usb = s.usb
        statusText.text = if (s.usb.isEmpty()) getString(R.string.share_no_usb) else getString(R.string.share_usb, s.usb.first().label)
        hintText.visibility = if (!perm && s.usb.isNotEmpty()) View.VISIBLE else View.GONE
        hasUndo = s.hasUndo
        undoCaption.visibility = if (hasUndo) View.GONE else View.VISIBLE
        if (s.recovered) toast(getString(R.string.share_recovered))
        fill(themeList, s.themes, ShareVolumes.Kind.THEME, R.string.share_no_themes)
        fill(backupList, s.backups, ShareVolumes.Kind.BACKUP, R.string.share_no_backups)
        updateControls()
    }

    private fun fill(list: LinearLayout, files: List<ShareFile>, kind: ShareVolumes.Kind, @androidx.annotation.StringRes empty: Int) {
        list.removeAllViews()
        if (files.isEmpty()) {
            list.addView(text(getString(empty), 18f, Palette.textSecondary), rowLp().apply { topMargin = dpi(8); bottomMargin = dpi(8) })
            return
        }
        val df = DateFormat.getDateInstance(DateFormat.MEDIUM, Lang.locale(this))
        for (f in files) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; minimumHeight = dpi(72); gravity = Gravity.CENTER_VERTICAL }
            row.addView(text(displayName(f.name, kind), 22f, Palette.textPrimary).apply { userText() })
            val date = Lang.digits(this, df.format(Date(f.modified)))
            val size = Lang.digits(this, Formatter.formatShortFileSize(this, f.size))
            row.addView(text(getString(R.string.share_file_line, date, size), 16f, Palette.textSecondary))
            row.isClickable = true
            row.isFocusable = true
            row.background = ripple(dpi(16).toFloat(), null)
            row.setOnClickListener { if (kind == ShareVolumes.Kind.THEME) askApply(f) else askRestore(f) }
            list.addView(row, rowLp())
        }
    }

    private fun displayName(fileName: String, kind: ShareVolumes.Kind): String =
        if (fileName.lowercase().endsWith(kind.suffix)) fileName.dropLast(kind.suffix.length) else fileName

    // ---- jobs ---------------------------------------------------------------------------------------

    private fun render(s: ShareJobs.State) {
        when (s) {
            is ShareJobs.State.Idle -> progressText.visibility = View.GONE
            is ShareJobs.State.Running -> {
                progressText.text = Lang.format(this, s.label, s.percent)
                progressText.visibility = View.VISIBLE
            }
            is ShareJobs.State.Done -> {
                progressText.visibility = View.GONE
                when (val r = s.result) {
                    is ShareExport.Result.Saved -> {
                        val saved = Lang.format(this, R.string.share_saved, Lang.ltr(this, r.file.name))
                        // A backup is the file that must not be lost: say how to keep it safe through an uninstall.
                        toast(if (r.file.name.endsWith(ShareVolumes.Kind.BACKUP.suffix)) saved + "\n" + getString(R.string.share_saved_backup_note) else saved)
                    }
                    is ShareExport.Result.Failed -> toast(getString(r.reason))
                    is ShareExport.Result.Done -> toast(getString(r.message))
                }
                ShareJobs.consume()
                scan()
            }
        }
        stopButton.visibility = if (s is ShareJobs.State.Running) View.VISIBLE else View.GONE
        updateControls()
    }

    private fun updateControls() {
        val running = ShareJobs.state is ShareJobs.State.Running
        val canSave = scanned && usb.isNotEmpty() && !running
        enable(saveThemeButton, canSave)
        enable(backupButton, canSave)
        enable(refreshButton, scanned)
        enable(undoButton, scanned && hasUndo && !running)
    }

    // ---- apply, restore, undo -------------------------------------------------------------------------

    /** The layout lock and valet mode can't be bypassed through a file (the job checks again with the prefs file). */
    private fun refusedByLock(): Boolean {
        val reason = when (app.songhome.launcher.settings.Lock.lockedBy(this)) {
            app.songhome.launcher.settings.Lock.LockReason.VALET -> app.songhome.launcher.settings.Valet.VALET_ON
            app.songhome.launcher.settings.Lock.LockReason.LAYOUT -> R.string.share_unlock_first
            app.songhome.launcher.settings.Lock.LockReason.NONE -> return false
        }
        toast(getString(reason))
        return true
    }

    private fun askApply(f: ShareFile) {
        if (refusedByLock()) return
        val box = android.widget.CheckBox(this).apply {
            text = getString(R.string.share_apply_layout)
            isChecked = false
            textSize = 18f
        }
        AlertDialog.Builder(this)
            .setMessage(Lang.format(this, R.string.share_apply_confirm, displayName(f.name, ShareVolumes.Kind.THEME)))
            .setView(FrameLayout(this).apply { setPaddingRelative(dpi(24), dpi(8), dpi(24), 0); addView(box) })
            .setPositiveButton(R.string.share_apply) { _, _ -> runImport(f, ShareVolumes.Kind.THEME, box.isChecked) }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun askRestore(f: ShareFile) {
        if (refusedByLock()) return
        val date = Lang.digits(this, DateFormat.getDateInstance(DateFormat.MEDIUM, Lang.locale(this)).format(Date(f.modified)))
        AlertDialog.Builder(this)
            .setMessage(Lang.format(this, R.string.share_restore_confirm, date))
            .setPositiveButton(R.string.share_restore) { _, _ -> runImport(f, ShareVolumes.Kind.BACKUP, true) }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun runImport(f: ShareFile, kind: ShareVolumes.Kind, withLayouts: Boolean) {
        val app = applicationContext
        val label = if (kind == ShareVolumes.Kind.BACKUP) R.string.share_restoring else R.string.share_applying
        start(ShareJobs.Job(label) { progress, cancelled -> ShareSwap.importJob(app, f.file, kind, withLayouts, progress, cancelled) })
    }

    private fun askUndo() {
        if (refusedByLock()) return
        AlertDialog.Builder(this)
            .setMessage(R.string.share_undo_confirm)
            .setPositiveButton(R.string.btn_ok) { _, _ ->
                val app = applicationContext
                start(ShareJobs.Job(R.string.share_applying) { _, _ -> ShareSwap.undoJob(app) })
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun enable(v: View, on: Boolean) { v.isEnabled = on; v.alpha = if (on) 1f else 0.4f }

    private fun askThemeName() {
        val field = EditText(this).apply {
            setText(getString(R.string.share_theme_default_name))
            setSelectAllOnFocus(true)
            inputType = InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(ShareManifest.MAX_NAME))
            setSingleLine()
            userText()
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.share_theme_name)
            .setView(FrameLayout(this).apply { setPaddingRelative(dpi(24), dpi(8), dpi(24), 0); addView(field) })
            .setPositiveButton(R.string.btn_save) { _, _ -> saveTheme(field.text.toString()) }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun saveTheme(name: String) {
        val dir = usb.firstOrNull() ?: return
        val app = applicationContext
        start(ShareJobs.Job(R.string.share_saving) { progress, cancelled -> ShareExport.exportTheme(app, name, dir, progress, cancelled) })
    }

    private fun saveBackup() {
        val dir = usb.firstOrNull() ?: return
        val app = applicationContext
        start(ShareJobs.Job(R.string.share_saving) { progress, cancelled -> ShareExport.exportBackup(app, dir, Instant.now(), progress, cancelled) })
    }

    private fun start(job: ShareJobs.Job) {
        if (!ShareJobs.start(job)) toast(getString(R.string.share_busy))
    }

    private fun confirmStop() {
        AlertDialog.Builder(this)
            .setMessage(R.string.share_stop_confirm)
            .setPositiveButton(R.string.btn_stop) { _, _ -> ShareJobs.cancel() }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // ---- UI -----------------------------------------------------------------------------------------

    private fun buildUi(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val width = minOf(resources.displayMetrics.widthPixels - dpi(32), dpi(760))
        col.addView(text(getString(R.string.share_title), 30f, Palette.textPrimary, bold = true), lp(top = 0, bottom = 8))

        statusText = text("", 20f, Palette.textPrimary)
        refreshButton = button(getString(R.string.share_refresh)) { scan() }
        val status = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dpi(72) }
        status.addView(statusText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        status.addView(refreshButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dpi(16) })
        val statusGroup = group()
        statusGroup.addView(status, rowLp())
        hintText = text(getString(R.string.share_read_permission_hint), 16f, Palette.textSecondary).apply { visibility = View.GONE }
        statusGroup.addView(hintText, rowLp().apply { bottomMargin = dpi(12) })
        progressText = text("", 20f, Palette.textPrimary).apply { visibility = View.GONE }
        stopButton = button(getString(R.string.btn_stop)) { confirmStop() }.apply { visibility = View.GONE }
        val progress = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        progress.addView(progressText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        progress.addView(stopButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dpi(16) })
        statusGroup.addView(progress, rowLp().apply { bottomMargin = dpi(12) })
        col.addView(statusGroup, lp())

        col.addView(sectionTitle(getString(R.string.share_sec_themes)), lp(top = 24, bottom = 8))
        val themes = group()
        saveThemeButton = button(getString(R.string.share_save_theme)) { askThemeName() }
        themes.addView(saveThemeButton, rowLp().apply { topMargin = dpi(12); bottomMargin = dpi(12) })
        themes.addView(text(getString(R.string.share_themes_on_usb), 18f, Palette.textSecondary, bold = true), rowLp())
        themeList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        themes.addView(themeList, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(themes, lp())

        col.addView(sectionTitle(getString(R.string.share_sec_backup)), lp(top = 24, bottom = 8))
        val backups = group()
        backups.addView(text(getString(R.string.share_backup_caption), 16f, Palette.textSecondary), rowLp().apply { topMargin = dpi(12); bottomMargin = dpi(8) })
        backupButton = button(getString(R.string.share_backup_now)) { saveBackup() }
        backups.addView(backupButton, rowLp().apply { bottomMargin = dpi(8) })
        backups.addView(text(getString(R.string.share_uninstall_warning), 16f, Palette.textPrimary), rowLp().apply { bottomMargin = dpi(12) })
        backups.addView(text(getString(R.string.share_backups_on_usb), 18f, Palette.textSecondary, bold = true), rowLp())
        backupList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        backups.addView(backupList, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(backups, lp())

        val undoGroup = group()
        undoButton = button(getString(R.string.share_undo)) { askUndo() }
        undoGroup.addView(undoButton, rowLp().apply { topMargin = dpi(12); bottomMargin = dpi(8) })
        undoCaption = text(getString(R.string.share_undo_none), 16f, Palette.textSecondary)
        undoGroup.addView(undoCaption, rowLp().apply { bottomMargin = dpi(12) })
        col.addView(undoGroup, lp(top = 24))

        col.addView(text(getString(R.string.share_where_caption), 16f, Palette.textSecondary), lp(top = 16, bottom = 24).apply { marginStart = dpi(8); marginEnd = dpi(8) })

        val holder = FrameLayout(this)
        holder.addView(col, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        holder.setPadding(0, dpi(24), 0, 0)
        return ScrollView(this).apply {
            setBackgroundColor(Palette.background)
            isFillViewport = true
            addView(holder)
        }
    }

    private fun button(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 20f
        gravity = Gravity.CENTER
        minHeight = dpi(56)
        minimumWidth = dpi(96)
        setPadding(dpi(24), 0, dpi(24), 0)
        isClickable = true
        isFocusable = true
        setTextColor(if (android.graphics.Color.luminance(Palette.accent) > 0.45f) 0xFF0E1116.toInt() else android.graphics.Color.WHITE)
        background = ripple(dpi(28).toFloat(), roundRect(Palette.accent, dpi(28).toFloat()))
        setOnClickListener { if (isEnabled) onClick() }
    }

    private fun lp(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dpi(top); bottomMargin = dpi(bottom) }

    private fun rowLp() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = dpi(20); marginEnd = dpi(20) }

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = sp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun sectionTitle(s: String) = text(s, 22f, Palette.textSecondary, bold = true).apply { setPaddingRelative(dpi(8), 0, 0, 0) }

    private fun group() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(Palette.card, dpi(24).toFloat())
    }

    companion object {
        /** Where the volumes come from. Test seam; restored by [resetForTest]. */
        @Volatile
        var volumesFactory: (Context) -> ShareVolumes = { ShareVolumes(it.applicationContext) }

        internal fun resetForTest() {
            volumesFactory = { ShareVolumes(it.applicationContext) }
        }
    }
}
