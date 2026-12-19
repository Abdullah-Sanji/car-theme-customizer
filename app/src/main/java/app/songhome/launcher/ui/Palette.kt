package app.songhome.launcher.ui

import android.graphics.Color

/** Every colour the home screen uses. [accent] is read at bind time (Task 9 makes it configurable). */
object Palette {
    @Volatile
    var accent: Int = 0xFF3D8BFF.toInt()

    val background: Int = Color.parseColor("#0E1116")
    val card: Int = Color.parseColor("#1A1F27")
    val dock: Int = Color.parseColor("#151A21")
    val placeholder: Int = Color.parseColor("#242A33")
    val textPrimary: Int = Color.parseColor("#F2F2F2")
    val textSecondary: Int = Color.parseColor("#9AA4B2")
    val ripple: Int = 0x33FFFFFF
}
