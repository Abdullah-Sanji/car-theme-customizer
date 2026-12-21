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

    fun defaultW(type: CardType): Int = when (type) {
        CardType.CONTACTS, CardType.SOURCES -> 3
        CardType.GREETING, CardType.QUOTE -> 4
        else -> 2
    }

    fun defaultH(type: CardType): Int = when (type) {
        CardType.SHORTCUTS, CardType.PLACES, CardType.CONTACTS, CardType.NOTE,
        CardType.GREETING, CardType.QUOTE, CardType.SOURCES -> 1
        else -> 2
    }

    fun defaultSize(type: CardType): Pair<Int, Int> = defaultW(type) to defaultH(type)

    /** Places a new card at the first free slot (row-major scan), or null if none fits. */
    fun add(
        l: HomeLayout, type: CardType, g: GridSpec, newId: String,
        w: Int = defaultW(type), h: Int = defaultH(type),
    ): HomeLayout? {
        if (l.cards.any { it.id == newId }) return null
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

    /** True if every card fits the grid with size >= 1, no two overlap, and ids are unique. */
    fun isValid(l: HomeLayout, g: GridSpec): Boolean {
        if (l.cards.map { it.id }.toSet().size != l.cards.size) return false
        for (c in l.cards) {
            if (c.w < 1 || c.h < 1 || c.col < 0 || c.row < 0) return false
            if (c.col + c.w > g.cols || c.row + c.h > g.rows) return false
        }
        for (i in l.cards.indices) for (j in i + 1 until l.cards.size) {
            if (overlaps(l.cards[i], l.cards[j])) return false
        }
        return true
    }

    private fun replace(l: HomeLayout, old: Card, new: Card): HomeLayout {
        if (new == old) return l
        if (l.cards.any { it.id != old.id && overlaps(it, new) }) return l
        return l.copy(cards = l.cards.map { if (it.id == old.id) new else it })
    }
}
