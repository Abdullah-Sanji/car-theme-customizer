package app.songhome.launcher.layout

object LayoutEngine {

    fun overlaps(a: Card, b: Card): Boolean =
        a.col < b.col + b.w && b.col < a.col + a.w &&
            a.row < b.row + b.h && b.row < a.row + a.h

    /** Clamps the card inside the grid; overlap or unknown id returns [l] unchanged. */
    fun move(l: HomeLayout, id: String, col: Int, row: Int, g: GridSpec): HomeLayout {
        val card = l.cards.firstOrNull { it.id == id } ?: return l
        val moved = card.copy(
            col = col.coerceIn(0, maxOf(0, g.cols - card.w)),
            row = row.coerceIn(0, maxOf(0, g.rows - card.h)),
        )
        return replace(l, card, moved)
    }

    /** Clamps size to 1..cols-col / 1..rows-row; overlap or unknown id returns [l] unchanged. */
    fun resize(l: HomeLayout, id: String, w: Int, h: Int, g: GridSpec): HomeLayout {
        val card = l.cards.firstOrNull { it.id == id } ?: return l
        val resized = card.copy(
            w = w.coerceIn(1, maxOf(1, g.cols - card.col)),
            h = h.coerceIn(1, maxOf(1, g.rows - card.row)),
        )
        return replace(l, card, resized)
    }

    /** Places a new card at the first free slot (row-major scan), or null if none fits. */
    fun add(l: HomeLayout, type: CardType, g: GridSpec, newId: String): HomeLayout? {
        val (w, h) = if (type == CardType.SHORTCUTS) 2 to 1 else 2 to 2
        for (row in 0..g.rows - h) {
            for (col in 0..g.cols - w) {
                val c = Card(newId, type, col, row, w, h)
                if (l.cards.none { overlaps(it, c) }) return l.copy(cards = l.cards + c)
            }
        }
        return null
    }

    fun remove(l: HomeLayout, id: String): HomeLayout =
        if (l.cards.any { it.id == id }) l.copy(cards = l.cards.filter { it.id != id }) else l

    private fun replace(l: HomeLayout, old: Card, new: Card): HomeLayout {
        if (new == old) return l
        if (l.cards.any { it.id != old.id && overlaps(it, new) }) return l
        return l.copy(cards = l.cards.map { if (it.id == old.id) new else it })
    }
}
