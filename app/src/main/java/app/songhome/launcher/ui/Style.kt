package app.songhome.launcher.ui

import android.content.Context
import android.graphics.Typeface
import app.songhome.launcher.settings.Prefs

/** Card corner roundness. [dp] is the corner radius of every card (default Medium = the v0.4 look). */
enum class Corner(val key: String, val dp: Int) {
    SQUARE("square", 0), SMALL("small", 12), MEDIUM("medium", 24), LARGE("large", 36);

    companion object {
        fun of(key: String?): Corner = values().firstOrNull { it.key == key } ?: MEDIUM
    }
}

/** Font of the text on cards. DEFAULT keeps each text's own typeface; [family] is a system font family. */
enum class Font(val key: String, val family: String?) {
    DEFAULT("default", null),
    LIGHT("light", "sans-serif-light"),
    MEDIUM("medium", "sans-serif-medium"),
    CONDENSED("condensed", "sans-serif-condensed"),
    SERIF("serif", "serif"),
    MONO("mono", "monospace");

    companion object {
        fun of(key: String?): Font = values().firstOrNull { it.key == key } ?: DEFAULT
    }
}

/** Multiplier for the text sizes on cards. */
enum class TextSize(val key: String, val scale: Float) {
    NORMAL("normal", 1.0f), LARGE("large", 1.15f), XLARGE("xlarge", 1.3f);

    companion object {
        fun of(key: String?): TextSize = values().firstOrNull { it.key == key } ?: NORMAL
    }
}

/** Largest app icon on a shortcuts card. */
enum class IconSize(val key: String, val dp: Int) {
    SMALL("small", 56), MEDIUM("medium", 72), LARGE("large", 88);

    companion object {
        fun of(key: String?): IconSize = values().firstOrNull { it.key == key } ?: MEDIUM
    }
}

enum class IconShape(val key: String) {
    ORIGINAL("original"), ROUND("round"), SQUIRCLE("squircle"), SQUARE("square");

    companion object {
        fun of(key: String?): IconShape = values().firstOrNull { it.key == key } ?: ORIGINAL
    }
}

/**
 * The global look: card corners, glow, shadow, fonts, text size and icon settings. Fed from [Prefs] (every
 * setter and the first load call [load]); the home screen reads it when it builds its views, and rebuilds
 * when [signature] changes. Every default is the v0.4 look.
 */
object Style {
    @Volatile var corner = Corner.MEDIUM
    @Volatile var glow = false
    @Volatile var shadow = false
    @Volatile var font = Font.DEFAULT
    @Volatile var textSize = TextSize.NORMAL
    @Volatile var iconSize = IconSize.MEDIUM
    @Volatile var iconShape = IconShape.ORIGINAL
    @Volatile var showLabels = true
    @Volatile var iconPack = ""

    /** Changes whenever any field changes. */
    fun signature(): String =
        listOf(corner.key, glow, shadow, font.key, textSize.key, iconSize.key, iconShape.key, showLabels, iconPack).joinToString("|")

    /** [default] with the chosen font family (bold/italic kept); [default] itself for the Default font. */
    fun typeface(default: Typeface?): Typeface? {
        val family = font.family ?: return default
        return Typeface.create(family, default?.style ?: Typeface.NORMAL)
    }

    /** [base] sp scaled by the text size, in pixels. */
    fun sp(ctx: Context, base: Float): Float = ctx.sp(base * textSize.scale)

    fun cornerPx(ctx: Context): Float = ctx.dp(corner.dp.toFloat())

    internal fun load(p: Prefs) {
        try { loadUnsafe(p) } catch (e: RuntimeException) { resetForTest() } // never throw: fall back to the v0.4 look
    }

    private fun loadUnsafe(p: Prefs) {
        corner = p.cardCorner
        glow = p.cardGlow
        shadow = p.cardShadow
        font = p.cardFont
        textSize = p.cardTextSize
        iconSize = p.iconSize
        iconShape = p.iconShape
        showLabels = p.iconLabels
        iconPack = p.iconPack
    }

    fun resetForTest() {
        corner = Corner.MEDIUM
        glow = false
        shadow = false
        font = Font.DEFAULT
        textSize = TextSize.NORMAL
        iconSize = IconSize.MEDIUM
        iconShape = IconShape.ORIGINAL
        showLabels = true
        iconPack = ""
    }
}
