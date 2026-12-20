package app.songhome.launcher.apps

import app.songhome.launcher.ui.IconShape
import app.songhome.launcher.ui.Style

/** The icon look that goes into the icon cache key: shape and icon pack. */
data class IconStyle(val shape: IconShape, val pack: String) {
    val key: String get() = "${shape.key}|$pack"

    companion object {
        fun current(): IconStyle = IconStyle(Style.iconShape, Style.iconPack)
    }
}
