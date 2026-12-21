package app.songhome.launcher.ui

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import app.songhome.launcher.R
import app.songhome.launcher.layout.Card
import app.songhome.launcher.layout.CardType

/** The small menu shown by a long-press on a card when "Long-press a card for quick options" is on. */
object QuickOptions {
    val EDIT = R.string.quick_edit_home
    val STYLE = R.string.quick_style
    val EDIT_APPS = R.string.quick_edit_apps
    val EDIT_PLACES = R.string.quick_edit_places
    val EDIT_NOTE = R.string.pill_edit_note
    val EDIT_PEOPLE = R.string.pill_edit_people
    val EDIT_PHOTOS = R.string.pill_edit_photos
    val REMOVE = R.string.quick_remove_card

    interface Actions {
        fun edit()
        fun style(card: Card)
        fun editApps(card: Card)
        fun remove(card: Card)
    }

    /** The menu rows for [card], in order. */
    fun items(card: Card): List<Int> = listOfNotNull(
        EDIT,
        STYLE,
        when (card.type) {
            CardType.SHORTCUTS -> EDIT_APPS
            CardType.PLACES -> EDIT_PLACES
            CardType.NOTE -> EDIT_NOTE
            CardType.CONTACTS -> EDIT_PEOPLE
            CardType.PHOTOS -> EDIT_PHOTOS
            CardType.SOURCES -> EDIT_APPS
            else -> null
        },
        REMOVE,
    )

    /** Builds the popup (not shown); every row closes it, then runs its action. */
    fun build(ctx: Context, card: Card, actions: Actions): PopupWindow {
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(Palette.placeholder, ctx.dp(16f))
            setPadding(0, ctx.dpi(8), 0, ctx.dpi(8))
        }
        val popup = PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        popup.elevation = ctx.dp(8f)
        for (label in items(card)) {
            content.addView(TextView(ctx).apply {
                text = ctx.getString(label)
                setTextColor(Palette.textPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.dpi(32), 0, ctx.dpi(32), 0)
                background = ripple(0f)
                isClickable = true
                setOnClickListener {
                    try { popup.dismiss() } catch (e: RuntimeException) { /* window already gone */ }
                    when (label) {
                        EDIT -> actions.edit()
                        STYLE -> actions.style(card)
                        EDIT_APPS, EDIT_PLACES, EDIT_NOTE, EDIT_PEOPLE, EDIT_PHOTOS -> actions.editApps(card)
                        REMOVE -> actions.remove(card)
                    }
                }
            }, LinearLayout.LayoutParams(ctx.dpi(280), ctx.dpi(72)))
        }
        return popup
    }

    /** Shows the menu for [card] at [anchor]'s (x, y) offset (px, in the anchor's coordinates). */
    fun show(anchor: View, card: Card, actions: Actions, x: Int = anchor.width / 2, y: Int = anchor.height / 2): PopupWindow {
        val popup = build(anchor.context, card, actions)
        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        popup.showAtLocation(anchor, Gravity.NO_GRAVITY, loc[0] + x, loc[1] + y)
        return popup
    }
}
