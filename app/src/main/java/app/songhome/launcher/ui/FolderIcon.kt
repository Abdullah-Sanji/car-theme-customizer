package app.songhome.launcher.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import app.songhome.launcher.apps.AppCatalog

/** The tile picture of a folder: a rounded square with up to four member icons in a 2×2 grid. */
object FolderIcon {
    /** Cache key; changes with the members, the size and the icon look. */
    fun cacheKey(apps: List<String>, sizePx: Int, styleKey: String): String =
        "folder:" + apps.joinToString() + "@" + sizePx + "#" + styleKey

    /** Draws the icon. Loads member icons, so call it off the main thread only. */
    fun compose(catalog: AppCatalog, apps: List<String>, sizePx: Int): Bitmap {
        val size = maxOf(1, sizePx)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.placeholder }
        val r = size * 0.22f
        c.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), r, r, paint)
        val pad = size * 0.1f
        val gap = size * 0.06f
        val cell = ((size - 2 * pad - gap) / 2f).toInt().coerceAtLeast(1)
        apps.take(4).forEachIndexed { i, component ->
            val icon = try { catalog.iconBlocking(component, cell) } catch (e: RuntimeException) { null } ?: return@forEachIndexed
            val x = pad + (i % 2) * (cell + gap)
            val y = pad + (i / 2) * (cell + gap)
            c.drawBitmap(icon, null, RectF(x, y, x + cell, y + cell), null)
        }
        return bmp
    }
}
