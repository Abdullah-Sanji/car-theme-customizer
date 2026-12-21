package app.songhome.launcher.widgets

import app.songhome.launcher.R
import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Process
import android.util.Log

/** One installed widget the user can add. [preview] fits a 160 dp box. */
data class WidgetProvider(
    val provider: ComponentName,
    val label: String,
    val appLabel: String,
    val preview: Bitmap?,
    val hasConfigure: Boolean,
)

/**
 * Everything Song Home asks of Android's widget service. The first group is binder/PackageManager work and
 * runs OFF the main thread (Background). The last four must run on main (the framework applies pending widget
 * views on the calling thread); implementations wrap each in [StrictModeScope.allowDiskReads] and a
 * RuntimeException catch, so a failure means false/null, never a crash.
 */
interface WidgetBackend {
    // ---- off main ----
    fun providers(densityDpi: Int): List<WidgetProvider>
    fun allocate(): Int
    fun bindIfAllowed(id: Int, provider: ComponentName): Boolean
    fun info(id: Int): AppWidgetProviderInfo?
    /** Never throws. */
    fun delete(id: Int)
    fun hostIds(): IntArray
    /** Sizes in dp. */
    fun updateSize(id: Int, minW: Int, minH: Int, maxW: Int, maxH: Int)

    // ---- main only ----
    fun startListening()
    fun stopListening()
    fun createView(ctx: Context, id: Int, info: AppWidgetProviderInfo): AppWidgetHostView?
    fun startConfigure(activity: Activity, id: Int, requestCode: Int): Boolean
    /**
     * Forgets every view the host created (ids and listening are untouched). HomeActivity calls it when it is
     * destroyed, so the shared host never keeps a destroyed activity's views alive or updating.
     */
    fun clearViews()
}

/** The process-wide widget backend and the widget feature's fixed values. */
object Widgets {
    const val HOST_ID = 1024
    const val MAX_WIDGETS = 4

    const val ADB_GRANT_BIND = "appwidget grantbind --package app.songhome.launcher"
    val BIND_TITLE = R.string.widget_bind_title
    val BIND_HINT = R.string.widget_bind_hint
    val WIDGET_FAILED = R.string.widget_failed
    val MAX_WIDGETS_MSG = R.string.widget_max
    val WIDGET_UNAVAILABLE = R.string.widget_unavailable
    /** A widget card from a theme or backup: ids belong to one unit, so it must be added again. */
    val WIDGET_NOT_RESTORED = R.string.widget_not_restored
    val WIDGETS_PAUSED = R.string.widget_paused
    val WIDGET_ERROR = R.string.widget_error
    val PICKER_TITLE = R.string.widget_picker_title
    val NO_WIDGETS = R.string.widget_picker_empty
    val SETTINGS_TITLE = R.string.set_widgets
    val SETTINGS_CAPTION = R.string.set_widgets_caption

    /** Test seam; [get] creates the system backend on first use. Tests restore it with [resetForTest]. */
    @Volatile
    var backend: WidgetBackend? = null

    fun get(ctx: Context): WidgetBackend =
        backend ?: synchronized(this) {
            backend ?: SystemWidgetBackend(ctx.applicationContext).also { backend = it }
        }

    fun resetForTest() {
        backend = null
    }
}

/**
 * The real backend: one process-wide [AppWidgetHost] whose views are [SafeWidgetHostView]s. The host and the
 * manager are created lazily (their construction looks up system services), on whichever thread first needs them.
 */
class SystemWidgetBackend(private val app: Context) : WidgetBackend {
    private class Host(ctx: Context) : AppWidgetHost(ctx, Widgets.HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
            SafeWidgetHostView(context)

        fun releaseViews() = clearViews()
    }

    private val hostDelegate = lazy { Host(app) }
    private val host: Host by hostDelegate
    private val manager: AppWidgetManager by lazy { AppWidgetManager.getInstance(app) }

    override fun providers(densityDpi: Int): List<WidgetProvider> {
        val pm = app.packageManager
        val box = densityDpi.coerceAtLeast(120) // 160 dp in px: 160 * dpi / 160
        val out = ArrayList<WidgetProvider>()
        for (info in manager.getInstalledProvidersForProfile(Process.myUserHandle())) {
            if (info.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN == 0) continue
            try {
                val pkg = info.provider.packageName
                val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: info.provider.shortClassName
                val appLabel = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (e: Exception) {
                    pkg
                }
                val preview = try {
                    (info.loadPreviewImage(app, densityDpi) ?: info.loadIcon(app, densityDpi))?.let { fit(it, box) }
                } catch (e: Exception) {
                    null
                } catch (e: OutOfMemoryError) {
                    null
                }
                out.add(WidgetProvider(info.provider, label, appLabel, preview, info.configure != null))
            } catch (e: RuntimeException) {
                Log.w("SongHome", "skipping widget provider ${info.provider}", e)
            }
        }
        return out.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, WidgetProvider::appLabel).thenBy(String.CASE_INSENSITIVE_ORDER, WidgetProvider::label))
    }

    /** Draws [d] into a bitmap no larger than [box] x [box] px, keeping its aspect ratio. */
    private fun fit(d: Drawable, box: Int): Bitmap? {
        val iw = d.intrinsicWidth.takeIf { it > 0 } ?: box
        val ih = d.intrinsicHeight.takeIf { it > 0 } ?: box
        val scale = minOf(1f, box.toFloat() / maxOf(iw, ih))
        val w = maxOf(1, (iw * scale).toInt())
        val h = maxOf(1, (ih * scale).toInt())
        if (d is BitmapDrawable && d.bitmap != null && d.bitmap.width == w && d.bitmap.height == h) return d.bitmap
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(bmp))
        return bmp
    }

    override fun allocate(): Int = host.allocateAppWidgetId()

    override fun bindIfAllowed(id: Int, provider: ComponentName): Boolean = try {
        manager.bindAppWidgetIdIfAllowed(id, provider)
    } catch (e: IllegalArgumentException) {
        false
    } catch (e: SecurityException) {
        false
    }

    override fun info(id: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(id)

    override fun delete(id: Int) {
        try {
            host.deleteAppWidgetId(id)
        } catch (t: Throwable) {
            Log.w("SongHome", "widget id $id could not be deleted", t)
        }
    }

    override fun hostIds(): IntArray = host.appWidgetIds

    override fun updateSize(id: Int, minW: Int, minH: Int, maxW: Int, maxH: Int) {
        try {
            manager.updateAppWidgetOptions(id, Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, minW)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, minH)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, maxW)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, maxH)
            })
        } catch (e: RuntimeException) {
            Log.w("SongHome", "widget size update failed", e)
        }
    }

    override fun startListening() {
        StrictModeScope.allowDiskReads {
            try { host.startListening() } catch (e: RuntimeException) { Log.w("SongHome", "widget startListening failed", e) }
        }
    }

    override fun stopListening() {
        StrictModeScope.allowDiskReads {
            try { host.stopListening() } catch (e: RuntimeException) { Log.w("SongHome", "widget stopListening failed", e) }
        }
    }

    override fun createView(ctx: Context, id: Int, info: AppWidgetProviderInfo): AppWidgetHostView? =
        StrictModeScope.allowDiskReads {
            try {
                host.createView(ctx, id, info)
            } catch (e: RuntimeException) {
                Log.w("SongHome", "widget createView failed", e)
                null
            }
        }

    override fun clearViews() {
        if (!hostDelegate.isInitialized()) return
        try { host.releaseViews() } catch (e: RuntimeException) { Log.w("SongHome", "widget clearViews failed", e) }
    }

    override fun startConfigure(activity: Activity, id: Int, requestCode: Int): Boolean =
        StrictModeScope.allowDiskReads {
            try {
                host.startAppWidgetConfigureActivityForResult(activity, id, 0, requestCode, null)
                true
            } catch (e: RuntimeException) {
                Log.w("SongHome", "widget configure screen failed", e)
                false
            }
        }
}
