package app.songhome.launcher.ui.cards

import app.songhome.launcher.R
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.songhome.launcher.layout.CallApp
import app.songhome.launcher.layout.Contact
import app.songhome.launcher.people.CallLauncher
import app.songhome.launcher.people.PeoplePhotos
import app.songhome.launcher.ui.Palette
import app.songhome.launcher.ui.Style
import app.songhome.launcher.ui.dp
import app.songhome.launcher.ui.dpi
import app.songhome.launcher.ui.ripple

/**
 * Up to six favourite people as round faces (the picture, or the initials) with the name and "Call" / "WhatsApp"
 * under them. A wide card puts them in one row, any other in three columns. Tapping a face opens the dialer or the
 * WhatsApp chat ([onCall]); inert while editing. The pictures load off the main thread; until then (and without
 * one) the initials show. No people: a hint.
 */
@SuppressLint("ViewConstructor")
class ContactsCardView(ctx: Context, contacts: List<Contact>) : CardView(ctx) {

    val hint = TextView(ctx).apply {
        text = ctx.getString(EMPTY)
        typeface = Style.typeface(typeface)
        setTextColor(Palette.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Style.sp(ctx, 20f))
        gravity = Gravity.CENTER
    }

    /** What a tap does; tests replace it. */
    var onCall: (Contact) -> Unit = { CallLauncher.open(context, it) }

    /** The round picture: a bitmap clipped to a circle, or the initials on a tinted disc. */
    class Circle(ctx: Context, val initials: String) : View(ctx) {
        var bitmap: Bitmap? = null
            set(v) { field = v; shader = null; invalidate() }
        private var shader: BitmapShader? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Palette.textPrimary
            textAlign = Paint.Align.CENTER
            typeface = Style.typeface(null)
        }

        override fun onDraw(c: Canvas) {
            val d = minOf(width, height).toFloat()
            val cx = width / 2f
            val cy = height / 2f
            val bmp = bitmap
            if (bmp != null && !bmp.isRecycled) {
                val s = shader ?: BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { shader = it }
                s.setLocalMatrix(Matrix().apply {
                    setScale(d / bmp.width, d / bmp.height)
                    postTranslate(cx - d / 2, cy - d / 2)
                })
                paint.shader = s
                c.drawCircle(cx, cy, d / 2, paint)
            } else {
                paint.shader = null
                paint.color = (Palette.accent and 0x00FFFFFF) or 0x55000000
                c.drawCircle(cx, cy, d / 2, paint)
                text.textSize = d * 0.4f
                c.drawText(initials, cx, cy - (text.descent() + text.ascent()) / 2, text)
            }
        }
    }

    /** One person: the circle, the name and the caption. The whole cell is the touch target. */
    class Face(ctx: Context, val contact: Contact) : LinearLayout(ctx) {
        val circle = Circle(ctx, initials(contact.name))
        val name = TextView(ctx).apply {
            text = contact.name
            typeface = Style.typeface(typeface)
            setTextColor(Palette.textPrimary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        val caption = TextView(ctx).apply {
            text = ctx.getString(if (contact.app == CallApp.WHATSAPP) R.string.people_whatsapp else R.string.people_call)
            typeface = Style.typeface(typeface)
            setTextColor(Palette.textSecondary)
            maxLines = 1
            gravity = Gravity.CENTER
        }

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            background = ripple(ctx.dp(16f))
            isClickable = true
            contentDescription = ctx.getString(R.string.widget_picker_row, contact.name, caption.text)
            addView(circle, LayoutParams(0, 0))
            addView(name, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(caption, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        /** Sizes the picture and the texts for a [cellW] x [cellH] cell; returns the picture's width in px. */
        fun fit(cellW: Int, cellH: Int): Int {
            val k = Style.textSize.scale
            val nameSp = 16f * k
            val capSp = 13f * k
            val showCaption = cellH >= dpi(88)
            val textPx = Style.sp(context, nameSp) * 1.3f + if (showCaption) Style.sp(context, capSp) * 1.3f else 0f
            val d = minOf(cellW - dpi(8), (cellH - textPx).toInt() - dpi(4), dpi(112)).coerceAtLeast(dpi(32))
            (circle.layoutParams as LayoutParams).apply { width = d; height = d }
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, nameSp)
            caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, capSp)
            caption.visibility = if (showCaption) VISIBLE else GONE
            return d
        }
    }

    private val faces = contacts.take(Contact.MAX).map { c ->
        Face(ctx, c).also { f -> f.setOnClickListener { if (!editing) onCall(c) } }
    }

    /** The people's cells, in order. */
    fun facesForTest(): List<View> = faces

    private var editing = false
    private var cols = 1
    private var cellW = 0
    private var cellH = 0
    private val gap = dpi(4)
    private var loadedAt = 0

    init {
        addView(hint)
        faces.forEach { addView(it) }
        hint.visibility = if (faces.isEmpty()) View.VISIBLE else View.GONE
    }

    override fun onEditModeChanged(editing: Boolean) {
        this.editing = editing
        hint.visibility = if (faces.isEmpty() && !editing) View.VISIBLE else View.GONE
        faces.forEach { it.alpha = if (editing) EDIT_ALPHA else 1f }
    }

    override fun measureContent(w: Int, h: Int) {
        hint.measureExactly(w, h)
        val n = faces.size
        if (n == 0) return
        cols = if (w >= 2.2f * h) n else minOf(3, n)
        val rows = (n + cols - 1) / cols
        cellW = (w - gap * (cols - 1)) / cols
        cellH = (h - gap * (rows - 1)) / rows
        var d = 0
        for (f in faces) {
            d = f.fit(cellW, cellH)
            f.measureExactly(cellW, cellH)
        }
        loadPhotos(d)
    }

    /** Starts the picture loads once the circle size is known (and again only if it grows). */
    private fun loadPhotos(d: Int) {
        if (d <= loadedAt) return
        loadedAt = d
        faces.forEach { f ->
            val photo = f.contact.photo
            if (photo.isNotEmpty()) PeoplePhotos.load(context, photo, d) { bmp -> if (bmp != null) f.circle.bitmap = bmp }
        }
    }


    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        hint.place(pad, pad)
        faces.forEachIndexed { i, v ->
            val x = pad + (i % cols) * (cellW + gap)
            val y = pad + (i / cols) * (cellH + gap)
            v.layout(x, y, x + cellW, y + cellH)
        }
    }

    companion object {
        val EMPTY = R.string.people_empty
        private const val EDIT_ALPHA = 0.3f

        /** The first letters of the first two words ("Sami Haddad" gives "SH"); "?" for a blank name. */
        fun initials(name: String): String {
            val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return "?"
            return words.take(2).joinToString("") { w -> String(Character.toChars(w.codePointAt(0))).uppercase() }
        }
    }
}
