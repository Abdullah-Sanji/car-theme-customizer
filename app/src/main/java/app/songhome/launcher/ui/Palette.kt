package app.songhome.launcher.ui

import android.graphics.Color

/** Every colour the home screen uses. [accent] is read at bind time (Task 9 makes it configurable). */
object Palette {
    @Volatile
    var accent: Int = 0xFF3D8BFF.toInt()

    /** Alpha (0..255) of card and dock surfaces; set from Prefs.cardTransparency. Backgrounds only, never views. */
    @Volatile
    var cardAlpha: Int = alphaForTransparency(25)

    fun alphaForTransparency(percent: Int): Int =
        Math.round(255f * (100 - percent.coerceIn(0, 90)) / 100f)

    private fun withAlpha(c: Int, a: Int): Int = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    /** Card surface colour with [cardAlpha] applied. */
    fun cardColor(): Int = withAlpha(card, cardAlpha)

    /** Dock bar colour with [cardAlpha] applied. */
    fun dockColor(): Int = withAlpha(dock, cardAlpha)

    val background: Int = Color.parseColor("#0E1116")
    val card: Int = Color.parseColor("#1A1F27")
    val dock: Int = Color.parseColor("#151A21")
    val placeholder: Int = Color.parseColor("#242A33")
    val textPrimary: Int = Color.parseColor("#F2F2F2")
    val textSecondary: Int = Color.parseColor("#9AA4B2")
    val ripple: Int = 0x33FFFFFF
}
