package app.songhome.launcher.ui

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
import android.widget.TextView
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
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.layout.Place
import app.songhome.launcher.places.PlacesEditActivity
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Edit mode for one HomeActivity instance (one orientation). Long-press (600 ms) on the grid or dock
 * enters it; Done, Back, HOME, onStop and rotation leave it. The in-memory [layout] is the source of truth
 * on the main thread; every committed change is handed to [LayoutSaves] (one background thread, in order)
 * for this orientation only. All layout math is [LayoutEngine]'s; this class only maps touches to it.
 */
class EditController(
    private val activity: Activity,
    private val grid: CardGridView,
    private val overlay: EditOverlay,
    private val dock: DockView,
    private val orientation: Orientation,
    private val factory: (Card) -> View,
) {
    var layout: HomeLayout? = null
        private set

    var editing = false
        private set

    /** The "+ Add card" popup while it is open. */
    var addMenu: PopupWindow? = null
        private set

    /** The "Layouts" popup while it is open. */
    var layoutsMenu: PopupWindow? = null
        private set

    /** The "Replace this screen's layout?" dialog while it is showing. */
    private var confirmDialog: android.app.AlertDialog? = null

    private val spec = GridSpec.forOrientation(orientation)
    private val main = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop
    private val lift = activity.dp(8f)

    private val gridPress = LongPress()
    private val dockPress = LongPress()

    /** True between starting the app picker and its result: its onStop must not end edit mode. */
    private var pickerOpen = false
    private var pendingResult: Triple<Int, Int, Intent?>? = null

    init {
        overlay.grid = grid
        overlay.visibility = View.GONE
        overlay.touchHandler = ::onOverlayTouch
        overlay.addButton.setOnClickListener { showAddMenu() }
        overlay.layoutsButton.setOnClickListener { showLayoutsMenu() }
        overlay.doneButton.setOnClickListener { exit() }
        grid.touchInterceptor = gridPress
        dock.touchInterceptor = dockPress
        dock.onRemove = { entry -> layout?.let { l -> commit(l.copy(dock = dockBase(l).filter { normalize(it) != entry })) } }
        dock.onAdd = { openPicker(REQ_DOCK, null, emptyList(), multi = false) }
    }

    /** Shows the loaded [l]; a picker result that arrived first is applied now. */
    fun bind(l: HomeLayout) {
        layout = l
        grid.bind(l, factory)
        dock.setApps(l.dock)
        if (editing) decorate()
        pendingResult?.let { (req, res, data) ->
            pendingResult = null
            onActivityResult(req, res, data)
        }
    }

    fun enter() {
        if (editing || layout == null) return
        editing = true
        grid.editMode = true
        dock.editMode = true
        // The bar takes the top strip, so no card or button sits under it.
        grid.setPadding(0, overlay.barHeight, 0, 0)
        overlay.visibility = View.VISIBLE
        decorate()
        grid.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    fun exit() {
        cancelLongPress()
        if (!editing) return
        cancelGesture()
        dismissMenu()
        dismissLayoutsMenu()
        dismissConfirm()
        editing = false
        grid.editMode = false
        dock.editMode = false
        grid.setPadding(0, 0, 0, 0)
        overlay.clearCards()
        overlay.visibility = View.GONE
        for (i in 0 until grid.childCount) {
            val v = grid.getChildAt(i)
            v.foreground = null
            (v as? CardView)?.onEditModeChanged(false)
        }
    }

    /** Back: leaves edit mode; returns false if not editing (Back then does nothing on home). */
    fun onBackPressed(): Boolean {
        if (!editing) return false
        exit()
        return true
    }

    fun onNewIntent() = exit()

    /** Any picker result has been delivered by now (it comes before onResume); never stay locked out of it. */
    fun onResume() {
        pickerOpen = false
    }

    fun onStop() {
        cancelLongPress()
        if (pickerOpen) cancelGesture() else exit()
    }

    private fun cancelLongPress() {
        gridPress.cancel()
        dockPress.cancel()
    }

    fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        dismissMenu()
        dismissLayoutsMenu()
        dismissConfirm()
    }

    // ---- committing -------------------------------------------------------------------------------

    private fun commit(new: HomeLayout) {
        val old = layout ?: return
        if (new == old) return
        layout = new
        grid.bind(new, factory)
        if (new.dock != old.dock) dock.setApps(new.dock)
        LayoutSaves.save(activity, orientation, new)
        if (editing) decorate()
    }

    // The handle is dragged, never clicked.
    @SuppressLint("ClickableViewAccessibility")
    private fun decorate() {
        val l = layout ?: return
        for (i in 0 until grid.childCount) {
            val v = grid.getChildAt(i)
            v.foreground = EditOverlay.outline(activity)
            (v as? CardView)?.onEditModeChanged(true)
        }
        overlay.setCards(l.cards) { d ->
            d.remove.setOnClickListener { layout?.let { commit(LayoutEngine.remove(it, d.card.id)) } }
            d.handle.setOnTouchListener { v, ev -> onHandleTouch(d.card.id, v, ev); true }
            d.editApps?.setOnClickListener {
                val card = layout?.cards?.firstOrNull { it.id == d.card.id } ?: return@setOnClickListener
                if (card.type == CardType.PLACES) openPlaces(card) else openPicker(REQ_SHORTCUTS, card.id, card.apps, multi = true)
            }
        }
    }

    // ---- add card ---------------------------------------------------------------------------------

    private fun showAddMenu() {
        if (addMenu != null) return
        dismissLayoutsMenu()
        val rowH = activity.dpi(72)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(Palette.placeholder, activity.dp(16f))
            setPadding(0, activity.dpi(8), 0, activity.dpi(8))
        }
        for ((type, label) in ADD_ITEMS) {
            content.addView(TextView(activity).apply {
                text = label
                tag = type
                setTextColor(Palette.textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(activity.dpi(32), 0, activity.dpi(32), 0)
                background = ripple(0f)
                setOnClickListener { addCard(type) }
            }, LinearLayout.LayoutParams(activity.dpi(260), rowH))
        }
        val popup = PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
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

    /** The "+ Add card" popup row for [type], while the popup is open. */
    fun addMenuItem(type: CardType): View? {
        val content = addMenu?.contentView as? ViewGroup ?: return null
        return (0 until content.childCount).map { content.getChildAt(it) }.firstOrNull { it.tag == type }
    }

    private fun addCard(type: CardType) {
        dismissMenu()
        val l = layout ?: return
        val added = LayoutEngine.add(l, type, spec, UUID.randomUUID().toString())
        if (added == null) Toast.makeText(activity, NO_SPACE, Toast.LENGTH_SHORT).show() else commit(added)
    }

    // ---- layouts ----------------------------------------------------------------------------------

    private fun showLayoutsMenu() {
        if (layoutsMenu != null) return
        dismissMenu()
        val content = LinearLayout(activity).apply {
            this.orientation = LinearLayout.VERTICAL
            background = roundRect(Palette.placeholder, activity.dp(16f))
            setPadding(0, activity.dpi(8), 0, activity.dpi(8))
        }
        for ((preset, label) in LAYOUT_ITEMS) {
            content.addView(TextView(activity).apply {
                text = label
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
        dismissConfirm()
        val dialog = try {
            android.app.AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Replace this screen's layout?")
                .setPositiveButton("Replace") { _, _ -> applyPreset(p) }
                .setNegativeButton("Cancel", null)
                .create()
        } catch (e: RuntimeException) {
            Log.w("SongHome", "confirm dialog failed", e)
            return
        }
        // Car-sized touch targets for the dialog buttons.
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

    private fun openPicker(request: Int, cardId: String?, selected: List<String>, multi: Boolean) {
        if (pickerOpen) return
        val intent = Intent(activity, AppPickerActivity::class.java)
            .putExtra(AppPickerActivity.EXTRA_MULTI, multi)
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
        val l = layout ?: run {
            pendingResult = Triple(requestCode, resultCode, data)
            return
        }
        commit(l.copy(cards = l.cards.map {
            if (it.id == cardId && it.type == CardType.PLACES) it.copy(places = places.take(Place.MAX)) else it
        }))
    }

    /** Returns true if the result was the picker's. */
    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode == REQ_PLACES) {
            pickerOpen = false
            onPlacesResult(resultCode, data, requestCode)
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
            commit(l.copy(cards = l.cards.map { if (it.id == cardId && it.type == CardType.SHORTCUTS) it.copy(apps = picked) else it }))
            return true
        }
        val app = picked.firstOrNull() ?: return true
        if (dock.apps.any { it.component == normalize(app) }) {
            Toast.makeText(activity, ALREADY_IN_DOCK, Toast.LENGTH_SHORT).show()
            return true
        }
        commit(l.copy(dock = dockBase(l) + app))
        return true
    }

    // ---- long-press -------------------------------------------------------------------------------

    /** Fires [enter] after [LONG_PRESS_MS] without moving; then swallows the rest of that gesture. */
    private inner class LongPress : (MotionEvent) -> Boolean {
        private var x = 0f
        private var y = 0f
        private var fired = false
        private val fire = Runnable {
            if (!editing && layout != null) {
                fired = true
                enter()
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
        const val SNAP_MS = 150L
        const val REQ_SHORTCUTS = 0x5401
        const val REQ_DOCK = 0x5402
        const val REQ_PLACES = 0x5403
        const val NO_SPACE = "No free space — remove or shrink a card"
        const val ALREADY_IN_DOCK = "Already in the dock"
        const val ROTATED = "Screen rotated — please choose again"
        private val LAYOUT_ITEMS = listOf(LayoutPreset.CLASSIC to "Classic", LayoutPreset.FRAME to "Frame")
        private val PLACES_SER = kotlinx.serialization.builtins.ListSerializer(Place.serializer())
        private val ADD_ITEMS = listOf(CardType.CLOCK to "Clock", CardType.MUSIC to "Music", CardType.SHORTCUTS to "Shortcuts", CardType.PLACES to "Destinations", CardType.PRAYER to "Prayer times")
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

    private val latest = ConcurrentHashMap<Orientation, HomeLayout>()

    /** The newest layout committed in this process for [o], if any. Never touches disk. */
    fun latest(o: Orientation): HomeLayout? = latest[o]

    /** Main thread: records [l] as the newest for [o] and queues its write. */
    fun save(ctx: Context, o: Orientation, l: HomeLayout) {
        latest[o] = l
        val app = ctx.applicationContext
        executor.execute { write(app, o, l) }
    }

    private fun write(ctx: Context, o: Orientation, l: HomeLayout) {
        try {
            writer(ctx, o, l)
        } catch (t: Throwable) {
            Log.w("SongHome", "layout save failed", t)
        }
    }

    private fun store(ctx: Context) = LayoutStore(File(ctx.filesDir, "layouts"))

    internal fun resetForTest() {
        latest.clear()
        executor = serial
    }
}
