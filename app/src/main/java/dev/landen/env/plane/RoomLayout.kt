package dev.landen.env.plane

import kotlin.math.abs

/** A spot on the map: columns grow to the right, rows grow downward. */
data class Cell(val col: Int, val row: Int)

/**
 * Where each room sits on the map. You can move rooms around in the zoomed-out view and add the
 * optional ones (Notes, Apps, Alarms) from Settings → Rooms. Home always stays in the
 * middle at (0, 0). Plain Kotlin, saved as one short line in Settings.
 *
 * The default:
 *
 *              Review     Feed
 *              Plans      Home      Feedback
 *              Notes      Search    Alarms
 */
data class RoomLayout(private val cells: Map<Room, Cell>) {

    /** Rooms on the map, in a fixed order. */
    val rooms: List<Room> get() = Room.entries.filter { it in cells }

    fun cell(room: Room): Cell? = cells[room]
    fun has(room: Room): Boolean = room in cells
    fun at(col: Int, row: Int): Room? = cells.entries.firstOrNull { it.value.col == col && it.value.row == row }?.key
    fun at(cell: Cell): Room? = at(cell.col, cell.row)

    /** A room's column and row, or Home's spot for a room that isn't on the map. */
    fun col(room: Room): Int = cells[room]?.col ?: 0
    fun row(room: Room): Int = cells[room]?.row ?: 0

    val minCol: Int get() = cells.values.minOf { it.col }
    val maxCol: Int get() = cells.values.maxOf { it.col }
    val minRow: Int get() = cells.values.minOf { it.row }
    val maxRow: Int get() = cells.values.maxOf { it.row }

    /**
     * Moves [room] to [to]. If another room sits there, the two swap. Home doesn't move, nothing
     * can take Home's spot, and the map stays within five columns and five rows.
     * Returns null when the move isn't allowed.
     */
    fun move(room: Room, to: Cell): RoomLayout? {
        if (room == Room.Home || !inRange(to)) return null
        val from = cells[room] ?: return null
        if (from == to) return this
        val other = at(to)
        if (other == Room.Home) return null
        val next = cells.toMutableMap()
        next[room] = to
        if (other != null) next[other] = from
        return RoomLayout(next)
    }

    /** Puts an optional room on the map, in the free spot closest to Home. Null when there's no room left. */
    fun show(room: Room): RoomLayout? {
        if (has(room)) return this
        val spot = firstFree() ?: return null
        return RoomLayout(cells + (room to spot))
    }

    /** Takes an optional room off the map (the main rooms always stay). */
    fun hide(room: Room): RoomLayout = if (!room.optional) this else RoomLayout(cells - room).joined()

    /**
     * Every room within reach: one that a removed room leaves on its own, with nothing next to it to
     * swipe to, moves to the nearest free spot beside the others. Everything else stays put.
     */
    private fun joined(): RoomLayout {
        val next = cells.toMutableMap()
        while (true) {
            val near = hashSetOf(Cell(0, 0))
            do {
                val more = next.values.filter { it !in near && near.any { n -> touches(n, it) } }
                near += more
            } while (more.isNotEmpty())
            val (room, spot) = next.entries.firstOrNull { it.value !in near } ?: return RoomLayout(next)
            next[room] = ALL_CELLS.filter { c -> c !in next.values && near.any { touches(it, c) } }
                .minBy { (it.col - spot.col) * (it.col - spot.col) + (it.row - spot.row) * (it.row - spot.row) }
        }
    }

    /** The free spot nearest Home: the ring around Home first (straight before diagonal), then the outer ring. */
    fun firstFree(): Cell? = ALL_CELLS.firstOrNull { at(it) == null }

    fun encode(): String = rooms.filter { it != Room.Home }.joinToString(";") { r -> "${r.name}:${col(r)},${row(r)}" }

    companion object {
        const val MIN = -2
        const val MAX = 2

        /** Rooms that used to be on the map: the calendar lives in Plans now, music and weather open on Home. */
        private val GONE = setOf("Calendar", "Music", "Weather")

        private fun touches(a: Cell, b: Cell) = a != b && abs(a.col - b.col) <= 1 && abs(a.row - b.row) <= 1

        fun inRange(c: Cell): Boolean = c.col in MIN..MAX && c.row in MIN..MAX

        /** Every spot on the map, nearest Home first. */
        val ALL_CELLS: List<Cell> = (MIN..MAX).flatMap { c -> (MIN..MAX).map { r -> Cell(c, r) } }
            .sortedWith(compareBy<Cell>({ maxOf(abs(it.col), abs(it.row)) }, { abs(it.col) + abs(it.row) }, { it.row }, { it.col }))

        val DEFAULT = RoomLayout(
            mapOf(
                Room.Home to Cell(0, 0),
                Room.Feed to Cell(0, -1),
                Room.Search to Cell(0, 1),
                Room.Todo to Cell(-1, 0),
                Room.Feedback to Cell(1, 0),
                Room.Review to Cell(-1, -1),
                Room.Notes to Cell(-1, 1),
                Room.Alarms to Cell(1, 1),
            ),
        )

        /**
         * Reads a saved layout. Anything broken falls back safely: Home is always at (0, 0), each
         * spot holds one room, and a main room that's missing goes back to its usual spot (or the
         * nearest free one). Rooms that no longer exist drop out. An empty or unreadable line gives the default.
         */
        fun decode(s: String?): RoomLayout {
            if (s.isNullOrBlank()) return DEFAULT
            val cells = linkedMapOf(Room.Home to Cell(0, 0))
            var lost = false
            for (part in s.split(';')) {
                val name = part.substringBefore(':').trim()
                if (name in GONE) lost = true
                val room = Room.entries.firstOrNull { it.name == name } ?: continue
                if (room == Room.Home || room in cells) continue
                val nums = part.substringAfter(':', "").split(',').mapNotNull { it.trim().toIntOrNull() }
                if (nums.size != 2) continue
                val c = Cell(nums[0], nums[1])
                if (!inRange(c) || cells.values.contains(c)) continue
                cells[room] = c
            }
            for (room in Room.entries.filter { !it.optional && it !in cells }) {
                val usual = DEFAULT.cell(room)!!
                cells[room] = if (!cells.values.contains(usual)) usual else ALL_CELLS.first { it !in cells.values }
            }
            return RoomLayout(cells).let { if (lost) it.joined() else it }
        }
    }
}
