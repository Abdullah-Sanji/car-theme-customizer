package app.songhome.launcher.ui

import app.songhome.launcher.util.Lang
import app.songhome.launcher.R
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.os.SystemClock
import android.widget.Toast
import app.songhome.launcher.layout.Card
import app.songhome.launcher.ui.cards.CardView
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.DefaultLayouts
import app.songhome.launcher.layout.GridSpec
import app.songhome.launcher.layout.LayoutPreset
import app.songhome.launcher.layout.HomeLayout
import app.songhome.launcher.layout.LayoutEngine
import app.songhome.launcher.layout.LayoutStore
import app.songhome.launcher.layout.PageRef
import app.songhome.launcher.layout.PageSet
import app.songhome.launcher.layout.PageStore
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.layout.Place
import app.songhome.launcher.people.ContactsEditActivity
import app.songhome.launcher.photos.PhotoFrameEditActivity
import app.songhome.launcher.ui.cards.SourcesCardView
import app.songhome.launcher.note.NoteEditActivity
import app.songhome.launcher.places.PlacesEditActivity
import app.songhome.launcher.Background
import app.songhome.launcher.widgets.WidgetAdds
import app.songhome.launcher.widgets.WidgetBackend
import app.songhome.launcher.widgets.WidgetPickerActivity
import app.songhome.launcher.widgets.Widgets
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Edit mode for one HomeActivity instance (one orientation). Long-press (600 ms) on the grid or dock
 * enters it; Done, Back, HOME, onStop and rotation leave it. The in-memory page layouts are the source of truth
 * on the main thread ([layout] is the current page's); every committed change is handed to [LayoutSaves]
 * (one background thread, in order) for this orientation only, saved with the id of the page it belongs to.
 * The dock belongs to page 1's layout whichever page is showing. All layout math is [LayoutEngine]'s; this
 * class only maps touches to it.
 */
class EditController(
    private val activity: Activity,
    private val pager: HomePager,
    private val overlay: EditOverlay,
    private val dock: DockView,
    private val orientation: Orientation,
    private val factory: (Card) -> View,
    private val widgets: () -> WidgetBackend = { Widgets.get(activity) },
) {
    /** Page 1 first (id [PageStore.MAIN]), then the extra pages in manifest order. */
    private val ids = ArrayList<String>()
    private val layouts = ArrayList<HomeLayout>()
    private var manifestOk = true

    /** The current page's layout; null until bound. */
    val layout: HomeLayout? get() = layouts.getOrNull(currentPage)

    /** The extra pages' ids, in order (page 1 is not listed). */
    val pageIds: List<String> get() = ids.drop(1)

    val currentPage: Int get() = pager.currentPage

    private val grid: CardGridView get() = pager.grids[currentPage.coerceIn(0, pager.grids.size - 1)]

    /** Called when the page count or the current page changed (Home refreshes the dots). */
    var onPagesChanged: (() -> Unit)? = null

    /** The "Pages" popup while it is open. */
    var pagesMenu: PopupWindow? = null
        private set

    var editing = false
        private set

    /** Called after edit mode was left (Done, Back, HOME, stop): Home applies a day/night change it held back. */
    var onExit: (() -> Unit)? = null

    /** The "+ Add card" popup while it is open. */
    var addMenu: PopupWindow? = null
        private set

    /** Quick options (long-press a card, no edit mode) are on; Home sets this from the prefs. */
    var quickOptionsEnabled: () -> Boolean = { false }

    /** The layout lock is on (Home sets this from [app.songhome.launcher.settings.Lock]): no edit mode, no quick options. */
    var isLocked: () -> Boolean = { false }

    /** Cards that stay in the layout but are not built (valet mode); Home sets it. */
    var hideCard: (Card) -> Boolean = { false }

    private var lockedToastAt = Long.MIN_VALUE

    /** "Layout is locked" — at most once per [LOCKED_TOAST_GAP_MS]. */
    private fun toastLocked() {
        val t = SystemClock.uptimeMillis()
        if (lockedToastAt != Long.MIN_VALUE && t - lockedToastAt < LOCKED_TOAST_GAP_MS) return
        lockedToastAt = t
        val valet = app.songhome.launcher.settings.Lock.lockedBy(activity) == app.songhome.launcher.settings.Lock.LockReason.VALET
        if (valet) Toast.makeText(activity, VALET_ON, Toast.LENGTH_SHORT).show() else Toast.makeText(activity, LOCKED, Toast.LENGTH_SHORT).show()
    }

    /** Called when edit mode is entered (Home clears the dim layer). */
    var onEnter: (() -> Unit)? = null

    /** The quick-options popup while it is open. */
    var quickMenu: PopupWindow? = null
        private set

    /** The "Layouts" popup while it is open. */
    var layoutsMenu: PopupWindow? = null
        private set

    /** The "Replace this screen's layout?" dialog while it is showing. */
    private var confirmDialog: android.app.AlertDialog? = null

    /** The "Allow Song Home to show widgets" dialog while it is showing. */
    private var bindDialog: android.app.AlertDialog? = null

    private val spec = GridSpec.forOrientation(orientation)
    private val main = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop
    private val lift = activity.dp(8f)

    private val gridPress = LongPress { x, y -> grid.cardAt(x, y) }
    private val dockPress = LongPress { _, _ -> null }

    /** Another touch handler (the home gestures) chained after the long-press on every grid; it sees every event. */
    var extraTouch: ((MotionEvent) -> Boolean)? = null

    private val gridTouch: (MotionEvent) -> Boolean = { ev ->
        val pressed = gridPress(ev)
        val extra = extraTouch?.invoke(ev) ?: false
        pressed || extra
    }

    /** True between starting the app picker and its result: its onStop must not end edit mode. */
    private var pickerOpen = false
    private var pendingResult: Triple<Int, Int, Intent?>? = null

    init {
        overlay.grid = grid
        overlay.visibility = View.GONE
        overlay.touchHandler = ::onOverlayTouch
        overlay.addButton.setOnClickListener { showAddMenu() }
        overlay.layoutsButton.setOnClickListener { showLayoutsMenu() }
        overlay.pagesButton.setOnClickListener { showPagesMenu() }
        overlay.doneButton.setOnClickListener { exit() }
        for (g in pager.grids) g.touchInterceptor = gridTouch
        pager.onPageChanged = { pageChanged() }
        dock.touchInterceptor = dockPress
        dock.onRemove = { entry -> layouts.firstOrNull()?.let { l -> commitAt(0, l.copy(dock = dockBase(l).filter { normalize(it) != entry })) } }
        dock.onAdd = { openPicker(REQ_DOCK, null, emptyList(), multi = false) }
    }

    private fun newGrid() = CardGridView(activity).also {
        it.grid = spec
        it.touchInterceptor = gridTouch
        it.editMode = editing
        it.skip = { c -> hideCard(c) }
    }

    /** Shows page 1 alone (the loaded [l]); see [bindPages]. */
    fun bind(l: HomeLayout) = bindPages(PageSet(listOf(PageRef(PageStore.MAIN, l)), true))

    /**
     * Shows every page of [set] (page 1 first) and goes to [page] (clamped). A picker result that arrived first is
     * applied now. With an unreadable manifest only page 1 is shown and pages cannot be added (the manifest is kept).
     */
    fun bindPages(set: PageSet, page: Int = 0) {
        ids.clear()
        layouts.clear()
        for (p in set.pages) {
            ids.add(p.id)
            layouts.add(p.layout)
        }
        manifestOk = set.manifestOk
        pager.setPageCount(ids.size, ::newGrid)
        pager.grids.forEachIndexed { i, g -> g.skip = { c -> hideCard(c) }; g.bind(layouts[i], factory) }
        dock.setApps(layouts[0].dock)
        pager.goTo(page, false)
        overlay.grid = grid
        if (editing) decorate()
        onPagesChanged?.invoke()
        pendingResult?.let { (req, res, data) ->
            pendingResult = null
            onActivityResult(req, res, data)
        }
    }

    /** Valet mode turned out to be on after the cards were built: rebuild every page so hidden cards drop out. */
    fun rebindForValet() {
        if (editing) return
        pager.grids.forEachIndexed { i, g -> layouts.getOrNull(i)?.let { g.bind(it, factory) } }
    }

    fun enter() {
        if (editing || layout == null) return
        if (isLocked()) { toastLocked(); return }
        dismissQuick()
        editing = true
        onEnter?.invoke()
        for (g in pager.grids) g.editMode = true
        dock.editMode = true
        pager.swipeEnabled = false
        // The bar takes the top strip, so no card or button sits under it.
        pager.setTopInset(overlay.barHeight)
        overlay.visibility = View.VISIBLE
        decorate()
        grid.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    fun exit() {
        cancelLongPress()
        dismissQuick()
        dismissBindDialog() // cancels the widget add
        if (!pickerOpen && WidgetAdds.pending != null) WidgetAdds.cancel(widgets())
        if (!editing) return
        cancelGesture()
        dismissMenu()
        dismissLayoutsMenu()
        dismissPagesMenu()
        dismissConfirm()
        editing = false
        for (g in pager.grids) g.editMode = false
        dock.editMode = false
        pager.swipeEnabled = true
        pager.setTopInset(0)
        overlay.clearCards()
        overlay.visibility = View.GONE
        for (g in pager.grids) for (i in 0 until g.childCount) {
            val v = g.getChildAt(i)
            v.foreground = null
            (v as? CardView)?.onEditModeChanged(false)
        }
        onExit?.invoke()
    }

    /** Back: leaves edit mode; returns false if not editing (Back then does nothing on home). */
    fun onBackPressed(): Boolean {
        if (!editing) return false
        exit()
        return true
    }

    fun onNewIntent() = exit()

    /** Editing, or a popup, menu or dialog of this controller (or a picker) is open: the idle clock must not appear. */
    fun isBusy(): Boolean = editing || pickerOpen || quickMenu != null || addMenu != null || pagesMenu != null ||
        layoutsMenu != null || confirmDialog != null || bindDialog != null

    /** Any picker result has been delivered by now (it comes before onResume); never stay locked out of it. */
    fun onResume() {
        pickerOpen = false
        if (editing && isLocked()) exit() // locked from Settings while we were away
    }

    fun onStop() {
        cancelLongPress()
        dismissQuick()
        if (!editing) dismissConfirm()
        if (pickerOpen) cancelGesture() else exit()
    }

    private fun cancelLongPress() {
        gridPress.cancel()
        dockPress.cancel()
    }

    fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        dismissQuick()
        dismissBindDialog()
        dismissMenu()
        dismissLayoutsMenu()
        dismissPagesMenu()
        dismissConfirm()
    }

    // ---- committing -------------------------------------------------------------------------------

    private fun commit(new: HomeLayout) = commitAt(currentPage, new)

    private fun commitAt(page: Int, new: HomeLayout) {
        val old = layouts.getOrNull(page) ?: return
        if (new == old) return
        layouts[page] = new
        pager.grids[page].bind(new, factory)
        // Widget cards that went away (remove, preset) give their ids back.
        val kept = new.cards.filter { it.type == CardType.WIDGET }.map { it.widgetId }.toSet()
        val gone = old.cards.filter { it.type == CardType.WIDGET && it.widgetId != 0 && it.widgetId !in kept }.map { it.widgetId }
        if (gone.isNotEmpty()) {
            val backend = widgets()
            Background.run { gone.forEach { backend.delete(it) } }
        }
        if (page == 0 && new.dock != old.dock) dock.setApps(new.dock)
        if (page == 0) LayoutSaves.save(activity, orientation, new)
        else LayoutSaves.save(activity, orientation, new.copy(dock = emptyList()), ids[page])
        if (editing && page == currentPage) decorate()
    }

    // The handle is dragged, never clicked.
    @SuppressLint("ClickableViewAccessibility")
    private fun decorate() {
        val l = layout ?: return
        for (g in pager.grids) for (i in 0 until g.childCount) {
            val v = g.getChildAt(i)
            v.foreground = EditOverlay.outline(activity)
            (v as? CardView)?.onEditModeChanged(true)
        }
        overlay.setCards(l.cards) { d ->
            d.remove.setOnClickListener { layout?.let { commit(LayoutEngine.remove(it, d.card.id)) } }
            d.handle.setOnTouchListener { v, ev -> onHandleTouch(d.card.id, v, ev); true }
            d.style.setOnClickListener {
                val card = layout?.cards?.firstOrNull { it.id == d.card.id } ?: return@setOnClickListener
                openStyle(card)
            }
            d.editApps?.setOnClickListener {
                val card = layout?.cards?.firstOrNull { it.id == d.card.id } ?: return@setOnClickListener
                openEditor(card)
            }
        }
    }

    /** The "Edit ..." pill / quick option of [card]: the editor that belongs to its kind. */
    private fun openEditor(card: Card) = when (card.type) {
        CardType.PLACES -> openPlaces(card)
        CardType.NOTE -> openNote(card)
        CardType.CONTACTS -> openContacts(card)
        CardType.PHOTOS -> openPhotos(card)
        CardType.SOURCES -> openPicker(REQ_SHORTCUTS, card.id, card.apps, multi = true, music = true)
        else -> openPicker(REQ_SHORTCUTS, card.id, card.apps, multi = true)
    }

    // ---- add card ---------------------------------------------------------------------------------

    private fun showAddMenu() {
        if (addMenu != null) return
        dismissLayoutsMenu()
        dismissPagesMenu()
        val rowH = activity.dpi(72)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, activity.dpi(8), 0, activity.dpi(8))
        }
        for ((group, items) in ADD_GROUPS) {
            content.addView(TextView(activity).apply {
                text = activity.getString(group)
                setTextColor(Palette.textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER_VERTICAL
                setPadding(activity.dpi(32), 0, activity.dpi(32), 0)
            }, LinearLayout.LayoutParams(activity.dpi(260), activity.dpi(40)))
            for ((type, label) in items) {
                content.addView(TextView(activity).apply {
                    text = activity.getString(label)
                    tag = type
                    setTextColor(Palette.textPrimary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(activity.dpi(32), 0, activity.dpi(32), 0)
                    background = ripple(0f)
                    setOnClickListener { addCard(type) }
                }, LinearLayout.LayoutParams(activity.dpi(260), rowH))
            }
        }
        // The list is longer than the screen is tall: a scrolling popup no taller than the room below the button.
        val scroll = ScrollView(activity).apply {
            background = roundRect(Palette.placeholder, activity.dp(16f))
            addView(content)
        }
        val screenH = activity.resources.displayMetrics.heightPixels
        val loc = IntArray(2)
        overlay.addButton.getLocationOnScreen(loc)
        val below = screenH - (loc[1] + overlay.addButton.height) - activity.dpi(24)
        val height = maxOf(minOf(below, screenH * 85 / 100), activity.dpi(240))
        val popup = PopupWindow(scroll, ViewGroup.LayoutParams.WRAP_CONTENT, height, true)
        popup.setOnDismissListener { if (addMenu === popup) addMenu = null }
        popup.elevation = activity.dp(8f)
        addMenu = popup
        try {
            popup.showAsDropDown(overlay.addButton, 0, activity.dpi(8))
        } catch (e: RuntimeException) {
            Log.w("SongHome", "add menu failed", e)
            addMenu = null
        }
    }

    private fun addMenuContent(): ViewGroup? =
        ((addMenu?.contentView as? ScrollView)?.getChildAt(0)) as? ViewGroup

    /** The "+ Add card" popup row for [type], while the popup is open. */
    fun addMenuItem(type: CardType): View? {
        val content = addMenuContent() ?: return null
        return (0 until content.childCount).map { content.getChildAt(it) }.firstOrNull { it.tag == type }
    }

    /** Group headers and row labels of the open "+ Add card" popup, top to bottom (tests). */
    fun addMenuRowsForTest(): List<String> {
        val content = addMenuContent() ?: return emptyList()
        return (0 until content.childCount).mapNotNull { (content.getChildAt(it) as? TextView)?.text?.toString() }
    }

    private fun addCard(type: CardType) {
        dismissMenu()
        val l = layout ?: return
        if (type == CardType.WIDGET) return addWidget(l)
        if (type == CardType.PHOTOS && layouts.sumOf { p -> p.cards.count { it.type == CardType.PHOTOS } } >= MAX_PHOTO_FRAMES) {
            Toast.makeText(activity, PHOTO_LIMIT, Toast.LENGTH_SHORT).show()
            return
        }
        val added = LayoutEngine.add(l, type, spec, UUID.randomUUID().toString())
        if (added == null) Toast.makeText(activity, NO_SPACE, Toast.LENGTH_SHORT).show() else commit(added)
    }

    // ---- widgets ----------------------------------------------------------------------------------
    // Pick -> allocate + bind (off main) -> [bind dialog -> Android's allow screen] -> [widget set-up] -> card.
    // The id lives in WidgetAdds.pending until the card is committed and is deleted on every failure, cancel,
    // rotation or edit-mode exit before that.

    /** Count and space are checked before anything is allocated. */
    private fun addWidget(l: HomeLayout) {
        if ((activity as? app.songhome.launcher.HomeActivity)?.safeMode == true) {
            Toast.makeText(activity, Widgets.WIDGETS_PAUSED, Toast.LENGTH_SHORT).show()
            return
        }
        if (layouts.sumOf { p -> p.cards.count { it.type == CardType.WIDGET } } >= Widgets.MAX_WIDGETS) {
            Toast.makeText(activity, Widgets.MAX_WIDGETS_MSG, Toast.LENGTH_SHORT).show()
            return
        }
        if (LayoutEngine.add(l, CardType.WIDGET, spec, UUID.randomUUID().toString()) == null) {
            Toast.makeText(activity, NO_SPACE, Toast.LENGTH_SHORT).show()
            return
        }
        if (pickerOpen) return
        val intent = Intent(activity, WidgetPickerActivity::class.java)
            .putExtra(WidgetPickerActivity.EXTRA_ORIENTATION, orientation.name)
        try {
            activity.startActivityForResult(intent, REQ_WIDGET_PICK)
            pickerOpen = true
        } catch (e: ActivityNotFoundException) {
            Log.w("SongHome", "widget picker missing", e)
        }
    }

    private fun onWidgetPicked(resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) return
        val cn = data.getStringExtra(WidgetPickerActivity.EXTRA_PROVIDER)?.let { ComponentName.unflattenFromString(it) } ?: return
        val from = data.getStringExtra(WidgetPickerActivity.EXTRA_ORIENTATION)
            ?.let { runCatching { Orientation.valueOf(it) }.getOrNull() } ?: return
        if (from != orientation) {
            Toast.makeText(activity, ROTATED, Toast.LENGTH_SHORT).show()
            return
        }
        val hasConfigure = data.getBooleanExtra(WidgetPickerActivity.EXTRA_HAS_CONFIGURE, false)
        val backend = widgets()
        WidgetAdds.cancel(backend) // an older add that never came back
        WidgetAdds.allocating = true
        Background.run(onError = {
            WidgetAdds.allocating = false
            if (!activity.isDestroyed) Toast.makeText(activity, Widgets.WIDGET_FAILED, Toast.LENGTH_SHORT).show()
        }) {
            var id = 0
            val ok = try {
                id = backend.allocate()
                backend.bindIfAllowed(id, cn)
            } catch (t: Throwable) {
                if (id != 0) backend.delete(id)
                throw t
            }
            Background.post {
                WidgetAdds.pending = WidgetAdds.Pending(id, cn, from, hasConfigure)
                WidgetAdds.allocating = false
                if (activity.isFinishing || activity.isDestroyed || layout == null || !editing) {
                    WidgetAdds.cancel(backend)
                } else if (ok) {
                    afterBind()
                } else {
                    showBindDialog()
                }
            }
        }
    }

    /** The add in progress, if it belongs to this orientation; otherwise it is cancelled with the rotation toast. */
    private fun pendingHere(): WidgetAdds.Pending? {
        val p = WidgetAdds.pending ?: return null
        if (p.orientation != orientation) {
            WidgetAdds.cancel(widgets())
            Toast.makeText(activity, ROTATED, Toast.LENGTH_SHORT).show()
            return null
        }
        return p
    }

    private fun showBindDialog() {
        val p = WidgetAdds.pending ?: return
        dismissBindDialog()
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dpi(24), activity.dpi(16), activity.dpi(24), 0)
            addView(TextView(activity).apply {
                text = activity.getString(Widgets.BIND_HINT)
                setTextColor(Palette.textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            })
            addView(TextView(activity).apply {
                text = Widgets.ADB_GRANT_BIND
                setTextColor(Palette.textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                typeface = android.graphics.Typeface.MONOSPACE
                setTextIsSelectable(true)
                setPadding(0, activity.dpi(12), 0, 0)
            })
        }
        val dialog = try {
            android.app.AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(Widgets.BIND_TITLE)
                .setView(body)
                .setPositiveButton(R.string.widget_ask_android, null)
                .setNeutralButton(R.string.btn_copy, null)
                .setNegativeButton(R.string.btn_cancel, null)
                .create()
        } catch (e: RuntimeException) {
            Log.w("SongHome", "bind dialog failed", e)
            WidgetAdds.cancel(widgets())
            return
        }
        dialog.setOnShowListener {
            for (which in intArrayOf(android.app.AlertDialog.BUTTON_POSITIVE, android.app.AlertDialog.BUTTON_NEUTRAL, android.app.AlertDialog.BUTTON_NEGATIVE)) {
                dialog.getButton(which)?.apply {
                    isAllCaps = false
                    minHeight = activity.dpi(64)
                    minWidth = activity.dpi(120)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                }
            }
        }
        // Dismissed any way but "Ask Android" (Cancel, outside tap, Back, edit exit, stop): the add is cancelled.
        dialog.setOnDismissListener {
            if (bindDialog === dialog) {
                bindDialog = null
                WidgetAdds.cancel(widgets())
            }
        }
        bindDialog = dialog
        try {
            dialog.show()
        } catch (e: RuntimeException) {
            bindDialog = null
            WidgetAdds.cancel(widgets())
            return
        }
        // Replaced after show() so these buttons don't close the dialog by themselves.
        dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { CopyText.copy(activity, Widgets.ADB_GRANT_BIND) }
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.setOnClickListener { askAndroid(dialog, p) }
        dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener { dialog.dismiss() }
    }

    private fun askAndroid(dialog: android.app.AlertDialog, p: WidgetAdds.Pending) {
        if (WidgetAdds.pending != p) return dialog.dismiss()
        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, p.id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.provider)
        try {
            activity.startActivityForResult(intent, REQ_WIDGET_BIND)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(activity, Widgets.WIDGET_FAILED, Toast.LENGTH_SHORT).show()
            return // the dialog stays: Copy still works
        } catch (e: SecurityException) {
            Toast.makeText(activity, Widgets.WIDGET_FAILED, Toast.LENGTH_SHORT).show()
            return
        }
        pickerOpen = true
        bindDialog = null // closing it now must not cancel the add
        try { dialog.dismiss() } catch (e: RuntimeException) { /* window already gone */ }
    }

    /** The widget bind dialog while it is showing (tests). */
    fun bindDialogOrNull(): android.app.AlertDialog? = bindDialog

    private fun dismissBindDialog() {
        val d = bindDialog ?: return
        try {
            d.dismiss() // its listener cancels the add
        } catch (e: RuntimeException) {
            bindDialog = null
            WidgetAdds.cancel(widgets())
        }
        if (bindDialog === d) {
            bindDialog = null
            WidgetAdds.cancel(widgets())
        }
    }

    /** The id is bound: run the widget's set-up screen if it has one, else add the card. */
    private fun afterBind() {
        val p = pendingHere() ?: return
        if (!p.hasConfigure) return finishAdd()
        if (widgets().startConfigure(activity, p.id, REQ_WIDGET_CONFIGURE)) {
            pickerOpen = true
        } else {
            WidgetAdds.cancel(widgets())
            Toast.makeText(activity, Widgets.WIDGET_FAILED, Toast.LENGTH_SHORT).show()
        }
    }

    private fun finishAdd() {
        val p = pendingHere() ?: return
        val l = layout ?: return WidgetAdds.cancel(widgets())
        val added = LayoutEngine.add(l, CardType.WIDGET, spec, UUID.randomUUID().toString())
        if (added == null) {
            WidgetAdds.cancel(widgets())
            Toast.makeText(activity, NO_SPACE, Toast.LENGTH_SHORT).show()
            return
        }
        val card = added.cards.last().copy(widgetId = p.id, provider = p.provider.flattenToString())
        // Committed (and recorded in LayoutSaves) before the pending add is cleared: see WidgetAdds.
        commit(added.copy(cards = added.cards.dropLast(1) + card))
        WidgetAdds.pending = null
    }

    private fun onWidgetResult(requestCode: Int, resultCode: Int, data: Intent?) {
        when (requestCode) {
            REQ_WIDGET_PICK -> onWidgetPicked(resultCode, data)
            REQ_WIDGET_BIND -> if (resultCode == Activity.RESULT_OK) afterBind() else {
                pendingHere() ?: return
                WidgetAdds.cancel(widgets())
            }
            REQ_WIDGET_CONFIGURE -> if (resultCode == Activity.RESULT_OK) finishAdd() else {
                pendingHere() ?: return
                WidgetAdds.cancel(widgets())
                Toast.makeText(activity, Widgets.WIDGET_FAILED, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ---- pages ------------------------------------------------------------------------------------

    /** The page showing [cardId] (the current page if no page has it). */
    private fun pageOf(cardId: String?): Int =
        layouts.indexOfFirst { l -> l.cards.any { it.id == cardId } }.takeIf { it >= 0 } ?: currentPage

    private fun canAddPage() = manifestOk && layouts.isNotEmpty() && layouts.size < PageStore.MAX_PAGES

    /** The pager changed page (swipe, dot, menu, HOME): repoint the overlay and drop gestures of the page left. */
    private fun pageChanged() {
        cancelLongPress()
        cancelGesture()
        dismissMenu()
        dismissLayoutsMenu()
        dismissPagesMenu()
        overlay.grid = grid
        if (editing) decorate()
        onPagesChanged?.invoke()
    }

    /** Shows page [i] (0-based); cancels any drag or resize and closes menus. No slide in edit mode. */
    fun goToPage(i: Int) {
        cancelLongPress()
        cancelGesture()
        dismissMenu()
        dismissLayoutsMenu()
        dismissPagesMenu()
        pager.goTo(i.coerceIn(0, (layouts.size - 1).coerceAtLeast(0)), !editing)
    }

    /** Appends an empty page and shows it. The page file is queued before the manifest that lists it. */
    fun addPage(): Boolean {
        if (!canAddPage()) return false
        cancelGesture()
        var id = PageStore.newId()
        while (id in ids) id = PageStore.newId()
        val empty = HomeLayout(emptyList(), emptyList())
        ids.add(id)
        layouts.add(empty)
        LayoutSaves.save(activity, orientation, empty, id)
        LayoutSaves.saveManifest(activity, orientation, pageIds)
        pager.setPageCount(ids.size, ::newGrid)
        pager.grids.last().bind(empty, factory)
        goToPage(ids.size - 1)
        onPagesChanged?.invoke()
        return true
    }

    /**
     * Deletes the current page (never page 1): manifest without it, then its file, then its widget ids, in that
     * order on the save thread. Callers confirm first.
     */
    fun removeCurrentPage() {
        val i = currentPage
        if (i <= 0 || i >= layouts.size) return
        cancelGesture()
        val id = ids[i]
        val widgetIds = layouts[i].cards.filter { it.type == CardType.WIDGET && it.widgetId != 0 }.map { it.widgetId }
        ids.removeAt(i)
        layouts.removeAt(i)
        LayoutSaves.saveManifest(activity, orientation, pageIds)
        LayoutSaves.deletePage(activity, orientation, id, widgetIds)
        pager.removePage(i)
        overlay.grid = grid
        if (editing) decorate()
        onPagesChanged?.invoke()
    }

    private fun showPagesMenu() {
        if (pagesMenu != null) return
        dismissMenu()
        dismissLayoutsMenu()
        val content = LinearLayout(activity).apply {
            this.orientation = LinearLayout.VERTICAL
            background = roundRect(Palette.placeholder, activity.dp(16f))
            setPadding(0, activity.dpi(8), 0, activity.dpi(8))
        }
        fun row(label: String, enabled: Boolean = true, onClick: () -> Unit) {
            content.addView(TextView(activity).apply {
                text = label
                setTextColor(Palette.textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(activity.dpi(32), 0, activity.dpi(32), 0)
                background = ripple(0f)
                isEnabled = enabled
                alpha = if (enabled) 1f else 0.4f
                setOnClickListener { if (isEnabled) onClick() }
            }, LinearLayout.LayoutParams(activity.dpi(260), activity.dpi(72)))
        }
        for (i in layouts.indices) {
            row(app.songhome.launcher.util.Lang.digits(activity, activity.getString(R.string.page_n, i + 1)) + if (i == currentPage) " ✓" else "") { goToPage(i) }
        }
        row(activity.getString(R.string.page_add), enabled = canAddPage()) { addPage() }
        if (currentPage > 0) row(activity.getString(R.string.page_remove)) { confirmRemovePage() }
        val popup = PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        popup.setOnDismissListener { if (pagesMenu === popup) pagesMenu = null }
        popup.elevation = activity.dp(8f)
        pagesMenu = popup
        try {
            popup.showAsDropDown(overlay.pagesButton, 0, activity.dpi(8))
        } catch (e: RuntimeException) {
            Log.w("SongHome", "pages menu failed", e)
            pagesMenu = null
        }
    }

    /** The "Pages" popup row with exactly [label], while the popup is open. */
    fun pagesMenuItem(label: String): View? {
        val content = pagesMenu?.contentView as? ViewGroup ?: return null
        return (0 until content.childCount).map { content.getChildAt(it) }
            .firstOrNull { (it as? TextView)?.text?.toString() == label }
    }

    private fun confirmRemovePage() {
        dismissPagesMenu()
        val cards = layout?.cards?.size ?: 0
        showConfirm(app.songhome.launcher.util.Lang.digits(activity, activity.getString(R.string.page_remove_confirm, cards)), activity.getString(R.string.btn_remove)) { removeCurrentPage() }
    }

    private fun dismissPagesMenu() {
        val m = pagesMenu ?: return
        pagesMenu = null
        try { m.dismiss() } catch (e: RuntimeException) { /* window already gone */ }
    }

    // ---- layouts ----------------------------------------------------------------------------------

    private fun showLayoutsMenu() {
        if (layoutsMenu != null) return
        dismissMenu()
        dismissPagesMenu()
        val content = LinearLayout(activity).apply {
            this.orientation = LinearLayout.VERTICAL
            background = roundRect(Palette.placeholder, activity.dp(16f))
            setPadding(0, activity.dpi(8), 0, activity.dpi(8))
        }
        for ((preset, label) in LAYOUT_ITEMS) {
            content.addView(TextView(activity).apply {
                text = activity.getString(label)
                tag = preset
                setTextColor(Palette.textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(activity.dpi(32), 0, activity.dpi(32), 0)
                background = ripple(0f)
                setOnClickListener { confirmPreset(preset) }
            }, LinearLayout.LayoutParams(activity.dpi(260), activity.dpi(72)))
        }
        val popup = PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        popup.setOnDismissListener { if (layoutsMenu === popup) layoutsMenu = null }
        popup.elevation = activity.dp(8f)
        layoutsMenu = popup
        try {
            popup.showAsDropDown(overlay.layoutsButton, 0, activity.dpi(8))
        } catch (e: RuntimeException) {
            Log.w("SongHome", "layouts menu failed", e)
            layoutsMenu = null
        }
    }

    /** The "Layouts" popup row for [p], while the popup is open. */
    fun layoutsMenuItem(p: LayoutPreset): View? {
        val content = layoutsMenu?.contentView as? ViewGroup ?: return null
        return (0 until content.childCount).map { content.getChildAt(it) }.firstOrNull { it.tag == p }
    }

    private fun confirmPreset(p: LayoutPreset) {
        dismissLayoutsMenu()
        showConfirm(activity.getString(R.string.edit_replace_layout), activity.getString(R.string.btn_replace)) { applyPreset(p) }
    }

    /** A two-button confirmation with car-sized buttons; replaces any open one. */
    private fun showConfirm(title: String, yes: String, onYes: () -> Unit) {
        dismissConfirm()
        val dialog = try {
            android.app.AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(title)
                .setPositiveButton(yes) { _, _ -> onYes() }
                .setNegativeButton(R.string.btn_cancel, null)
                .create()
        } catch (e: RuntimeException) {
            Log.w("SongHome", "confirm dialog failed", e)
            return
        }
        dialog.setOnShowListener {
            for (which in intArrayOf(android.app.AlertDialog.BUTTON_POSITIVE, android.app.AlertDialog.BUTTON_NEGATIVE)) {
                dialog.getButton(which)?.apply {
                    isAllCaps = false
                    minHeight = activity.dpi(64)
                    minWidth = activity.dpi(120)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                }
            }
        }
        dialog.setOnDismissListener { if (confirmDialog === dialog) confirmDialog = null }
        confirmDialog = dialog
        try { dialog.show() } catch (e: RuntimeException) { confirmDialog = null }
    }

    /** Asks "Remove this card?" and, on Remove, deletes card [id] (and gives back its widget id). Works outside edit mode. */
    fun removeCardWithConfirm(id: String) {
        if (pageOf(id) !in layouts.indices || layouts[pageOf(id)].cards.none { it.id == id }) return
        showConfirm(activity.getString(R.string.quick_remove_confirm), activity.getString(R.string.btn_remove)) {
            val at = pageOf(id)
            val l = layouts.getOrNull(at) ?: return@showConfirm
            if (l.cards.any { it.id == id }) commitAt(at, LayoutEngine.remove(l, id))
        }
    }

    /** The open confirmation dialog, if any (tests). */
    fun confirmDialogOrNull(): android.app.AlertDialog? = confirmDialog

    /** Replaces this orientation's cards with [p]; the user's current dock stays. */
    fun applyPreset(p: LayoutPreset) {
        val l = layout ?: return
        commit(l.copy(cards = DefaultLayouts.preset(p, orientation).cards))
    }

    private fun dismissLayoutsMenu() {
        val m = layoutsMenu ?: return
        layoutsMenu = null
        try { m.dismiss() } catch (e: RuntimeException) { /* window already gone */ }
    }

    private fun dismissQuick() {
        val m = quickMenu ?: return
        quickMenu = null
        try { m.dismiss() } catch (e: RuntimeException) { /* window already gone */ }
    }

    private fun showQuick(card: Card, x: Float, y: Float) {
        dismissQuick()
        val actions = object : QuickOptions.Actions {
            override fun edit() = enter()
            override fun style(card: Card) = openStyle(card)
            override fun editApps(card: Card) = openEditor(card)
            override fun remove(card: Card) = removeCardWithConfirm(card.id)
        }
        try {
            val popup = QuickOptions.show(grid, card, actions, x.toInt(), y.toInt())
            popup.setOnDismissListener { if (quickMenu === popup) quickMenu = null }
            quickMenu = popup
            grid.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        } catch (e: RuntimeException) {
            Log.w("SongHome", "quick options failed", e)
            quickMenu = null
            enter()
        }
    }

    private fun dismissConfirm() {
        val d = confirmDialog ?: return
        confirmDialog = null
        try { d.dismiss() } catch (e: RuntimeException) { /* window already gone */ }
    }

    private fun dismissMenu() {
        val m = addMenu ?: return
        addMenu = null
        try { m.dismiss() } catch (e: RuntimeException) { /* window already gone */ }
    }

    // ---- app picker -------------------------------------------------------------------------------

    private fun openPicker(request: Int, cardId: String?, selected: List<String>, multi: Boolean, music: Boolean = false) {
        if (pickerOpen) return
        val intent = Intent(activity, AppPickerActivity::class.java)
            .putExtra(AppPickerActivity.EXTRA_MULTI, multi)
            .apply { if (music) putExtra(AppPickerActivity.EXTRA_GROUP_MUSIC, true).putExtra(AppPickerActivity.EXTRA_LIMIT, SourcesCardView.MAX) }
            .putStringArrayListExtra(AppPickerActivity.EXTRA_SELECTED, ArrayList(selected))
            .putExtra(AppPickerActivity.EXTRA_CARD_ID, cardId)
            .putExtra(AppPickerActivity.EXTRA_ORIENTATION, orientation.name)
        try {
            activity.startActivityForResult(intent, request)
            pickerOpen = true
        } catch (e: ActivityNotFoundException) {
            Log.w("SongHome", "app picker missing", e)
        }
    }

    private fun openPlaces(card: Card) {
        if (pickerOpen) return
        val intent = Intent(activity, PlacesEditActivity::class.java)
            .putExtra(PlacesEditActivity.EXTRA_PLACES, Json.encodeToString(PLACES_SER, card.places))
            .putExtra(PlacesEditActivity.EXTRA_CARD_ID, card.id)
            .putExtra(PlacesEditActivity.EXTRA_ORIENTATION, orientation.name)
        try {
            activity.startActivityForResult(intent, REQ_PLACES)
            pickerOpen = true
        } catch (e: ActivityNotFoundException) {
            Log.w("SongHome", "places editor missing", e)
        }
    }

    private fun openContacts(card: Card) {
        if (pickerOpen) return
        val intent = Intent(activity, ContactsEditActivity::class.java)
            .putExtra(ContactsEditActivity.EXTRA_CONTACTS, Json.encodeToString(CONTACTS_SER, card.contacts))
            .putExtra(ContactsEditActivity.EXTRA_CARD_ID, card.id)
            .putExtra(ContactsEditActivity.EXTRA_ORIENTATION, orientation.name)
        try {
            activity.startActivityForResult(intent, REQ_CONTACTS)
            pickerOpen = true
        } catch (e: ActivityNotFoundException) {
            Log.w("SongHome", "people editor missing", e)
        }
    }

    private fun onContactsResult(resultCode: Int, data: Intent?, requestCode: Int) {
        if (resultCode != Activity.RESULT_OK || data == null) return
        val contacts = try {
            Json { ignoreUnknownKeys = true }.decodeFromString(CONTACTS_SER, data.getStringExtra(ContactsEditActivity.EXTRA_CONTACTS) ?: return)
        } catch (e: Exception) {
            Log.w("SongHome", "bad contacts result", e)
            return
        }
        val from = data.getStringExtra(ContactsEditActivity.EXTRA_ORIENTATION)
            ?.let { runCatching { Orientation.valueOf(it) }.getOrNull() } ?: return
        val cardId = data.getStringExtra(ContactsEditActivity.EXTRA_CARD_ID)
        if (from != orientation) {
            Toast.makeText(activity, ROTATED, Toast.LENGTH_SHORT).show()
            return
        }
        if (layout == null) {
            pendingResult = Triple(requestCode, resultCode, data)
            return
        }
        val clean = ContactsEditActivity.clean(contacts)
        val at = pageOf(cardId)
        val l = layouts[at]
        if (l.cards.none { it.id == cardId && it.type == CardType.CONTACTS }) return
        commitAt(at, l.copy(cards = l.cards.map {
            if (it.id == cardId && it.type == CardType.CONTACTS) it.copy(contacts = clean) else it
        }))
    }

    private fun openPhotos(card: Card) {
        if (pickerOpen) return
        val intent = Intent(activity, PhotoFrameEditActivity::class.java)
            .putExtra(PhotoFrameEditActivity.EXTRA_FRAME, card.frame)
            .putExtra(PhotoFrameEditActivity.EXTRA_SECONDS, card.frameSeconds())
            .putExtra(PhotoFrameEditActivity.EXTRA_CARD_ID, card.id)
            .putExtra(PhotoFrameEditActivity.EXTRA_ORIENTATION, orientation.name)
        try {
            activity.startActivityForResult(intent, REQ_PHOTOS)
            pickerOpen = true
        } catch (e: ActivityNotFoundException) {
            Log.w("SongHome", "photo frame editor missing", e)
        }
    }

    private fun onPhotosResult(resultCode: Int, data: Intent?, requestCode: Int) {
        if (resultCode != Activity.RESULT_OK || data == null) return
        val from = data.getStringExtra(PhotoFrameEditActivity.EXTRA_ORIENTATION)
            ?.let { runCatching { Orientation.valueOf(it) }.getOrNull() } ?: return
        val cardId = data.getStringExtra(PhotoFrameEditActivity.EXTRA_CARD_ID)
        if (from != orientation) {
            Toast.makeText(activity, ROTATED, Toast.LENGTH_SHORT).show()
            return
        }
        if (layout == null) {
            pendingResult = Triple(requestCode, resultCode, data)
            return
        }
        val frame = (data.getStringExtra(PhotoFrameEditActivity.EXTRA_FRAME) ?: "").takeIf { Card.FRAME_NAME.matches(it) } ?: ""
        val secs = data.getIntExtra(PhotoFrameEditActivity.EXTRA_SECONDS, 0).let { if (it in Card.FRAME_SECONDS) it else 60 }
        val at = pageOf(cardId)
        val l = layouts[at]
        if (l.cards.none { it.id == cardId && it.type == CardType.PHOTOS }) return
        commitAt(at, l.copy(cards = l.cards.map {
            if (it.id == cardId && it.type == CardType.PHOTOS) it.copy(frame = frame, seconds = secs) else it
        }))
    }

    private fun openNote(card: Card) {
        if (pickerOpen) return
        val intent = Intent(activity, NoteEditActivity::class.java)
            .putExtra(NoteEditActivity.EXTRA_TEXT, card.text)
            .putExtra(NoteEditActivity.EXTRA_CARD_ID, card.id)
            .putExtra(NoteEditActivity.EXTRA_ORIENTATION, orientation.name)
        try {
            activity.startActivityForResult(intent, REQ_NOTE)
            pickerOpen = true
        } catch (e: ActivityNotFoundException) {
            Log.w("SongHome", "note editor missing", e)
        }
    }

    private fun onNoteResult(resultCode: Int, data: Intent?, requestCode: Int) {
        if (resultCode != Activity.RESULT_OK || data == null) return
        val text = (data.getStringExtra(NoteEditActivity.EXTRA_TEXT) ?: return).take(Card.MAX_TEXT)
        val from = data.getStringExtra(NoteEditActivity.EXTRA_ORIENTATION)
            ?.let { runCatching { Orientation.valueOf(it) }.getOrNull() } ?: return
        val cardId = data.getStringExtra(NoteEditActivity.EXTRA_CARD_ID)
        if (from != orientation) {
            Toast.makeText(activity, ROTATED, Toast.LENGTH_SHORT).show()
            return
        }
        if (layout == null) {
            pendingResult = Triple(requestCode, resultCode, data)
            return
        }
        val at = pageOf(cardId)
        val l = layouts[at]
        if (l.cards.none { it.id == cardId && it.type == CardType.NOTE }) return
        commitAt(at, l.copy(cards = l.cards.map {
            if (it.id == cardId && it.type == CardType.NOTE) it.copy(text = text) else it
        }))
    }

    private fun openStyle(card: Card) {
        if (pickerOpen) return
        val intent = Intent(activity, CardStyleActivity::class.java)
            .putExtra(CardStyleActivity.EXTRA_CARD, Json.encodeToString(Card.serializer(), card))
            .putExtra(CardStyleActivity.EXTRA_CARD_ID, card.id)
            .putExtra(CardStyleActivity.EXTRA_ORIENTATION, orientation.name)
        try {
            activity.startActivityForResult(intent, REQ_CARD_STYLE)
            pickerOpen = true
        } catch (e: ActivityNotFoundException) {
            Log.w("SongHome", "card style screen missing", e)
        }
    }

    private fun onStyleResult(resultCode: Int, data: Intent?, requestCode: Int) {
        if (resultCode != Activity.RESULT_OK || data == null) return
        val r = try {
            Json { ignoreUnknownKeys = true }.decodeFromString(Card.serializer(), data.getStringExtra(CardStyleActivity.EXTRA_CARD) ?: return)
        } catch (e: Exception) {
            Log.w("SongHome", "bad card style result", e)
            return
        }
        val from = data.getStringExtra(CardStyleActivity.EXTRA_ORIENTATION)
            ?.let { runCatching { Orientation.valueOf(it) }.getOrNull() } ?: return
        if (from != orientation) {
            Toast.makeText(activity, ROTATED, Toast.LENGTH_SHORT).show()
            return
        }
        if (layout == null) {
            pendingResult = Triple(requestCode, resultCode, data)
            return
        }
        val at = pageOf(r.id)
        val l = layouts[at]
        if (l.cards.none { it.id == r.id && it.type == r.type }) return
        commitAt(at, l.copy(cards = l.cards.map {
            if (it.id == r.id && it.type == r.type) it.copy(color = r.color, transparency = r.transparency.coerceIn(-1, 90), face = r.face, zone2 = r.zone2) else it
        }))
    }

    private fun onPlacesResult(resultCode: Int, data: Intent?, requestCode: Int) {
        if (resultCode != Activity.RESULT_OK || data == null) return
        val places = try {
            Json.decodeFromString(PLACES_SER, data.getStringExtra(PlacesEditActivity.EXTRA_PLACES) ?: return)
        } catch (e: Exception) {
            Log.w("SongHome", "bad places result", e)
            return
        }
        val from = data.getStringExtra(PlacesEditActivity.EXTRA_ORIENTATION)
            ?.let { runCatching { Orientation.valueOf(it) }.getOrNull() } ?: return
        val cardId = data.getStringExtra(PlacesEditActivity.EXTRA_CARD_ID)
        if (from != orientation) {
            Toast.makeText(activity, ROTATED, Toast.LENGTH_SHORT).show()
            return
        }
        if (layout == null) {
            pendingResult = Triple(requestCode, resultCode, data)
            return
        }
        val at = pageOf(cardId)
        val l = layouts[at]
        commitAt(at, l.copy(cards = l.cards.map {
            if (it.id == cardId && it.type == CardType.PLACES) it.copy(places = places.take(Place.MAX)) else it
        }))
    }

    /** Returns true if the result was the picker's. */
    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode == REQ_WIDGET_PICK || requestCode == REQ_WIDGET_BIND || requestCode == REQ_WIDGET_CONFIGURE) {
            pickerOpen = false
            if (layout == null) {
                pendingResult = Triple(requestCode, resultCode, data)
                return true
            }
            onWidgetResult(requestCode, resultCode, data)
            return true
        }
        if (requestCode == REQ_CARD_STYLE) {
            pickerOpen = false
            onStyleResult(resultCode, data, requestCode)
            return true
        }
        if (requestCode == REQ_PLACES) {
            pickerOpen = false
            onPlacesResult(resultCode, data, requestCode)
            return true
        }
        if (requestCode == REQ_NOTE) {
            pickerOpen = false
            onNoteResult(resultCode, data, requestCode)
            return true
        }
        if (requestCode == REQ_PHOTOS) {
            pickerOpen = false
            onPhotosResult(resultCode, data, requestCode)
            return true
        }
        if (requestCode == REQ_CONTACTS) {
            pickerOpen = false
            onContactsResult(resultCode, data, requestCode)
            return true
        }
        if (requestCode != REQ_SHORTCUTS && requestCode != REQ_DOCK) return false
        pickerOpen = false
        if (resultCode != Activity.RESULT_OK || data == null) return true
        val picked = data.getStringArrayListExtra(AppPickerActivity.EXTRA_SELECTED) ?: return true
        val from = data.getStringExtra(AppPickerActivity.EXTRA_ORIENTATION)
            ?.let { runCatching { Orientation.valueOf(it) }.getOrNull() } ?: return true
        val cardId = data.getStringExtra(AppPickerActivity.EXTRA_CARD_ID)
        if (from != orientation) {
            // Rotated while picking: never mix a choice made for one orientation into the other.
            Toast.makeText(activity, ROTATED, Toast.LENGTH_SHORT).show()
            return true
        }
        val l = layout ?: run {
            pendingResult = Triple(requestCode, resultCode, data)
            return true
        }
        if (requestCode == REQ_SHORTCUTS) {
            val at = pageOf(cardId)
            val cur = layouts[at]
            commitAt(at, cur.copy(cards = cur.cards.map {
                when {
                    it.id != cardId -> it
                    it.type == CardType.SHORTCUTS -> it.copy(apps = picked)
                    it.type == CardType.SOURCES -> it.copy(apps = picked.take(SourcesCardView.MAX))
                    else -> it
                }
            }))
            return true
        }
        val app = picked.firstOrNull() ?: return true
        if (dock.apps.any { it.component == normalize(app) } || dockBase(layouts[0]).any { normalize(it) == normalize(app) }) {
            Toast.makeText(activity, ALREADY_IN_DOCK, Toast.LENGTH_SHORT).show()
            return true
        }
        val first = layouts[0]
        commitAt(0, first.copy(dock = dockBase(first) + app))
        return true
    }

    // ---- long-press -------------------------------------------------------------------------------

    /** Fires [enter] after [LONG_PRESS_MS] without moving; then swallows the rest of that gesture. */
    private inner class LongPress(private val cardAt: (Float, Float) -> Card?) : (MotionEvent) -> Boolean {
        private var x = 0f
        private var y = 0f
        private var fired = false
        private val fire = Runnable {
            if (!editing && layout != null) {
                fired = true
                if (isLocked()) { toastLocked(); return@Runnable }
                val card = if (quickOptionsEnabled()) cardAt(x, y) else null
                if (card != null) showQuick(card, x, y) else enter()
            }
        }

        /** Drops a pending long-press (the gesture's remaining events still pass through). */
        fun cancel() = main.removeCallbacks(fire)

        override fun invoke(ev: MotionEvent): Boolean {
            val wasFired = fired
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    fired = false
                    main.removeCallbacks(fire)
                    if (!editing) {
                        x = ev.x
                        y = ev.y
                        main.postDelayed(fire, LONG_PRESS_MS)
                    }
                    return false
                }
                MotionEvent.ACTION_MOVE ->
                    if (abs(ev.x - x) > slop || abs(ev.y - y) > slop) main.removeCallbacks(fire)
                MotionEvent.ACTION_POINTER_DOWN -> main.removeCallbacks(fire)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(fire)
                    fired = false
                }
            }
            return wasFired
        }
    }

    // ---- drag to move -----------------------------------------------------------------------------

    private class Drag(val id: String, val view: View, val pointer: Int, val startX: Float, val startY: Float, val from: Rect)

    private var drag: Drag? = null

    private fun onOverlayTouch(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (drag != null || resize != null) return
                val l = layout ?: return
                val card = l.cards.lastOrNull { grid.cardRect(it).contains(ev.x.toInt(), ev.y.toInt()) } ?: return
                val view = grid.viewFor(card.id) ?: return
                view.animate().cancel()
                overlay.decorViews(card.id).forEach { it.animate().cancel() }
                view.translationZ = lift
                drag = Drag(card.id, view, ev.getPointerId(0), ev.x - view.translationX, ev.y - view.translationY, grid.cardRect(card))
            }
            MotionEvent.ACTION_MOVE -> {
                val d = drag ?: return
                val i = ev.findPointerIndex(d.pointer)
                if (i < 0) return
                val dx = ev.getX(i) - d.startX
                val dy = ev.getY(i) - d.startY
                d.view.translationX = dx
                d.view.translationY = dy
                overlay.translate(d.id, dx, dy)
                overlay.preview = target(d, dx, dy)?.let { grid.cardRect(it) }
            }
            MotionEvent.ACTION_UP -> {
                val d = drag ?: return
                val i = ev.findPointerIndex(d.pointer)
                if (i < 0) return cancelGesture()
                drag = null
                overlay.preview = null
                finishDrag(d, ev.getX(i) - d.startX, ev.getY(i) - d.startY)
            }
            // The dragging finger lifted while another stays down: treat as cancelled.
            MotionEvent.ACTION_POINTER_UP ->
                if (drag?.pointer == ev.getPointerId(ev.actionIndex)) cancelGesture()
            MotionEvent.ACTION_CANCEL -> cancelGesture()
        }
    }

    /** The card as it would land for a drag of ([dx], [dy]), or null if it would not move. */
    private fun target(d: Drag, dx: Float, dy: Float): Card? {
        val l = layout ?: return null
        val cell = grid.nearestCell(d.from.left + dx, d.from.top + dy)
        val moved = LayoutEngine.move(l, d.id, cell.x, cell.y, spec)
        return if (moved === l) null else moved.cards.firstOrNull { it.id == d.id }
    }

    private fun finishDrag(d: Drag, dx: Float, dy: Float) {
        val l = layout ?: return settle(d.id, d.view)
        val landed = target(d, dx, dy)
        d.view.translationZ = 0f
        if (landed == null) return settle(d.id, d.view)
        val cell = grid.nearestCell(d.from.left + dx, d.from.top + dy)
        commit(LayoutEngine.move(l, d.id, cell.x, cell.y, spec))
        // Glide from where the finger left it into the new cell.
        val to = grid.cardRect(landed)
        val view = grid.viewFor(d.id) ?: return
        val fx = d.from.left + dx - to.left
        val fy = d.from.top + dy - to.top
        view.translationX = fx
        view.translationY = fy
        overlay.translate(d.id, fx, fy)
        settle(d.id, view)
    }

    /** Animates the card (and its decorations) back to zero translation in 150 ms. */
    private fun settle(id: String, view: View) {
        view.translationZ = 0f
        for (v in overlay.decorViews(id) + view) {
            v.animate().translationX(0f).translationY(0f).setDuration(SNAP_MS).start()
        }
    }

    // ---- resize -----------------------------------------------------------------------------------

    private class Resize(val id: String, val handle: View, val pointer: Int, val startX: Float, val startY: Float, val from: Rect)

    private var resize: Resize? = null

    /** Handle touches, converted to overlay coordinates (the handle itself moves with the finger). */
    private fun onHandleTouch(id: String, v: View, ev: MotionEvent) {
        fun ox(i: Int) = ev.getX(i) + v.left + v.translationX
        fun oy(i: Int) = ev.getY(i) + v.top + v.translationY
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (drag != null || resize != null) return
                val card = layout?.cards?.firstOrNull { it.id == id } ?: return
                v.animate().cancel()
                resize = Resize(id, v, ev.getPointerId(0), ox(0), oy(0), grid.cardRect(card))
            }
            MotionEvent.ACTION_MOVE -> {
                val r = resize ?: return
                if (r.handle !== v) return
                val i = ev.findPointerIndex(r.pointer)
                if (i < 0) return
                val dx = ox(i) - r.startX
                val dy = oy(i) - r.startY
                r.handle.translationX = dx
                r.handle.translationY = dy
                overlay.ghost = Rect(r.from.left, r.from.top, maxOf(r.from.left + 1, (r.from.right + dx).toInt()), maxOf(r.from.top + 1, (r.from.bottom + dy).toInt()))
                overlay.preview = resized(r, dx, dy)?.let { grid.cardRect(it) }
            }
            MotionEvent.ACTION_POINTER_UP ->
                if (resize?.handle === v && resize?.pointer == ev.getPointerId(ev.actionIndex)) cancelGesture()
            MotionEvent.ACTION_UP -> {
                val r = resize ?: return
                if (r.handle !== v) return
                val i = ev.findPointerIndex(r.pointer)
                if (i < 0) return cancelGesture()
                val dx = ox(i) - r.startX
                val dy = oy(i) - r.startY
                resize = null
                overlay.ghost = null
                overlay.preview = null
                val l = layout
                if (l != null && resized(r, dx, dy) != null) {
                    val span = grid.spanFor(r.from.width() + dx, r.from.height() + dy)
                    r.handle.translationX = 0f
                    r.handle.translationY = 0f
                    commit(LayoutEngine.resize(l, r.id, span.x, span.y, spec))
                } else {
                    r.handle.animate().translationX(0f).translationY(0f).setDuration(SNAP_MS).start()
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelGesture()
        }
    }

    private fun resized(r: Resize, dx: Float, dy: Float): Card? {
        val l = layout ?: return null
        val span = grid.spanFor(r.from.width() + dx, r.from.height() + dy)
        val out = LayoutEngine.resize(l, r.id, span.x, span.y, spec)
        return if (out === l) null else out.cards.firstOrNull { it.id == r.id }
    }

    /** Drops any drag or resize in progress; nothing is committed. */
    private fun cancelGesture() {
        drag?.let { settle(it.id, it.view) }
        drag = null
        resize?.let { it.handle.animate().translationX(0f).translationY(0f).setDuration(SNAP_MS).start() }
        resize = null
        overlay.preview = null
        overlay.ghost = null
    }

    /**
     * The dock entries to edit from: the ones that resolve to an installed app (what the user sees), so
     * entries of missing apps are pruned on the first dock edit. If the dock could not be resolved,
     * the stored list is kept as it is.
     */
    private fun dockBase(l: HomeLayout): List<String> =
        dock.resolvedEntriesFor(l.dock) ?: l.dock

    private fun normalize(e: String) = app.songhome.launcher.apps.ShortcutResolver.normalize(e)

    companion object {
        const val LONG_PRESS_MS = 600L
        val VALET_ON = app.songhome.launcher.settings.Valet.VALET_ON
        val LOCKED = R.string.home_locked
        private const val LOCKED_TOAST_GAP_MS = 10_000L
        const val SNAP_MS = 150L
        const val REQ_SHORTCUTS = 0x5401
        const val REQ_DOCK = 0x5402
        const val REQ_PLACES = 0x5403
        const val REQ_WIDGET_PICK = 0x5404
        const val REQ_WIDGET_BIND = 0x5405
        const val REQ_WIDGET_CONFIGURE = 0x5406
        const val REQ_CARD_STYLE = 0x5407
        const val REQ_CONTACTS = 0x5408
        const val REQ_NOTE = 0x5409
        const val REQ_PHOTOS = 0x540A
        const val MAX_PHOTO_FRAMES = 2
        val PHOTO_LIMIT = R.string.photos_max
        /** Used by the people editor itself (it starts the picture picker); listed here so every request code is in one place. */
        const val REQ_CONTACT_PHOTO = 0x540B
        val NO_SPACE = R.string.edit_no_space
        val ALREADY_IN_DOCK = R.string.dock_already
        val ROTATED = R.string.screen_rotated
        private val LAYOUT_ITEMS = listOf(LayoutPreset.CLASSIC to R.string.preset_classic, LayoutPreset.FRAME to R.string.preset_frame)
        private val CONTACTS_SER = kotlinx.serialization.builtins.ListSerializer(Contact.serializer())
        private val PLACES_SER = kotlinx.serialization.builtins.ListSerializer(Place.serializer())
        private val ADD_GROUPS: List<Pair<Int, List<Pair<CardType, Int>>>> = listOf(
            R.string.menu_home to listOf(CardType.CLOCK to R.string.card_clock, CardType.MUSIC to R.string.card_music, CardType.SHORTCUTS to R.string.card_shortcuts, CardType.WIDGET to R.string.card_widget, CardType.PLACES to R.string.card_places, CardType.PRAYER to R.string.card_prayer),
            R.string.menu_personal to listOf(
                CardType.CONTACTS to R.string.card_contacts, CardType.NOTE to R.string.card_note, CardType.TIMER to R.string.card_timer, CardType.PHOTOS to R.string.card_photos,
                CardType.GREETING to R.string.card_greeting, CardType.QUOTE to R.string.card_quote, CardType.SOURCES to R.string.card_sources,
            ),
        )
    }
}

/**
 * Saves layouts on ONE background thread, strictly in the order they were committed, and remembers the
 * newest layout per orientation in memory so a recreated activity shows it even before the write lands.
 * A failed write is logged; the in-memory layout stays.
 */
object LayoutSaves {
    private val serial: Executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "songhome-layout-save").apply { isDaemon = true }
    }

    /** Test seams; tests must restore them. */
    @Volatile
    var executor: Executor = serial

    @Volatile
    var writer: (Context, Orientation, HomeLayout) -> Unit = { ctx, o, l -> store(ctx).save(o, l) }

    @Volatile
    var pageWriter: (Context, Orientation, String, HomeLayout) -> Unit = { ctx, o, id, l -> pages(ctx).savePage(o, id, l) }

    @Volatile
    var manifestWriter: (Context, Orientation, List<String>) -> Unit = { ctx, o, ids -> pages(ctx).saveManifest(o, ids) }

    @Volatile
    var pageDeleter: (Context, Orientation, String) -> Unit = { ctx, o, id -> pages(ctx).deletePage(o, id) }

    @Volatile
    var idDeleter: (Context, List<Int>) -> Unit = { ctx, ids ->
        val backend = app.songhome.launcher.widgets.Widgets.get(ctx)
        for (id in ids) backend.delete(id)
    }

    private val latest = ConcurrentHashMap<Orientation, HomeLayout>()
    private val latestPage = ConcurrentHashMap<Pair<Orientation, String>, HomeLayout>()
    private val latestManifest = ConcurrentHashMap<Orientation, List<String>>()

    /** The newest layout committed in this process for [o] (and extra [page]), if any. Never touches disk. */
    fun latest(o: Orientation, page: String = PageStore.MAIN): HomeLayout? =
        if (page == PageStore.MAIN) latest[o] else latestPage[o to page]

    /** The newest extra-page id list committed in this process for [o], if any. */
    fun latestPages(o: Orientation): List<String>? = latestManifest[o]

    /** Every extra page committed in this process for [o] (used by widget cleanup to keep their ids). */
    fun latestExtraPages(o: Orientation): Map<String, HomeLayout> =
        latestPage.entries.filter { it.key.first == o }.associate { it.key.second to it.value }

    /** Main thread: records [l] as the newest for [o] (page 1 unless [page]) and queues its write. */
    fun save(ctx: Context, o: Orientation, l: HomeLayout, page: String = PageStore.MAIN) {
        val app = ctx.applicationContext
        if (page == PageStore.MAIN) {
            latest[o] = l
            executor.execute { guarded("layout save") { writer(app, o, l) } }
        } else {
            latestPage[o to page] = l
            executor.execute { guarded("page save") { pageWriter(app, o, page, l) } }
        }
    }

    /** Queues the manifest write (record first so readers see the new list). */
    fun saveManifest(ctx: Context, o: Orientation, ids: List<String>) {
        latestManifest[o] = ids
        val app = ctx.applicationContext
        executor.execute { manifestFailed[o] = !guarded("manifest save") { manifestWriter(app, o, ids) } }
    }

    /**
     * Queues deleting page [id]'s file, then its widget ids. The manifest without [id] must already be queued, so a
     * crash in between leaves at worst an unlisted file or an unused widget id, never a listed page with no file.
     */
    fun deletePage(ctx: Context, o: Orientation, id: String, widgetIds: List<Int>) {
        latestPage.remove(o to id)
        val app = ctx.applicationContext
        val page1 = latest[o]
        val memory = latestExtraPages(o)
        executor.execute {
            // Each step runs only if the one before it worked: a failed manifest write keeps the page file and its
            // widget ids; a failed file delete keeps the ids.
            if (manifestFailed[o] == true) return@execute
            if (!guarded("page delete") { pageDeleter(app, o, id) }) return@execute
            if (widgetIds.isEmpty()) return@execute
            var doomed: List<Int> = emptyList()
            val ok = guarded("widget keep-check") {
                val used = referenced(app, o, id, page1, memory)
                    ?: throw java.io.IOException("a page is unreadable; keeping widget ids")
                doomed = widgetIds.filter { it !in used }
            }
            if (ok && doomed.isNotEmpty()) guarded("widget delete") { idDeleter(app, doomed) }
        }
    }

    /** Test seam: widget ids still used by page 1 or another page; null when unknown (nothing is deleted then). */
    @Volatile
    var referenced: (Context, Orientation, String, HomeLayout?, Map<String, HomeLayout>) -> Set<Int>? =
        { ctx, o, skip, page1, memory -> pages(ctx).referencedWidgetIds(o, skip, page1, memory) }

    private val manifestFailed = ConcurrentHashMap<Orientation, Boolean>()

    private fun guarded(what: String, block: () -> Unit): Boolean = try {
        block()
        true
    } catch (t: Throwable) {
        Log.w("SongHome", "$what failed", t)
        false
    }

    private fun pages(ctx: Context) = PageStore(File(ctx.filesDir, "layouts"))

    private fun store(ctx: Context) = LayoutStore(File(ctx.filesDir, "layouts"))

    /**
     * A theme, restore or undo replaced the layout files (on this executor): forget the layouts kept in memory so every
     * reader takes the new files. A save queued after the swap still lands after it.
     */
    fun clearAfterRestore() {
        latest.clear()
        latestPage.clear()
        latestManifest.clear()
        manifestFailed.clear()
    }

    internal fun resetForTest() {
        latest.clear()
        latestPage.clear()
        latestManifest.clear()
        manifestFailed.clear()
        referenced = { ctx, o, skip, page1, memory -> pages(ctx).referencedWidgetIds(o, skip, page1, memory) }
        pageWriter = { ctx, o, id, l -> pages(ctx).savePage(o, id, l) }
        manifestWriter = { ctx, o, ids -> pages(ctx).saveManifest(o, ids) }
        pageDeleter = { ctx, o, id -> pages(ctx).deletePage(o, id) }
        idDeleter = { ctx, ids ->
            val backend = app.songhome.launcher.widgets.Widgets.get(ctx)
            for (id in ids) backend.delete(id)
        }
        executor = serial
    }
}
