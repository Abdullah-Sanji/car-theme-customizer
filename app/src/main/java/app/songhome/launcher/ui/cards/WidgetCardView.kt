package app.songhome.launcher.ui.cards

import app.songhome.launcher.R
import android.annotation.SuppressLint
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.StartupState
import app.songhome.launcher.layout.Card
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.widgets.WidgetBackend
import app.songhome.launcher.widgets.Widgets
import kotlin.math.roundToInt

/**
 * Shows another app's widget ([Card.widgetId]) inside a card with an 8 dp padding. The widget is hosted only
 * while the startup state is NORMAL: nothing while PENDING, "Widgets are paused in safe mode" in safe mode.
 * The provider info is read off the main thread; the view is created on main ([WidgetBackend.createView]).
 * In edit mode the card takes every touch, so the widget can't be used by mistake while arranging.
 */
@SuppressLint("ViewConstructor")
class WidgetCardView(
    ctx: Context,
    val card: Card,
    state: StartupState,
    private val backend: WidgetBackend = Widgets.get(ctx),
) : CardView(ctx) {

    var hostView: AppWidgetHostView? = null
        private set

    val message = TextView(ctx).apply {
        setTextColor(Palette.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        gravity = Gravity.CENTER
        visibility = View.GONE
    }

    private var state = state
    private var editing = false
    /** Bumped whenever an info lookup in flight must be ignored. */
    private var generation = 0
    private var loading = false
    private val inner = dpi(8)

    init {
        addView(message)
        clipToOutline = true
    }

    fun setState(s: StartupState) {
        if (s == state) return
        state = s
        apply()
    }

    /** Drops and recreates the widget (its app was installed or updated). Only while NORMAL. */
    fun reload() {
        if (state != StartupState.NORMAL) return
        dropHost()
        apply()
    }

    private fun apply() {
        when (state) {
            StartupState.NORMAL -> if (hostView == null && !loading && isAttachedToWindow) host()
            StartupState.SAFE_MODE -> {
                dropHost()
                show(context.getString(Widgets.WIDGETS_PAUSED))
            }
            StartupState.PENDING -> {
                dropHost()
                show(null)
            }
        }
    }

    private fun dropHost() {
        generation++
        loading = false
        hostView?.let { removeView(it) }
        hostView = null
    }

    private fun show(text: String?) {
        message.text = text ?: ""
        message.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    private fun host() {
        val id = card.widgetId
        if (id == 0) return show(context.getString(Widgets.WIDGET_NOT_RESTORED)) // from a theme or backup: never bound automatically
        val gen = ++generation
        loading = true
        show(null)
        Background.run(onError = { if (gen == generation) { loading = false; show(context.getString(Widgets.WIDGET_UNAVAILABLE)) } }) {
            val info = backend.info(id)
            Background.post {
                if (gen != generation) return@post
                loading = false
                if (!isAttachedToWindow || state != StartupState.NORMAL) return@post
                if (info == null) return@post show(context.getString(Widgets.WIDGET_UNAVAILABLE))
                val v = backend.createView(context, id, info) ?: return@post show(context.getString(Widgets.WIDGET_ERROR))
                hostView = v
                addView(v, 0)
                show(null)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        apply()
    }

    override fun onDetachedFromWindow() {
        // A lookup still in flight is dropped; the next attach asks again if no widget is shown.
        generation++
        loading = false
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        measureContent(maxOf(0, w - 2 * inner), maxOf(0, h - 2 * inner))
    }

    override fun measureContent(w: Int, h: Int) {
        hostView?.measureExactly(w, h)
        message.measureExactly(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        hostView?.place(inner, inner)
        message.place(inner, inner)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val id = card.widgetId
        if (id == 0 || w <= 0 || h <= 0 || state == StartupState.SAFE_MODE) return
        val d = resources.displayMetrics.density
        val wDp = (w / d).roundToInt()
        val hDp = (h / d).roundToInt()
        Background.run { backend.updateSize(id, wDp, hDp, wDp, hDp) }
    }

    override fun onEditModeChanged(editing: Boolean) {
        this.editing = editing
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = editing
}
