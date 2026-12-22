package dev.landen.env.rooms

/** What sits in a spot of the Apps room: an app icon or an Android widget. */
sealed interface GridThing {
    /** [key] is the launcher's app key ("package/activity#user"). */
    data class App(val key: String) : GridThing

    /** [id] is the widget id Android gave this app's widget host. */
    data class Widget(val id: Int) : GridThing
}

data class GridItem(val thing: GridThing, val col: Int, val row: Int, val w: Int = 1, val h: Int = 1) {
    val id: String
        get() = when (thing) {
            is GridThing.App -> "a:${thing.key}"
            is GridThing.Widget -> "w:${thing.id}"
        }

    fun overlaps(c: Int, r: Int, cw: Int, ch: Int): Boolean = col < c + cw && c < col + w && row < r + ch && r < row + h
}

/**
 * The Apps room: a grid like a normal home screen, [COLUMNS] wide and as tall as it needs.
 * Apps take one spot; widgets take as many as you size them to. Pure, so it's unit tested.
 */
data class AppGrid(val items: List<GridItem> = emptyList()) {
    val rows: Int get() = items.maxOfOrNull { it.row + it.h } ?: 0

    fun item(id: String): GridItem? = items.firstOrNull { it.id == id }

    fun has(thing: GridThing): Boolean = items.any { it.thing == thing }

    fun fits(col: Int, row: Int, w: Int, h: Int, ignore: String? = null): Boolean =
        col >= 0 && row >= 0 && w >= 1 && h >= 1 && col + w <= COLUMNS && h <= MAX_SPAN &&
            items.none { it.id != ignore && it.overlaps(col, row, w, h) }

    /** The first spot, reading left to right, top to bottom, where a [w]×[h] thing fits. */
    fun firstFree(w: Int, h: Int): Pair<Int, Int> {
        var row = 0
        while (true) {
            for (col in 0..(COLUMNS - w)) if (fits(col, row, w, h)) return col to row
            row++
        }
    }

    fun add(thing: GridThing, w: Int = 1, h: Int = 1): AppGrid {
        if (has(thing)) return this
        val cw = w.coerceIn(1, COLUMNS)
        val ch = h.coerceIn(1, MAX_SPAN)
        val (c, r) = firstFree(cw, ch)
        return copy(items = items + GridItem(thing, c, r, cw, ch))
    }

    fun remove(id: String): AppGrid = copy(items = items.filterNot { it.id == id })

    /**
     * Moves a thing so its top-left lands on [col],[row]. If an app sits there and the thing being
     * moved is an app too, the two swap. Anything else that doesn't fit leaves the grid as it was.
     */
    fun move(id: String, col: Int, row: Int): AppGrid {
        val it0 = item(id) ?: return this
        val c = col.coerceIn(0, COLUMNS - it0.w)
        val r = row.coerceAtLeast(0)
        if (c == it0.col && r == it0.row) return this
        if (fits(c, r, it0.w, it0.h, ignore = id)) return copy(items = items.map { if (it.id == id) it.copy(col = c, row = r) else it })
        if (it0.w == 1 && it0.h == 1) {
            val other = items.firstOrNull { it.id != id && it.col == c && it.row == r && it.w == 1 && it.h == 1 }
            if (other != null) {
                return copy(items = items.map {
                    when (it.id) {
                        id -> it.copy(col = c, row = r)
                        other.id -> it.copy(col = it0.col, row = it0.row)
                        else -> it
                    }
                })
            }
        }
        return this
    }

    /** Resizes a widget (apps stay one spot). Sizes that would cover something else are refused. */
    fun resize(id: String, w: Int, h: Int): AppGrid {
        val it0 = item(id) ?: return this
        if (it0.thing !is GridThing.Widget) return this
        val cw = w.coerceIn(1, COLUMNS - it0.col)
        val ch = h.coerceIn(1, MAX_SPAN)
        if (cw == it0.w && ch == it0.h) return this
        return if (fits(it0.col, it0.row, cw, ch, ignore = id)) copy(items = items.map { if (it.id == id) it.copy(w = cw, h = ch) else it }) else this
    }

    /** Drops things that no longer exist (an uninstalled app, a widget Android no longer knows). */
    fun keepOnly(app: (String) -> Boolean, widget: (Int) -> Boolean): AppGrid = copy(
        items = items.filter { i ->
            when (val t = i.thing) {
                is GridThing.App -> app(t.key)
                is GridThing.Widget -> widget(t.id)
            }
        },
    )

    val widgetIds: Set<Int> get() = items.mapNotNull { (it.thing as? GridThing.Widget)?.id }.toSet()

    /** One line per thing: "a|key|col,row,w,h" or "w|id|col,row,w,h". */
    fun encode(): String = items.joinToString("\n") { i ->
        val head = when (val t = i.thing) {
            is GridThing.App -> "a|${t.key}"
            is GridThing.Widget -> "w|${t.id}"
        }
        "$head|${i.col},${i.row},${i.w},${i.h}"
    }

    companion object {
        const val COLUMNS = 4
        const val MAX_SPAN = 6

        /** Never throws. Anything damaged, out of bounds or overlapping is put in the next free spot. */
        fun decode(s: String?): AppGrid {
            if (s.isNullOrBlank()) return AppGrid()
            var grid = AppGrid()
            for (line in s.lines()) {
                val parts = line.split('|')
                if (parts.size != 3) continue
                val thing = when (parts[0]) {
                    "a" -> parts[1].takeIf { it.isNotBlank() && it.length <= 300 }?.let { GridThing.App(it) }
                    "w" -> parts[1].toIntOrNull()?.let { GridThing.Widget(it) }
                    else -> null
                } ?: continue
                if (grid.has(thing)) continue
                val n = parts[2].split(',').mapNotNull { it.trim().toIntOrNull() }
                if (n.size != 4) continue
                val (c, r, w, h) = n
                val cw = if (thing is GridThing.App) 1 else w.coerceIn(1, COLUMNS)
                val ch = if (thing is GridThing.App) 1 else h.coerceIn(1, MAX_SPAN)
                grid = if (r in 0..500 && grid.fits(c, r, cw, ch)) grid.copy(items = grid.items + GridItem(thing, c, r, cw, ch)) else grid.add(thing, cw, ch)
            }
            return grid
        }
    }
}
