package app.songhome.launcher.widgets

import app.songhome.launcher.R
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Canvas
import android.os.Process
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import app.songhome.launcher.ui.Palette
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Hosts another app's widget so that it can never take Song Home down. Exceptions while updating, measuring,
 * laying out, drawing or touching the widget replace it with "This widget can't be shown" for good (until the
 * card is rebuilt): a widget that failed once is not retried in a loop. RemoteViews are inflated on a dedicated
 * background thread ([WIDGET_EXECUTOR]), so the provider's resource loading stays off the main thread.
 */
class SafeWidgetHostView(ctx: Context) : AppWidgetHostView(ctx) {

    /** True once the widget failed; it then shows the error view and ignores updates. */
    var failed = false
        private set

    /** The executor given to [setExecutor] (tests). */
    var executorForTest: Executor? = null
        private set

    init {
        setExecutor(WIDGET_EXECUTOR)
        executorForTest = WIDGET_EXECUTOR
    }

    /**
     * Also called by the framework itself when it catches a widget's inflation or layout error: either way
     * the widget has failed and further updates are ignored.
     */
    override fun getErrorView(): View {
        if (!failed) {
            failed = true
            Log.w("SongHome", "widget failed; the framework shows the error view")
        }
        return errorText().also { frameworkError = it }
    }

    /** The error view the framework asked for, if any. */
    private var frameworkError: View? = null

    private fun errorText(): View = TextView(context).apply {
        text = context.getString(Widgets.WIDGET_ERROR)
        setTextColor(Palette.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        gravity = Gravity.CENTER
    }

    override fun updateAppWidget(remoteViews: RemoteViews?) {
        if (failed) return
        try {
            super.updateAppWidget(remoteViews)
        } catch (e: RuntimeException) {
            fail(e)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        try {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        } catch (e: RuntimeException) {
            setMeasuredDimension(
                View.getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
                View.getDefaultSize(suggestedMinimumHeight, heightMeasureSpec),
            )
            fail(e)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        try {
            super.onLayout(changed, left, top, right, bottom)
            // The framework caught a layout error and added its error view: make it the only child.
            val err = frameworkError
            if (failed && err != null && err.parent === this && childCount > 1) {
                for (i in childCount - 1 downTo 0) if (getChildAt(i) !== err) removeViewInLayout(getChildAt(i))
            }
        } catch (e: RuntimeException) {
            fail(e)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        val saved = canvas.saveCount
        try {
            super.dispatchDraw(canvas)
        } catch (e: RuntimeException) {
            try { canvas.restoreToCount(saved) } catch (r: RuntimeException) { /* nothing more to undo */ }
            fail(e)
        }
    }

    /**
     * On a hardware-accelerated window a child-only invalidation re-records just that child, without our
     * [dispatchDraw]; invalidating the host as well keeps every widget redraw inside the catch.
     */
    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        invalidate()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = try {
        super.dispatchTouchEvent(ev)
    } catch (e: RuntimeException) {
        fail(e)
        true
    }

    /** Once: logs, then swaps whatever the widget showed for the error view. */
    private fun fail(e: RuntimeException) {
        if (failed) return
        failed = true
        Log.w("SongHome", "widget failed; showing the error view", e)
        try {
            removeAllViews()
            val error = errorText()
            addView(error, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            if (width > 0 && height > 0) {
                error.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
                error.layout(0, 0, width, height)
            } else if (measuredWidth > 0 && measuredHeight > 0) {
                error.measure(MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY))
            }
            invalidate()
        } catch (t: RuntimeException) {
            Log.w("SongHome", "widget error view failed", t)
        }
    }

    companion object {
        /** One daemon thread at background priority for every widget's RemoteViews inflation. */
        val WIDGET_EXECUTOR: Executor = Executors.newSingleThreadExecutor { r ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                r.run()
            }, "songhome-widgets").apply { isDaemon = true }
        }
    }
}
