package dev.landen.env.rooms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AppGridTest {
    private fun app(n: Int) = GridThing.App("pkg$n/.Main#0")

    @Test
    fun appsFillRowsLeftToRight() {
        var g = AppGrid()
        for (i in 0 until 6) g = g.add(app(i))
        assertEquals(listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0, 0 to 1, 1 to 1), g.items.map { it.col to it.row })
        assertEquals(2, g.rows)
        assertSame(g, g.add(app(0)))
    }

    @Test
    fun aWidgetTakesTheFirstSpotBigEnough() {
        var g = AppGrid().add(app(0)).add(app(1)).add(app(2))
        g = g.add(GridThing.Widget(7), w = 4, h = 2)
        val w = g.item("w:7")!!
        assertEquals(0 to 1, w.col to w.row)
        assertEquals(3, g.rows)
        assertTrue(g.fits(0, 3, 1, 1))
        assertFalse(g.fits(3, 2, 1, 1))
        assertFalse(g.fits(0, 1, 1, 1))
    }

    @Test
    fun movingOntoAnAppSwapsAndOntoAWidgetDoesNothing() {
        var g = AppGrid().add(app(0)).add(app(1)).add(GridThing.Widget(3), 2, 2)
        g = g.move("a:pkg0/.Main#0", 1, 0)
        assertEquals(1 to 0, g.item("a:pkg0/.Main#0")!!.let { it.col to it.row })
        assertEquals(0 to 0, g.item("a:pkg1/.Main#0")!!.let { it.col to it.row })
        val before = g
        assertSame(before, g.move("a:pkg0/.Main#0", 2, 0))
        g = g.move("w:3", 0, 3)
        assertEquals(0 to 3, g.item("w:3")!!.let { it.col to it.row })
    }

    @Test
    fun resizeStaysInsideAndNeverCovers() {
        var g = AppGrid().add(GridThing.Widget(1), 2, 2).add(app(9))
        assertEquals(2 to 0, g.item("a:pkg9/.Main#0")!!.let { it.col to it.row })
        assertSame(g, g.resize("w:1", 3, 2))
        g = g.resize("w:1", 2, 3)
        assertEquals(2 to 3, g.item("w:1")!!.let { it.w to it.h })
        assertSame(g, g.resize("a:pkg9/.Main#0", 2, 2))
        g = g.resize("w:1", 9, 99)
        assertTrue(g.item("w:1")!!.h <= AppGrid.MAX_SPAN)
    }

    @Test
    fun roundTripsAndRepairsDamage() {
        val g = AppGrid().add(app(0)).add(GridThing.Widget(5), 4, 2).add(app(1))
        assertEquals(g, AppGrid.decode(g.encode()))
        val bad = "a|x/.A#0|0,0,1,1\na|y/.B#0|0,0,1,1\nw|oops|0,0,1,1\nnonsense\nw|4|3,0,4,9"
        val d = AppGrid.decode(bad)
        assertEquals(3, d.items.size)
        assertTrue(d.items.all { i -> d.items.none { o -> o !== i && o.overlaps(i.col, i.row, i.w, i.h) } })
        assertTrue(d.items.all { it.col + it.w <= AppGrid.COLUMNS })
        assertEquals(AppGrid(), AppGrid.decode(null))
    }

    @Test
    fun goneThingsAreDropped() {
        val g = AppGrid().add(app(0)).add(GridThing.Widget(2)).keepOnly(app = { false }, widget = { it == 2 })
        assertEquals(listOf("w:2"), g.items.map { it.id })
    }

    // --- Folders ---

    private fun g3() = AppGrid().add(app(0)).add(app(1)).addFolder("Chat", listOf("pkg5/.Main#0"))

    @Test
    fun anAppLetGoOnAFolderGoesInAndCanComeOut() {
        val folder = g3().items.last()
        val g = g3().move("a:pkg0/.Main#0", folder.col, folder.row)
        assertEquals(listOf("pkg5/.Main#0", "pkg0/.Main#0"), g.folder("1")!!.apps)
        assertFalse(g.has(app(0)))
        assertEquals("one place each", 3, g.appKeys.size)
        val out = g.takeOut("1", "pkg5/.Main#0")
        assertTrue(out.has(GridThing.App("pkg5/.Main#0")))
        assertEquals(listOf("pkg0/.Main#0"), out.folder("1")!!.apps)
        // A folder on a folder swaps, it never swallows it.
        val two = g3().addFolder("Games")
        val b = two.items.last()
        assertEquals(b.col to b.row, two.move("f:1", b.col, b.row).item("f:1")!!.let { it.col to it.row })
    }

    @Test
    fun foldersSurviveSavingWhateverTheyAreCalled() {
        val g = g3().rename("1", "Group | chats, 100% & \n more").add(app(7))
        val back = AppGrid.decode(g.encode())
        assertEquals(g, back)
        assertTrue(back.folder("1")!!.name.startsWith("Group | chats, 100% &"))
    }

    @Test
    fun gridsSavedBeforeFoldersLoadTheSame() {
        val old = "a|com.a/.Main#0|0,0,1,1\nw|12|0,1,4,2\na|com.b/.Main#0|1,0,1,1"
        assertEquals(old, AppGrid.decode(old).encode())
    }

    @Test
    fun anUninstalledAppLeavesItsFolder() {
        val g = AppGrid().addFolder("Chat", listOf("a/.M#0", "b/.M#0")).addFolder("Games", listOf("c/.M#0")).addFolder("New")
        val left = g.keepOnly(app = { it == "a/.M#0" }, widget = { true })
        assertEquals(listOf("Chat", "New"), left.items.map { (it.thing as GridThing.Folder).name })
        assertEquals(listOf("a/.M#0"), left.folder("1")!!.apps)
    }
}
