package app.songhome.launcher.ui

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import app.songhome.launcher.R
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType
import app.songhome.launcher.layout.Orientation
import app.songhome.launcher.look.CardColors
import app.songhome.launcher.look.ClockZones
import app.songhome.launcher.settings.Prefs
import app.songhome.launcher.ui.cards.CardSurface
import app.songhome.launcher.util.Lang
import kotlinx.serialization.json.Json

/**
 * Style of one card: colour, see-through and (clock cards) face and second time zone, opened from the edit-mode
 * "Style" pill. Nothing is applied until "Save", which returns the card with the four style fields set (and the
 * id and orientation echoed, so Home can drop a result that arrives for another layout). Does no disk work.
 */
class CardStyleActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.songhome.launcher.util.Lang.wrap(base))

    private lateinit var card: Card
    private var color = ""
    private var same = true
    private var progress = 0 // see-through in tens of percent, 0..9
    private var face = ""
    private var zone2 = ""

    private val swatches = ArrayList<View>()
    private val faceChips = ArrayList<TextView>()
    private val zoneChips = ArrayList<TextView>()
    private lateinit var preview: FrameLayout
    private lateinit var sameSwitch: Switch
    private lateinit var seek: SeekBar
    private lateinit var seekLabel: TextView
    private lateinit var clockRows: View
    private lateinit var saveButton: TextView
    private lateinit var cancelButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val parsed = try {
            Json { ignoreUnknownKeys = true }.decodeFromString(Card.serializer(), intent.getStringExtra(EXTRA_CARD) ?: "")
        } catch (e: Exception) {
            Log.w("SongHome", "card style: bad card", e)
            null
        }
        if (parsed == null) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        card = parsed
        Prefs.ensureLoading(this)
        val b = savedInstanceState
        if (b != null) {
            color = b.getString(S_COLOR, "")
            same = b.getBoolean(S_SAME, true)
            progress = b.getInt(S_PROGRESS, 0)
            face = b.getString(S_FACE, "")
            zone2 = b.getString(S_ZONE, "")
        } else {
            color = card.color
            same = card.transparency < 0
            progress = if (same) globalProgress() else (card.transparency / 10).coerceIn(0, 9)
            face = card.face
            zone2 = card.zone2
        }
        setContentView(buildUi())
        applyLanguageDirection()
        refresh()
        Prefs.whenLoaded(this) { if (!isDestroyed) refresh() }
    }

    private fun globalProgress() = (CardSurface.effectiveTransparency(null) / 10).coerceIn(0, 9)

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::card.isInitialized) return
        outState.putString(S_COLOR, color)
        outState.putBoolean(S_SAME, same)
        outState.putInt(S_PROGRESS, progress)
        outState.putString(S_FACE, face)
        outState.putString(S_ZONE, zone2)
    }

    private fun transparency() = if (same) -1 else progress * 10

    private fun save() {
        val out = card.copy(color = color, transparency = transparency(), face = face, zone2 = zone2)
        setResult(
            RESULT_OK,
            Intent()
                .putExtra(EXTRA_CARD, Json.encodeToString(Card.serializer(), out))
                .putExtra(EXTRA_CARD_ID, card.id)
                .putExtra(EXTRA_ORIENTATION, intent.getStringExtra(EXTRA_ORIENTATION) ?: Orientation.LANDSCAPE.name),
        )
        finish()
    }

    private fun cancel() {
        setResult(RESULT_CANCELED)
        finish()
    }

    // ---- test seams ---------------------------------------------------------------------------

    fun swatchesForTest(): List<View> = swatches
    fun sameSwitchForTest(): Switch = sameSwitch
    fun seekForTest(): SeekBar = seek
    fun saveForTest(): TextView = saveButton
    fun cancelForTest(): TextView = cancelButton
    fun clockRowsForTest(): View = clockRows
    fun previewForTest(): View = preview.getChildAt(0)

    // ---- UI -----------------------------------------------------------------------------------

    private fun buildUi(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val width = minOf(resources.displayMetrics.widthPixels - dpi(32), dpi(760))
        col.addView(text(getString(TITLE), 30f, Palette.textPrimary, bold = true), lp(bottom = 16))

        preview = FrameLayout(this).apply {
            setBackgroundColor(Palette.background)
            setPadding(dpi(24), dpi(24), dpi(24), dpi(24))
            addView(FrameLayout(context).apply {
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    addView(text("12:45", 44f, Palette.textPrimary).apply { typeface = Style.typeface(Typeface.create("sans-serif-light", Typeface.NORMAL)) })
                    addView(text(getString(R.string.cardstyle_sample), 20f, Palette.textSecondary).apply { typeface = Style.typeface(typeface) })
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(150)))
        }
        col.addView(preview, lp(bottom = 16))

        val box = group()
        box.addView(label(getString(R.string.cardstyle_colour)), rowLp().apply { topMargin = dpi(12) })
        val swRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        for (c in CardColors.PALETTE) {
            val v = View(this).apply {
                contentDescription = getString(c.label)
                isClickable = true
                isFocusable = true
                tag = c.key
                setOnClickListener { color = c.key; refresh() }
            }
            swatches.add(v)
            swRow.addView(v, LinearLayout.LayoutParams(dpi(56), dpi(56)).apply { marginEnd = dpi(8) })
        }
        box.addView(swRow, rowLp().apply { topMargin = dpi(8); bottomMargin = dpi(8) })

        box.addView(label(getString(R.string.cardstyle_see_through)), rowLp().apply { topMargin = dpi(12) })
        sameSwitch = Switch(this).apply {
            text = getString(SAME)
            textSize = 20f
            setTextColor(Palette.textPrimary)
            minHeight = dpi(64)
            thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Palette.accent, 0xFFBDBDBD.toInt()))
            isChecked = same
            setOnCheckedChangeListener { _, on -> same = on; refresh() }
        }
        box.addView(sameSwitch, rowLp())
        seekLabel = text("", 20f, Palette.textPrimary)
        box.addView(seekLabel, rowLp())
        seek = SeekBar(this).apply {
            max = 9
            thumbTintList = ColorStateList.valueOf(Palette.accent)
            progressTintList = ColorStateList.valueOf(Palette.accent)
            this.progress = this@CardStyleActivity.progress
            setPadding(dpi(24), dpi(12), dpi(24), dpi(12))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { this@CardStyleActivity.progress = p; refresh() }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        box.addView(seek, rowLp().apply { bottomMargin = dpi(8) })

        clockRows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (card.type == CardType.CLOCK) View.VISIBLE else View.GONE
            addView(label(getString(R.string.cardstyle_clock)), rowLp().apply { topMargin = dpi(12) })
            addView(chips(faceChips, listOf(R.string.clock_digital, R.string.clock_analog, R.string.clock_flip).map { getString(it) }) { i -> face = FACES[i]; refresh() }, rowLp())
            addView(label(getString(R.string.cardstyle_zone2)), rowLp().apply { topMargin = dpi(12) })
            addView(chips(zoneChips, listOf(getString(R.string.choice_none)) + ClockZones.LIST.map { getString(it.label) }) { i ->
                zone2 = if (i == 0) "" else ClockZones.LIST[i - 1].id
                refresh()
            }, rowLp().apply { bottomMargin = dpi(8) })
        }
        box.addView(clockRows, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(box, lp())

        saveButton = button(getString(R.string.btn_save), filled = true) { save() }
        cancelButton = button(getString(R.string.btn_cancel), filled = false) { cancel() }
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(cancelButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dpi(16) })
            addView(saveButton)
        }, lp(top = 24, bottom = 32))

        val holder = FrameLayout(this)
        holder.addView(col, FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        holder.setPadding(0, dpi(24), 0, 0)
        return ScrollView(this).apply {
            setBackgroundColor(Palette.background)
            isFillViewport = true
            addView(holder)
        }
    }

    /** Shows the current choices everywhere. */
    private fun refresh() {
        if (!::saveButton.isInitialized) return
        swatches.forEach { v -> styleSwatch(v, v.tag == color) }
        if (sameSwitch.isChecked != same) sameSwitch.isChecked = same
        if (seek.progress != progress) seek.progress = progress
        seek.isEnabled = !same
        seek.alpha = if (same) 0.4f else 1f
        seekLabel.text = Lang.digits(this, getString(R.string.cardstyle_see_value, if (same) globalProgress() * 10 else progress * 10))
        faceChips.forEachIndexed { i, v -> styleChip(v, FACES[i] == face) }
        zoneChips.forEachIndexed { i, v -> styleChip(v, if (i == 0) zone2.isEmpty() else ClockZones.LIST[i - 1].id == zone2) }
        // The preview is the card as it will be: the real surface over the Home background.
        val shown = card.copy(color = color, transparency = transparency())
        val inner = preview.getChildAt(0)
        inner.background = CardSurface.build(this, shown)
        inner.elevation = CardSurface.elevationPx(this, shown)
    }

    private fun styleSwatch(v: View, selected: Boolean) {
        val key = v.tag as String
        val fill = CardColors.resolve(key, Palette.accent)
        val d = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill or (0xFF shl 24))
            setStroke(if (selected) dpi(4) else dpi(1), if (selected) Palette.accent else Palette.textSecondary)
        }
        v.background = d
        v.isSelected = selected
    }

    private fun chips(into: MutableList<TextView>, labels: List<String>, onPick: (Int) -> Unit): View {
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        labels.forEachIndexed { i, l ->
            val c = TextView(this).apply {
                text = l
                textSize = 18f
                gravity = Gravity.CENTER
                minHeight = dpi(56)
                setPadding(dpi(14), 0, dpi(14), 0)
                isClickable = true
                isFocusable = true
                setOnClickListener { onPick(i) }
            }
            into.add(c)
            line.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dpi(8) })
        }
        return android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(line) }
    }

    private fun styleChip(b: TextView, selected: Boolean) {
        b.isSelected = selected
        val r = dpi(28).toFloat()
        if (selected) {
            b.setTextColor(onAccent(Palette.accent))
            b.background = ripple(r, roundRect(Palette.accent, r))
        } else {
            b.setTextColor(Palette.textPrimary)
            b.background = ripple(r, roundRect(Palette.placeholder, r))
        }
    }

    private fun button(label: String, filled: Boolean, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 20f
        gravity = Gravity.CENTER
        minHeight = dpi(56)
        minimumWidth = dpi(120)
        setPadding(dpi(24), 0, dpi(24), 0)
        isClickable = true
        isFocusable = true
        val r = dpi(28).toFloat()
        if (filled) {
            setTextColor(onAccent(Palette.accent))
            background = ripple(r, roundRect(Palette.accent, r))
        } else {
            setTextColor(Palette.textPrimary)
            background = ripple(r, roundRect(Palette.placeholder, r))
        }
        setOnClickListener { onClick() }
    }

    private fun onAccent(c: Int) = if (Color.luminance(c) > 0.45f) 0xFF0E1116.toInt() else Color.WHITE

    private fun label(s: String) = text(s, 22f, Palette.textPrimary)

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = sp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun group() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(Palette.card, dpi(24).toFloat())
    }

    private fun lp(top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dpi(top); bottomMargin = dpi(bottom) }

    private fun rowLp() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = dpi(20); marginEnd = dpi(20) }

    companion object {
        const val EXTRA_CARD = "app.songhome.launcher.extra.CARD"
        const val EXTRA_CARD_ID = "app.songhome.launcher.extra.CARD_ID"
        const val EXTRA_ORIENTATION = "app.songhome.launcher.extra.ORIENTATION"
        val TITLE = R.string.cardstyle_title
        val SAME = R.string.cardstyle_same
        private val FACES = listOf("", "analog", "flip")
        private const val S_COLOR = "color"
        private const val S_SAME = "same"
        private const val S_PROGRESS = "progress"
        private const val S_FACE = "face"
        private const val S_ZONE = "zone"
    }
}
