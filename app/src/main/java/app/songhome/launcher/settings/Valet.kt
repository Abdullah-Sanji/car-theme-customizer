package app.songhome.launcher.settings

import android.content.Context
import app.songhome.launcher.apps.Folders
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType

/**
 * Valet mode: while it is on, the apps and card types chosen in Settings → Personal are left out of Home, the dock, the
 * app list, shortcut cards and widgets, and the layout is locked ([Lock.isLocked]). Nothing is deleted: hidden cards stay
 * in the layout file (they are only not built) and hidden widget ids are never released. Settings, its safety rows,
 * the dock's fixed buttons and every rescue path are never affected, and Song Home itself is never hidden.
 * Reads only the cached [Prefs]: before they are loaded, valet is inactive. Safe on any thread.
 */
object Valet {
    const val VALET_ON = "Valet mode is on"

    /** The card types the driver can hide, in Settings order, with their labels. */
    val CARD_CHOICES: List<Pair<CardType, String>> = listOf(
        CardType.CONTACTS to "Favourite people",
        CardType.PHOTOS to "Photo frame",
        CardType.NOTE to "Sticky note",
        CardType.GREETING to "Greeting",
        CardType.PLACES to "Destinations",
        CardType.WIDGET to "Widgets",
        CardType.SHORTCUTS to "Shortcuts",
        CardType.SOURCES to "Music apps",
    )

    fun active(ctx: Context): Boolean = Prefs.get(ctx)?.valetOn == true

    fun hidesPackage(ctx: Context, pkg: String): Boolean {
        val p = Prefs.get(ctx) ?: return false
        return p.valetOn && pkg != ctx.packageName && pkg in p.valetApps
    }

    /** [flat] is "package/Activity" or "folder:<id>" (hidden when every member is hidden). */
    fun hidesComponent(ctx: Context, flat: String): Boolean {
        val p = Prefs.get(ctx) ?: return false
        if (!p.valetOn) return false
        val folderId = Folders.idOf(flat)
        if (folderId != null) {
            val members = Folders.find(folderId)?.apps ?: return false
            return members.isNotEmpty() && members.all { hidesComponent(ctx, it) }
        }
        val pkg = flat.substringBefore('/', "")
        return pkg.isNotEmpty() && pkg != ctx.packageName && pkg in p.valetApps
    }

    fun hidesCard(ctx: Context, card: Card): Boolean {
        val p = Prefs.get(ctx) ?: return false
        if (!p.valetOn) return false
        if (card.type.name in p.valetCards) return true
        return card.type == CardType.WIDGET && card.provider.isNotEmpty() && hidesComponent(ctx, card.provider)
    }
}
