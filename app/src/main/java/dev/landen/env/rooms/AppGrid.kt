package dev.landen.env.rooms

import java.net.URLDecoder
import java.net.URLEncoder

/** What sits in a spot of the Apps room: an app icon, a folder of apps or an Android widget. */
sealed interface GridThing {
    /** [key] is the launcher's app key ("package/activity#user"). */
    data class App(val key: String) : GridThing

    /** [id] is the widget id Android gave this app's widget host. */
    data class Widget(val id: Int) : GridThing

    /** A few apps in one spot. [id] stays the same however it's renamed or filled. */
    data class Folder(val id: String, val name: String, val apps: List<String>) : GridThing
}

data class GridItem(val thing: GridThing, val col: Int, val row: Int, val w: Int = 1, val h: Int = 1) {
    val id: String
        get() = when (thing) {
            is GridThing.App -> "a:${thing.key}"
            is GridThing.Widget -> "w:${thing.id}"
            is GridThing.Folder -> "f:${thing.id}"
        }

    fun overlaps(c: Int, r: Int, cw: Int, ch: Int): Boolean = col < c + cw && c < col + w && row < r + ch && r < row + h
}

/**
 * The Apps room: a grid like a normal home screen, [COLUMNS] wide and as tall as it needs.
 * Apps and folders take one spot; widgets take as many as you size them to. Pure, so it's unit tested.
 */
data class AppGrid(val items: List<GridItem> = emptyList()) {
    val rows: Int get() = items.maxOfOrNull { it.row + it.h } ?: 0

    fun item(id: String): GridItem? = items.firstOrNull { it.id == id }

    fun has(thing: GridThing): Boolean = items.any { it.thing == thing }

    /** Every app that's somewhere in the room, on its own or in a folder. */
    val appKeys: Set<String> get() = items.flatMap { i ->
        when (val t = i.thing) {
            is GridThing.App -> listOf(t.key)
            is GridThing.Folder -> t.apps
            is GridThing.Widget -> emptyList()
        }
    }.toSet()

    fun folder(id: String): GridThing.Folder? = items.firstNotNullOfOrNull { (it.thing as? GridThing.Folder)?.takeIf { f -> f.id == id } }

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

    private fun setFolder(f: GridThing.Folder): AppGrid = copy(items = items.map { if ((it.thing as? GridThing.Folder)?.id == f.id) it.copy(thing = f) else it })

    /** A new folder in the first free spot. */
    fun addFolder(name: String, apps: List<String> = emptyList()): AppGrid {
        val taken = items.mapNotNull { (it.thing as? GridThing.Folder)?.id?.toIntOrNull() }
        return add(GridThing.Folder(((taken.maxOrNull() ?: 0) + 1).toString(), cleanName(name), apps.distinct()))
    }

    fun rename(folderId: String, name: String): AppGrid = folder(folderId)?.let { setFolder(it.copy(name = cleanName(name))) } ?: this

    /** Puts an app in a folder. If it sat on its own (or in another folder), it moves. */
    fun putIn(folderId: String, key: String): AppGrid {
        val f = folder(folderId) ?: return this
        if (key in f.apps) return this
        return takeAway(key).let { g -> g.setFolder(g.folder(folderId)!!.let { it.copy(apps = it.apps + key) }) }
    }

    /** Takes an app out of a folder and puts it in the next free spot. */
    fun takeOut(folderId: String, key: String): AppGrid {
        val f = folder(folderId)?.takeIf { key in it.apps } ?: return this
        return setFolder(f.copy(apps = f.apps - key)).add(GridThing.App(key))
    }

    /** Wherever the app is, it isn't there any more. */
    fun takeAway(key: String): AppGrid = copy(
        items = items.filterNot { it.thing == GridThing.App(key) }
            .map { i -> (i.thing as? GridThing.Folder)?.takeIf { key in it.apps }?.let { i.copy(thing = it.copy(apps = it.apps - key)) } ?: i },
    )

    /**
     * Moves a thing so its top-left lands on [col],[row]. An app let go on a folder goes into it.
     * Two single-spot things swap. Anything else that doesn't fit leaves the grid as it was.
     */
    fun move(id: String, col: Int, row: Int): AppGrid {
        val it0 = item(id) ?: return this
        val c = col.coerceIn(0, COLUMNS - it0.w)
        val r = row.coerceAtLeast(0)
        val app = it0.thing as? GridThing.App
        val folder = items.firstOrNull { it.col == c && it.row == r }?.thing as? GridThing.Folder
        if (app != null && folder != null) return putIn(folder.id, app.key)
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
        items = items.mapNotNull { i ->
            when (val t = i.thing) {
                is GridThing.App -> i.takeIf { app(t.key) }
                is GridThing.Widget -> i.takeIf { widget(t.id) }
                is GridThing.Folder -> {
                    val left = t.apps.filter(app)
                    // A folder you're still filling stays; one whose apps are all gone doesn't.
                    if (left.size == t.apps.size) i else if (left.isEmpty()) null else i.copy(thing = t.copy(apps = left))
                }
            }
        },
    )

    val widgetIds: Set<Int> get() = items.mapNotNull { (it.thing as? GridThing.Widget)?.id }.toSet()

    /**
     * One line per thing: "a|key|col,row,w,h", "w|id|col,row,w,h" or "f|id,name,key,key|col,row,w,h"
     * (the name is URL-encoded, so nothing you type can break the line). Older versions skip the folders.
     */
    fun encode(): String = items.joinToString("\n") { i ->
        val head = when (val t = i.thing) {
            is GridThing.App -> "a|${t.key}"
            is GridThing.Widget -> "w|${t.id}"
            is GridThing.Folder -> "f|" + (listOf(t.id, URLEncoder.encode(t.name, "UTF-8")) + t.apps).joinToString(",")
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
                    "f" -> folderFrom(parts[1], grid.appKeys)
                    else -> null
                } ?: continue
                if (grid.has(thing) || (thing is GridThing.App && thing.key in grid.appKeys)) continue
                val n = parts[2].split(',').mapNotNull { it.trim().toIntOrNull() }
                if (n.size != 4) continue
                val (c, r, w, h) = n
                val cw = if (thing !is GridThing.Widget) 1 else w.coerceIn(1, COLUMNS)
                val ch = if (thing !is GridThing.Widget) 1 else h.coerceIn(1, MAX_SPAN)
                grid = if (r in 0..500 && grid.fits(c, r, cw, ch)) grid.copy(items = grid.items + GridItem(thing, c, r, cw, ch)) else grid.add(thing, cw, ch)
            }
            return grid
        }

        private fun folderFrom(s: String, placed: Set<String>): GridThing.Folder? {
            val p = s.split(',')
            val id = p[0].takeIf { it.toIntOrNull() != null } ?: return null
            val name = runCatching { URLDecoder.decode(p.getOrElse(1) { "" }, "UTF-8") }.getOrDefault("")
            return GridThing.Folder(id, cleanName(name), p.drop(2).filter { it.isNotBlank() && it.length <= 300 && it !in placed }.distinct())
        }

        private fun cleanName(s: String) = s.replace('\n', ' ').trim().take(24).trim().ifBlank { "Folder" }
    }
}
