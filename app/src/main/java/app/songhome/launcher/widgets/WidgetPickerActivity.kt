package app.songhome.launcher.widgets

import app.songhome.launcher.ui.applyLanguageDirection
import app.songhome.launcher.R
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.songhome.launcher.Background
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple
import app.songhome.launcher.ui.roundRect

/**
 * Lists every installed home-screen widget (preview, widget name, app name); a tap returns it. The list is
 * loaded off the main thread. The result echoes [EXTRA_ORIENTATION] so a choice made before a rotation is
 * never applied to the other orientation.
 */
class WidgetPickerActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))

    private lateinit var list: LinearLayout
    private lateinit var empty: TextView
    private val rows = ArrayList<View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            text = getString(Widgets.PICKER_TITLE)
            setTextColor(Palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(TextView(this).apply {
            text = getString(R.string.btn_cancel)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding(dpi(32), 0, dpi(32), 0)
            setTextColor(Palette.textPrimary)
            background = ripple(dp(32f), roundRect(Palette.placeholder, dp(32f)))
            isClickable = true
            setOnClickListener {
                setResult(RESULT_CANCELED)
                finish()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dpi(64)))
        root.addView(bar)

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(24), 0, dpi(24), dpi(24))
        }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        empty = TextView(this).apply {
            text = getString(Widgets.NO_WIDGETS)
            setTextColor(Palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(empty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        applyLanguageDirection()

        val backend = Widgets.get(this)
        val dpi = resources.displayMetrics.densityDpi
        Background.run(onError = { if (!isDestroyed) show(emptyList()) }) {
            val providers = backend.providers(dpi)
            Background.post { if (!isDestroyed) show(providers) }
        }
    }

    private fun show(providers: List<WidgetProvider>) {
        list.removeAllViews()
        rows.clear()
        for (p in providers) {
            val row = row(p)
            rows.add(row)
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dpi(8) })
        }
        empty.visibility = if (providers.isEmpty()) View.VISIBLE else View.GONE
        (list.parent as View).visibility = if (providers.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun row(p: WidgetProvider): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dpi(112)
        setPadding(dpi(16), dpi(8), dpi(16), dpi(8))
        background = ripple(dp(16f), roundRect(Palette.card, dp(16f)))
        isClickable = true
        contentDescription = getString(R.string.widget_picker_row, p.label, p.appLabel)
        addView(ImageView(this@WidgetPickerActivity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            p.preview?.let { setImageBitmap(it) }
        }, LinearLayout.LayoutParams(dpi(96), dpi(96)))
        val texts = LinearLayout(this@WidgetPickerActivity).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this@WidgetPickerActivity).apply {
            text = p.label
            setTextColor(Palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        texts.addView(TextView(this@WidgetPickerActivity).apply {
            text = p.appLabel
            setTextColor(Palette.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dpi(24) })
        setOnClickListener { choose(p) }
    }

    private fun choose(p: WidgetProvider) {
        setResult(RESULT_OK, Intent()
            .putExtra(EXTRA_PROVIDER, p.provider.flattenToString())
            .putExtra(EXTRA_HAS_CONFIGURE, p.hasConfigure)
            .putExtra(EXTRA_ORIENTATION, intent.getStringExtra(EXTRA_ORIENTATION)))
        finish()
    }

    /** The provider rows, in list order (tests). */
    fun rowsForTest(): List<View> = rows

    companion object {
        const val EXTRA_PROVIDER = "app.songhome.launcher.widgets.PROVIDER"
        const val EXTRA_HAS_CONFIGURE = "app.songhome.launcher.widgets.HAS_CONFIGURE"
        const val EXTRA_ORIENTATION = "app.songhome.launcher.widgets.ORIENTATION"
    }
}
