package app.songhome.launcher.ui

import app.songhome.launcher.util.Lang
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.R
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppEntry
import app.songhome.launcher.apps.Folder
import app.songhome.launcher.apps.Folders
import app.songhome.launcher.apps.MusicApps
import app.songhome.launcher.apps.ShortcutResolver

/**
 * Chooses apps for a shortcuts card ([EXTRA_MULTI] true: checkboxes, "Save"/"Cancel") or one app for the
 * dock (single select: a tap returns it). Launchable apps, alphabetical. In multi mode the result keeps the
 * order apps were checked in: [EXTRA_SELECTED] entries already on the card stay first, newly checked ones
 * are appended, unchecked ones removed. Entries that are not in the list (app not installed right now)
 * are kept, in their original order, at the end. If the list cannot be loaded an error row shows and
 * Save stays disabled: a failed load never returns a result. The result echoes the request's extras plus [EXTRA_SELECTED] as
 * "package/activity" strings.
 */
class AppPickerActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))


    val adapter = Adapter()
    lateinit var list: ListView
        private set
    lateinit var saveButton: TextView
        private set
    lateinit var cancelButton: TextView
        private set

    private var multi = true
    private var musicGroup = false
    private var limit = 0
    private val chosen = ArrayList<String>()
    /** Entries the list does not contain; returned unchanged after [chosen]. */
    private val kept = ArrayList<String>()
    private var loaded = false

    /** The current selection, in order (the kept, unlisted entries last). */
    val selected: List<String> get() = chosen + kept

    /** Shown instead of the list when the apps could not be loaded. */
    lateinit var errorView: TextView
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        multi = intent.getBooleanExtra(EXTRA_MULTI, true)
        musicGroup = intent.getBooleanExtra(EXTRA_GROUP_MUSIC, false)
        limit = intent.getIntExtra(EXTRA_LIMIT, 0)
        val restored = savedInstanceState?.getStringArrayList(STATE_SELECTED)
        savedInstanceState?.getStringArrayList(STATE_KEPT)?.let { kept.addAll(it) }
        val initial = restored ?: intent.getStringArrayListExtra(EXTRA_SELECTED) ?: arrayListOf()
        val catalog = AppCatalog.get(this)
        adapter.catalog = catalog
        adapter.multi = multi
        adapter.isChecked = { it in chosen }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.background)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dpi(40), dpi(8), dpi(24), dpi(8))
        }
        bar.addView(TextView(this).apply {
            text = getString(if (musicGroup) R.string.picker_choose_music else if (multi) R.string.picker_choose_apps else R.string.picker_choose_app)
            setTextColor(Palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        cancelButton = button(getString(R.string.btn_cancel), filled = false).apply {
            setOnClickListener {
                setResult(RESULT_CANCELED)
                finish()
            }
        }
        bar.addView(cancelButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(64)))
        saveButton = button(getString(R.string.btn_save), filled = true).apply {
            isEnabled = false // until the app list is loaded
            alpha = 0.5f
            setOnClickListener { if (loaded) finishWith(chosen + kept) }
            visibility = if (multi) View.VISIBLE else View.GONE
        }
        bar.addView(saveButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(64)).apply { marginStart = dpi(12) })
        root.addView(bar)

        list = ListView(this).apply {
            adapter = this@AppPickerActivity.adapter
            divider = ColorDrawable(Palette.placeholder)
            dividerHeight = 1
            selector = ColorDrawable(Color.TRANSPARENT)
            setPadding(dpi(24), 0, dpi(24), dpi(24))
            clipToPadding = false
            setOnItemClickListener { _, _, pos, _ -> toggle(pos) }
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        errorView = TextView(this).apply {
            text = getString(LOAD_ERROR)
            setTextColor(Palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(errorView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyLanguageDirection()

        Background.run(onError = { if (!isDestroyed) showError() }) {
            val apps = catalog.launchable()
            // Folders are not music apps: the music picker lists apps only.
            val folders = if (musicGroup) emptyList() else try { Folders.ensureLoaded(applicationContext) } catch (e: RuntimeException) { emptyList() }
            val music = if (musicGroup) try { MusicApps.listBlocking(applicationContext) } catch (e: RuntimeException) { emptySet() } else emptySet()
            Background.post { if (!isDestroyed) show(apps, folders, initial, restored != null, music) }
        }
    }

    private fun showError() {
        loaded = false
        saveButton.isEnabled = false
        saveButton.alpha = 0.5f
        list.visibility = View.GONE
        errorView.visibility = View.VISIBLE
    }

    private fun show(apps: List<AppEntry>, folders: List<Folder>, initial: List<String>, alreadyMatched: Boolean, music: Set<String> = emptySet()) {
        chosen.clear()
        if (alreadyMatched) chosen.addAll(initial) else {
            val (listed, unlisted) = match(initial, apps, folders)
            chosen.addAll(listed)
            kept.clear()
            kept.addAll(unlisted)
        }
        loaded = true
        saveButton.isEnabled = true
        saveButton.alpha = 1f
        adapter.set(apps, folders, music)
    }

    /**
     * Splits card entries into components of listed apps (a bare package means its first listed activity)
     * and the entries the list does not have, each in original order.
     */
    private fun match(entries: List<String>, apps: List<AppEntry>, folders: List<Folder>): Pair<List<String>, List<String>> {
        val components = apps.map { it.component } + folders.map { Folders.ref(it.id) }
        val listed = ArrayList<String>()
        val unlisted = ArrayList<String>()
        for (raw in entries) {
            val e = ShortcutResolver.normalize(raw)
            val hit = if (Folders.idOf(e) != null || '/' in e) e.takeIf { it in components } else components.firstOrNull { it.substringBefore('/') == e }
            if (hit != null) { if (hit !in listed) listed.add(hit) } else if (raw !in unlisted) unlisted.add(raw)
        }
        return listed to unlisted
    }

    /** Row tap: multi mode toggles (appending when checked); single mode returns the app. */
    fun toggle(position: Int) {
        if (!loaded) return
        val c = when (val item = adapter.getItem(position)) {
            is AppEntry -> item.component
            is Folder -> Folders.ref(item.id)
            else -> return // the "Folders" header
        }
        if (!multi) return finishWith(listOf(c))
        if (!chosen.remove(c)) {
            if (limit > 0 && chosen.size >= limit) {
                android.widget.Toast.makeText(this, app.songhome.launcher.util.Lang.digits(this, getString(R.string.picker_limit, limit)), android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            chosen.add(c)
        }
        adapter.notifyDataSetChanged()
    }

    private fun finishWith(result: List<String>) {
        val data = Intent()
        intent.extras?.let { data.putExtras(it) }
        data.putStringArrayListExtra(EXTRA_SELECTED, ArrayList(result))
        setResult(RESULT_OK, data)
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (loaded) {
            outState.putStringArrayList(STATE_SELECTED, ArrayList(chosen))
            outState.putStringArrayList(STATE_KEPT, ArrayList(kept))
        }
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

    class Adapter : BaseAdapter() {
        internal var catalog: AppCatalog? = null
        internal var multi = true
        internal var isChecked: (String) -> Boolean = { false }

        /** The apps, alphabetical (folders are not in here). */
        var apps: List<AppEntry> = emptyList()
            private set

        /** What the list shows: with folders, the [FOLDERS] header, the folders, then the apps; else just the apps. */
        var rows: List<Any> = emptyList()
            private set

        fun set(list: List<AppEntry>, folders: List<Folder> = emptyList(), music: Set<String> = emptySet()) {
            apps = list
            val musicApps = if (music.isEmpty()) emptyList() else list.filter { it.component.substringBefore('/') in music }
            rows = when {
                musicApps.isNotEmpty() -> listOf<Any>(MUSIC_APPS) + musicApps + listOf<Any>(ALL_APPS) + list.filter { it !in musicApps }
                folders.isEmpty() -> list
                else -> listOf<Any>(FOLDERS) + folders + list
            }
            notifyDataSetChanged()
        }

        override fun getCount() = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int) = when (val r = rows[position]) {
            is AppEntry -> r.component.hashCode().toLong()
            is Folder -> Folders.ref(r.id).hashCode().toLong()
            else -> -1L
        }
        override fun hasStableIds() = true
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (rows[position] is Int) 1 else 0
        override fun isEnabled(position: Int) = rows[position] !is Int

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val item = rows[position]
            if (item is Int) {
                return (convertView as? TextView) ?: TextView(parent.context).apply {
                    setTextColor(Palette.textSecondary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    setPadding(dpi(16), dpi(16), dpi(16), dpi(4))
                    layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(56))
                }.also { it.text = parent.context.getString(item) }
            }
            val row = (convertView as? Row) ?: Row(parent)
            val entry = if (item is Folder) AppEntry(Folders.ref(item.id), item.name) else item as AppEntry
            row.bind(entry, catalog!!, multi, isChecked(entry.component))
            return row
        }
    }

    /** Icon, label and (multi mode) a checkbox; 88 dp tall. The whole row is the touch target. */
    @SuppressLint("ViewConstructor")
    class Row(parent: ViewGroup) : LinearLayout(parent.context) {
        val icon = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val label = TextView(context).apply {
            setTextColor(Palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val check = CheckBox(context).apply {
            isClickable = false
            isFocusable = false
            buttonTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Palette.accent, Palette.textSecondary),
            )
            scaleX = 1.5f
            scaleY = 1.5f
        }
        private var token = Any()

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(16), 0, dpi(16), 0)
            background = ripple(0f)
            layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(88))
            addView(icon, LayoutParams(dpi(56), dpi(56)))
            addView(label, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dpi(24) })
            addView(check, LayoutParams(dpi(64), dpi(64)))
        }

        fun bind(e: AppEntry, catalog: AppCatalog, multi: Boolean, checked: Boolean) {
            label.text = e.label
            check.visibility = if (multi) View.VISIBLE else View.GONE
            check.isChecked = checked
            contentDescription = if (multi) context.getString(if (checked) R.string.picker_row_selected else R.string.picker_row_not_selected, e.label) else e.label
            val px = dpi(72) // same key as the home screen tiles, so the icon cache is shared
            val t = Any()
            token = t
            val cached = catalog.cachedIcon(e.component, px)
            if (cached != null) icon.setImageBitmap(cached) else {
                icon.setImageResource(R.drawable.ic_app_placeholder)
                catalog.loadIcon(e.component, px) { bmp -> if (token === t && bmp != null) icon.setImageBitmap(bmp) }
            }
        }
    }

    companion object {
        const val EXTRA_MULTI = "app.songhome.launcher.extra.MULTI"
        const val EXTRA_SELECTED = "app.songhome.launcher.extra.SELECTED"
        const val EXTRA_CARD_ID = "app.songhome.launcher.extra.CARD_ID"
        const val EXTRA_ORIENTATION = "app.songhome.launcher.extra.ORIENTATION"
        /** true: list the music apps first, under a "Music apps" header (the Music apps card). */
        const val EXTRA_GROUP_MUSIC = "app.songhome.launcher.extra.GROUP_MUSIC"
        /** More than 0: the most apps that can be checked. */
        const val EXTRA_LIMIT = "app.songhome.launcher.extra.LIMIT"
        val MUSIC_APPS = R.string.picker_group_music
        val ALL_APPS = R.string.dock_all_apps
        private const val STATE_SELECTED = "selected"
        private const val STATE_KEPT = "kept"
        val FOLDERS = R.string.picker_group_folders
        val LOAD_ERROR = R.string.apps_load_failed
    }
}
