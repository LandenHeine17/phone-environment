package dev.landen.env.plane

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Moving rooms around in the zoomed-out view: frame by frame, no bubble ever jumps. */
class MovingRoomsTest {
    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(Dispatchers.Unconfined + Job() + clock)
    private var time = 0L
    private val saved = ArrayList<RoomLayout>()
    private val camera = PlaneCamera(scope).apply {
        width = 1080f
        height = 2340f
        density = 3f
        onLayoutChange = { saved += it }
    }
    private val rooms = RoomLayout.DEFAULT.rooms

    @After fun tearDown() = scope.cancel()

    private fun frame() {
        time += 16_000_000L
        clock.sendFrame(time)
    }

    private fun at(room: Room) = camera.center(room, camera.view)

    /** Runs [n] frames and fails if any bubble's center moves more than [most] px in one of them. */
    private fun smoothly(n: Int, most: Float, what: String) = repeat(n) {
        val before = rooms.associateWith(::at)
        frame()
        rooms.forEach { r -> assertTrue("$what: $r moved ${(at(r) - before.getValue(r)).getDistance()} px in one frame", (at(r) - before.getValue(r)).getDistance() <= most) }
    }

    private fun open() {
        camera.openOverview()
        repeat(120) { frame() }
        assertEquals(1f, camera.overview, 0.001f)
    }

    private fun screen(room: Room) = at(room) + Offset(camera.width / 2f, camera.height / 2f)

    @Test
    fun aBubbleStaysPutWhenYouPickItUpOffCenter() {
        open()
        val before = at(Room.Todo)
        val finger = screen(Room.Todo) + Offset(60f, -90f)
        assertTrue(camera.pickUp(Room.Todo, finger))
        assertEquals(before.x, at(Room.Todo).x, 0.5f)
        assertEquals(before.y, at(Room.Todo).y, 0.5f)
        smoothly(60, 45f, "picked up")
        // It follows the finger exactly.
        val held = at(Room.Todo)
        camera.moveTo(finger + Offset(40f, 25f))
        assertEquals(held.x + 40f, at(Room.Todo).x, 0.5f)
        assertEquals(held.y + 25f, at(Room.Todo).y, 0.5f)
    }

    @Test
    fun zoomedOutTheRoomsAreBuiltOneByOne() {
        assertEquals(setOf(Room.Home), camera.composed)
        open()
        var n = 1
        while (camera.buildNext()) { n++; assertEquals("one more each time", n, camera.composed.size) }
        assertEquals(rooms.toSet(), camera.composed)
        camera.forgetBuilt()
        assertEquals(setOf(Room.Home), camera.composed)
    }

    @Test
    fun theZoomedOutMapStaysAboveTheHintAndBelowTheClock() {
        open()
        val half = camera.view.zoom * camera.height / 2f
        val lowest = rooms.maxOf { screen(it).y } + half
        val highest = rooms.minOf { screen(it).y } - half
        assertTrue("a name under the last row would touch the hint: $lowest", lowest < camera.height * 0.85f)
        assertTrue("the first row would touch the clock: $highest", highest > camera.height * 0.05f)
        rooms.forEach { r ->
            val s = screen(r)
            assertEquals(RoomLayout.DEFAULT.cell(r), Bubbles.cellAt(s.x, s.y, camera.view, camera.width, camera.height))
        }
    }

    @Test
    fun lettingGoGlidesIntoPlaceAndTheOtherRoomMakesWay() {
        open()
        val todo = RoomLayout.DEFAULT.cell(Room.Todo)!!
        val feed = RoomLayout.DEFAULT.cell(Room.Feed)!!
        val finger = screen(Room.Todo) + Offset(50f, 30f)
        camera.pickUp(Room.Todo, finger)
        repeat(60) { frame() }
        // Drag it over the Feed in steps, like a finger would.
        val goal = screen(Room.Feed) + Offset(10f, 10f)
        repeat(20) { i ->
            camera.moveTo(finger + (goal - finger) * ((i + 1) / 20f))
            frame()
        }
        val beforeDrop = rooms.associateWith(::at)
        camera.drop()
        rooms.forEach { r -> assertEquals("$r at the moment you let go", 0f, (at(r) - beforeDrop.getValue(r)).getDistance(), 1f) }
        smoothly(120, 60f, "after letting go")
        assertEquals(feed, camera.layout.cell(Room.Todo))
        assertEquals(todo, camera.layout.cell(Room.Feed))
        assertEquals("saved once", 1, saved.size)
        rooms.forEach { r ->
            val (ox, oy) = Bubbles.offset(r, camera.layout, camera.view, camera.width, camera.height)
            assertEquals("$r ends on its spot", 0f, (at(r) - Offset(ox, oy)).getDistance(), 1f)
        }
    }

    @Test
    fun lettingGoOverHomePutsItBackSmoothly() {
        open()
        val finger = screen(Room.Todo)
        camera.pickUp(Room.Todo, finger)
        repeat(60) { frame() }
        camera.moveTo(screen(Room.Home))
        camera.drop()
        smoothly(120, 60f, "back where it was")
        assertEquals(RoomLayout.DEFAULT, camera.layout)
        assertTrue(saved.isEmpty())
        assertEquals(null, camera.onTop)
    }
}
