package app.songhome.launcher.ui

import app.songhome.launcher.R
import android.app.Activity
import android.app.AlertDialog
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import app.songhome.launcher.Background
import app.songhome.launcher.apps.AppCatalog
import app.songhome.launcher.apps.AppEntry
import app.songhome.launcher.apps.AppLauncher
import app.songhome.launcher.apps.Folder
import app.songhome.launcher.apps.Folders
import app.songhome.launcher.apps.UsageCounts
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.settings.Valet

/**
 * Every launchable app: alphabetical by default (or most used first), 6 columns in landscape, 4 in portrait. A search
 * box narrows the list as you type (it also finds apps inside folders). Folders come first and hold apps; hidden apps are
 * left out. Tap launches (a folder opens its panel), long-press opens a small menu (hide, folders, rename), Back closes.
 */
class AppDrawerActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))


    lateinit var grid: GridView
        private set
    lateinit var search: EditText
        private set

    /** "No apps found". */
    lateinit var emptyView: TextView
        private set

    val adapter = Adapter()

    private var allApps: List<AppEntry> = emptyList()
    private var counts: Map<String, Int> = emptyMap()
    private var loaded = false
    private var menu: PopupWindow? = null
    private var dialog: AlertDialog? = null
    private lateinit var catalog: AppCatalog

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        Prefs.ensureLoading(this)
        catalog = AppCatalog.get(this)
        adapter.catalog = catalog
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.background)
            // The search box must not grab the focus (and open the keyboard) on its own.
            isFocusableInTouchMode = true
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(40), dpi(28), dpi(40), dpi(8))
        }
        bar.addView(TextView(this).apply {
            text = getString(R.string.dock_all_apps)
            setTextColor(Palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        search = EditText(this).apply {
            hint = getString(SEARCH_HINT)
            setHintTextColor(Palette.textSecondary)
            setTextColor(Palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            userText()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dpi(24), 0, dpi(24), 0)
            background = roundRect(Palette.placeholder, dp(32f))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = rebuild()
            })
        }
        bar.addView(search, LinearLayout.LayoutParams(dpi(360), dpi(64)))
        root.addView(bar)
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
            setOnItemClickListener { _, view, pos, _ -> onRowClick(view, this@AppDrawerActivity.adapter.getItem(pos)) }
            setOnItemLongClickListener { _, view, pos, _ -> onRowLongClick(view, this@AppDrawerActivity.adapter.getItem(pos)) }
        }
        emptyView = TextView(this).apply {
            text = getString(NO_APPS)
            setTextColor(Palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        val body = FrameLayout(this)
        body.addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        body.addView(emptyView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyLanguageDirection()
        root.requestFocus()

        Background.run {
            val apps = try { catalog.launchable() } catch (e: RuntimeException) { emptyList() }
            val used = try { UsageCounts.countsBlocking(applicationContext) } catch (e: RuntimeException) { emptyMap() }
            try { Folders.ensureLoaded(applicationContext) } catch (e: RuntimeException) { /* none */ }
            Background.post {
                if (isDestroyed) return@post
                allApps = apps
                counts = used
                loaded = true
                rebuild()
                Prefs.whenLoaded(this) { if (!isDestroyed) rebuild() } // hidden apps and the sort come with the prefs
            }
        }
    }

    // ---- what the list shows -----------------------------------------------------------------------------------

    private fun rebuild() {
        if (!loaded) return
        val p = Prefs.get(this)
        val valet = Valet.active(this)
        val rows = buildRows(
            if (valet) allApps.filterNot { Valet.hidesComponent(this, it.component) } else allApps,
            (Folders.current() ?: emptyList()).let { fs -> if (valet) fs.filterNot { Valet.hidesComponent(this, Folders.ref(it.id)) } else fs },
            p?.hiddenApps ?: emptySet(), counts,
            p?.appSort ?: Prefs.SORT_AZ, search.text?.toString() ?: "",
        )
        adapter.set(rows)
        emptyView.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
    }

    /** The rows as shown: [Folder]s and [AppEntry]s. (Tests.) */
    fun sortedForTest(): List<Any> = adapter.rows

    // ---- taps -----------------------------------------------------------------------------------------------------

    private fun onRowClick(view: View?, row: Any) {
        when (row) {
            is Folder -> FolderPanel.show(view ?: grid, row, catalog, onLongPress = { c -> removeFromFolder(row.id, c) }) { c -> if (AppLauncher.launch(this, c)) finish() }
            is AppEntry -> if (AppLauncher.launch(this, row.component)) finish()
        }
    }

    private fun onRowLongClick(view: View?, row: Any): Boolean {
        if (lockedCheck() || app.songhome.launcher.settings.Lock.isLocked(this)) return false
        val items = ArrayList<Pair<Int, () -> Unit>>()
        when (row) {
            is Folder -> {
                items.add(RENAME to { promptName(row.name) { name -> Folders.rename(row.id, name); persist() } })
                items.add(DELETE_FOLDER to { confirmDelete(row) })
            }
            is AppEntry -> {
                items.add(HIDE to { hide(row.component) })
                val inFolder = Folders.current()?.firstOrNull { row.component in it.apps }
                if (inFolder != null) items.add(REMOVE_FROM_FOLDER to { Folders.removeApp(inFolder.id, row.component); persist() })
                else items.add(ADD_TO_FOLDER to { chooseFolder(row.component) })
            }
            else -> return false
        }
        showMenu(view ?: grid, items)
        return true
    }

    /** Long-press on a folder panel tile: the one-item "Remove from folder" menu (blocked while the layout is locked). */
    private fun removeFromFolder(folderId: String, component: String) {
        if (lockedCheck() || app.songhome.launcher.settings.Lock.isLocked(this)) {
            Toast.makeText(this, EditController.LOCKED, Toast.LENGTH_SHORT).show()
            return
        }
        showMenu(grid, listOf(REMOVE_FROM_FOLDER to { Folders.removeApp(folderId, component); persist() }))
    }

    private fun showMenu(anchor: View, items: List<Pair<Int, () -> Unit>>) {
        dismissMenu()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(Palette.placeholder, dp(16f))
            setPadding(0, dpi(8), 0, dpi(8))
        }
        val popup = PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        popup.elevation = dp(8f)
        for ((label, action) in items) {
            content.addView(TextView(this).apply {
                text = getString(label)
                setTextColor(Palette.textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dpi(32), 0, dpi(32), 0)
                background = ripple(0f)
                isClickable = true
                setOnClickListener { dismissMenu(); action() }
            }, LinearLayout.LayoutParams(dpi(300), dpi(72)))
        }
        popup.setOnDismissListener { if (menu === popup) menu = null }
        menu = popup
        try {
            popup.showAtLocation(anchor, Gravity.CENTER, 0, 0)
        } catch (e: RuntimeException) {
            menu = null // the window is going away
        }
    }

    private fun dismissMenu() {
        val m = menu ?: return
        menu = null
        try { m.dismiss() } catch (e: RuntimeException) { /* already gone */ }
    }

    /** The long-press menu, while it is showing. (Tests.) */
    fun longPressMenuForTest(): PopupWindow? = menu?.takeIf { it.isShowing }

    fun dismissMenuForTest() = dismissMenu()

    // ---- actions --------------------------------------------------------------------------------------------------

    private fun hide(component: String) {
        val p = Prefs.get(this) ?: return
        p.hiddenApps = p.hiddenApps + component
        rebuild()
    }

    private fun persist() {
        Folders.current()?.let { Folders.save(this, it) }
        rebuild()
    }

    private fun chooseFolder(component: String) {
        val folders = Folders.current() ?: emptyList()
        val names = folders.map { it.name } + getString(NEW_FOLDER)
        showDialog(AlertDialog.Builder(this).setItems(names.toTypedArray()) { _, i ->
            if (i < folders.size) {
                if (Folders.addApp(folders[i].id, component)) persist()
                else Toast.makeText(this, FOLDER_FULL, Toast.LENGTH_SHORT).show()
            } else promptName(getString(R.string.folder_default_name)) { name -> createFolder(component, name) }
        })
    }

    /** Makes a folder named [name] holding [component]. */
    fun createFolderForTest(component: String, name: String) = createFolder(component, name)

    private fun createFolder(component: String, name: String) {
        if (Folders.create(name, component) == null) {
            Toast.makeText(this, TOO_MANY_FOLDERS, Toast.LENGTH_SHORT).show()
            return
        }
        persist()
    }

    private fun promptName(initial: String, done: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(initial)
            setSelectAllOnFocus(true)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            userText()
        }
        showDialog(
            AlertDialog.Builder(this).setTitle(R.string.folder_name_title).setView(input)
                .setPositiveButton(R.string.btn_ok) { _, _ -> done(input.text.toString()) }
                .setNegativeButton(R.string.btn_cancel, null)
        )
    }

    private fun confirmDelete(f: Folder) {
        showDialog(
            AlertDialog.Builder(this).setMessage(DELETE_CONFIRM)
                .setPositiveButton(R.string.btn_delete) { _, _ -> Folders.delete(f.id); persist() }
                .setNegativeButton(R.string.btn_cancel, null)
        )
    }

    private fun showDialog(b: AlertDialog.Builder) {
        dialog?.dismiss()
        dialog = b.create().also { it.show() }
    }

    override fun onStop() {
        dismissMenu()
        dialog?.dismiss()
        dialog = null
        FolderPanel.dismissAll()
        super.onStop()
    }

    // ---- adapter --------------------------------------------------------------------------------------------------

    class Adapter : BaseAdapter() {
        internal var catalog: AppCatalog? = null

        /** What is shown: [Folder]s first, then [AppEntry]s. */
        var rows: List<Any> = emptyList()
            private set

        /** The app rows only. */
        var apps: List<AppEntry> = emptyList()
            private set

        fun set(list: List<Any>) {
            rows = list
            apps = list.filterIsInstance<AppEntry>()
            notifyDataSetChanged()
        }

        override fun getCount() = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int) = entryOf(rows[position]).component.hashCode().toLong()
        override fun hasStableIds() = true

        private fun entryOf(row: Any) = if (row is Folder) AppEntry(Folders.ref(row.id), row.name) else row as AppEntry

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val tile = (convertView as? AppTileView) ?: AppTileView(parent.context).apply {
                // Clicks go to the GridView's item listener.
                isClickable = false
                isFocusable = false
                layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, parent.context.dpi(150))
            }
            tile.bind(entryOf(rows[position]), catalog!!, force = true)
            return tile
        }
    }

    companion object {
        val SEARCH_HINT = R.string.applist_search
        val NO_APPS = R.string.applist_none
        val HIDE = R.string.applist_hide
        val ADD_TO_FOLDER = R.string.applist_add_folder
        val REMOVE_FROM_FOLDER = R.string.applist_remove_folder
        val NEW_FOLDER = R.string.applist_new_folder
        val RENAME = R.string.folder_rename
        val DELETE_FOLDER = R.string.folder_delete
        val DELETE_CONFIRM = R.string.folder_delete_confirm
        val FOLDER_FULL = R.string.folder_full
        val TOO_MANY_FOLDERS = R.string.folder_too_many

        fun columnsFor(orientation: Int) = if (orientation == Configuration.ORIENTATION_PORTRAIT) 4 else 6

        /** True while the layout is locked: no long-press menu then. Task 6 points this at the lock. */
        @Volatile
        internal var lockedCheck: () -> Boolean = { false }

        internal fun resetForTest() { lockedCheck = { false } }

        /**
         * The list for [query] (empty = no search). Searching shows the matching apps, also those inside folders, and
         * folders whose name matches; otherwise folders come first and their apps leave the list. Hidden apps are never
         * shown. [apps] arrives alphabetical; "used" puts the most launched first (ties stay alphabetical).
         */
        internal fun buildRows(
            apps: List<AppEntry>,
            folders: List<Folder>,
            hidden: Set<String>,
            counts: Map<String, Int>,
            sort: String,
            query: String,
        ): List<Any> {
            val visible = apps.filter { it.component !in hidden }
            val q = query.trim()
            if (q.isNotEmpty()) {
                val hits = visible.filter { it.label.contains(q, ignoreCase = true) }
                return folders.filter { it.name.contains(q, ignoreCase = true) } + order(hits, counts, sort)
            }
            val inFolders = folders.flatMapTo(HashSet()) { it.apps }
            return folders + order(visible.filter { it.component !in inFolders }, counts, sort)
        }

        private fun order(apps: List<AppEntry>, counts: Map<String, Int>, sort: String): List<AppEntry> =
            if (sort == Prefs.SORT_USED) apps.sortedByDescending { counts[it.component] ?: 0 } else apps
    }
}
