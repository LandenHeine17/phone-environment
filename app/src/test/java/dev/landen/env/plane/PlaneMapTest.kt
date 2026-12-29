package dev.landen.env.plane

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PlaneMapTest {
    private val d = 3f // S24-ish density
    private val w = 1080f
    private val h = 2340f
    /** The default with the Apps room put top right. */
    private val map = RoomLayout.DEFAULT.show(Room.Apps)!!.move(Room.Apps, Cell(1, -1))!!

    @Test
    fun theMapKeepsTodaysSwipes() {
        // Feed above Home, Search below, Plans left, Feedback right, Review above To-do.
        assertEquals(Room.Feed, PlaneMap.neighbor(map, Room.Home, 0, -1))
        assertEquals(Room.Search, PlaneMap.neighbor(map, Room.Home, 0, 1))
        assertEquals(Room.Todo, PlaneMap.neighbor(map, Room.Home, -1, 0))
        assertEquals(Room.Feedback, PlaneMap.neighbor(map, Room.Home, 1, 0))
        assertEquals(Room.Review, PlaneMap.neighbor(map, Room.Todo, 0, -1))
        assertEquals(Room.Review, PlaneMap.neighbor(map, Room.Home, -1, -1))
    }

    @Test
    fun emptySpotsAreWalls() {
        assertNull(PlaneMap.neighbor(map, Room.Feed, 0, -1)) // nothing above the Feed
        assertNull(PlaneMap.neighbor(map, Room.Home, 0, 0))
        assertEquals(8, PlaneMap.neighbors(map, Room.Home).size) // Alarms took the last free corner
    }

    @Test
    fun backGoesOneRoomTowardHome() {
        assertEquals(Room.Home, PlaneMap.backTarget(Room.Feed, Room.Home))
        assertEquals(Room.Feed, PlaneMap.backTarget(Room.Review, Room.Feed))
        assertEquals(Room.Todo, PlaneMap.backTarget(Room.Review, Room.Todo))
        assertEquals(Room.Home, PlaneMap.backTarget(Room.Review, null))
        assertEquals(Room.Home, PlaneMap.backTarget(Room.Notes, Room.Feedback))
        assertNull(PlaneMap.backTarget(Room.Home, null))
    }

    @Test
    fun aQuarterScreenOrAFlickMovesOn() {
        assertTrue(Snap.movesOn(0.3f * h, 0f, h, d, true))
        assertFalse(Snap.movesOn(0.1f * h, 0f, h, d, true))
        assertTrue(Snap.movesOn(40f, 1200f * d, h, d, true))
        assertTrue(Snap.movesOn(400f, 600f * d, h, d, true))
    }

    @Test
    fun wallsStretchAThirdThenStopAt80dp() {
        val small = Snap.wallStretch(30f, d)
        assertTrue(abs(small - 10f) < 1f)
        assertTrue(Snap.wallStretch(10_000f, d) <= 80f * d)
        assertTrue(Snap.wallStretch(-10_000f, d) >= -80f * d)
        val back = Snap.fingerForStretch(Snap.wallStretch(200f, d), d)
        assertTrue(abs(back - 200f) < 1f)
    }

    @Test
    fun nearestRoom() {
        assertEquals(Room.Feed, PlaneMap.nearest(map, 0.1f, -0.7f))
        assertEquals(Room.Home, PlaneMap.nearest(map, 0.2f, 0.3f))
        assertEquals(Room.Notes, PlaneMap.nearest(map, -0.8f, 0.7f))
    }

    // --- Free movement ---

    @Test
    fun theCameraFollowsYourFingerAnyWay() {
        // Up and to the right at an odd angle: no lock to one axis, the camera goes exactly there.
        val (x, y) = FreeMove.show(map, Room.Home, 0.37f, -0.21f, w, h, d)
        assertEquals(0.37f, x, 0.0001f)
        assertEquals(-0.21f, y, 0.0001f)
        val (x2, y2) = FreeMove.show(map, Room.Home, -0.6f, 0.55f, w, h, d)
        assertEquals(-0.6f, x2, 0.0001f)
        assertEquals(0.55f, y2, 0.0001f)
    }

    @Test
    fun nothingThereStretchesLikeAWall() {
        // Above the Feed is empty: pulling up from the Feed only stretches a little.
        val (_, y) = FreeMove.show(map, Room.Feed, 0f, -1.6f, w, h, d)
        assertTrue(y > -1f - 80f * d / h - 0.0001f)
        assertTrue(y < -1f)
        // Sideways from the Feed is fine (Review and Apps are there).
        val (x, _) = FreeMove.show(map, Room.Feed, 0.5f, -1f, w, h, d)
        assertEquals(0.5f, x, 0.0001f)
    }

    @Test
    fun theCameraStaysWithinOneRoom() {
        val (x, y) = FreeMove.show(map, Room.Home, 3f, -3f, w, h, d)
        assertTrue(x <= 1.0001f && y >= -1.0001f)
    }

    @Test
    fun lettingGoGlidesToWhereYouWereHeading() {
        // Slowly dragged a third of the way down-left: the room down-left (Notes).
        assertEquals(Room.Notes, FreeMove.target(map, Room.Home, -0.3f, 0.3f, 0f, 0f, w, h, d))
        // A third of the way up, a little off straight: the Feed.
        assertEquals(Room.Feed, FreeMove.target(map, Room.Home, 0.08f, -0.35f, 0f, 0f, w, h, d))
        // Barely moved: stays.
        assertEquals(Room.Home, FreeMove.target(map, Room.Home, 0.1f, 0.05f, 0f, 0f, w, h, d))
    }

    @Test
    fun aFlickPicksTheRoomInItsDirection() {
        // A short drag but a fast flick up-right (camera direction): Apps.
        val speed = 2000f * d
        val vx = speed / w
        val vy = -speed / h
        assertEquals(Room.Apps, FreeMove.target(map, Room.Home, 0.03f, -0.03f, vx, vy, w, h, d))
    }

    @Test
    fun aFastFlickBackStaysPut() {
        assertEquals(Room.Home, FreeMove.target(map, Room.Home, 0.4f, 0f, -3000f * d / w, 0f, w, h, d))
    }

    @Test
    fun headingIntoAnEmptySpotStaysPut() {
        val small = RoomLayout.decode("Feed:0,-1;Search:0,1;Todo:-1,0;Feedback:1,0;Review:-1,-1")
        // Up-right from Home with nothing at (1, -1): the nearest room in that direction is too far off.
        assertEquals(Room.Home, FreeMove.target(small, Room.Home, 0.35f, -0.35f, 0f, 0f, w, h, d))
        // Mostly right: Feedback.
        assertEquals(Room.Feedback, FreeMove.target(small, Room.Home, 0.4f, -0.12f, 0f, 0f, w, h, d))
    }

    // --- Layout ---

    @Test
    fun movingARoomSwapsWithWhatsThere() {
        val moved = map.move(Room.Apps, Cell(0, 1))!! // where Search is
        assertEquals(Cell(0, 1), moved.cell(Room.Apps))
        assertEquals(Cell(1, -1), moved.cell(Room.Search))
        val toEmpty = map.move(Room.Notes, Cell(2, 0))!!
        assertEquals(Cell(2, 0), toEmpty.cell(Room.Notes))
        assertNull(toEmpty.at(-1, 1))
    }

    @Test
    fun homeStaysInTheMiddle() {
        assertNull(map.move(Room.Home, Cell(1, 1)))
        assertNull(map.move(Room.Feed, Cell(0, 0)))
        assertNull(map.move(Room.Feed, Cell(3, 0))) // off the map
    }

    @Test
    fun layoutsRoundTripAndBrokenOnesAreSafe() {
        val moved = map.move(Room.Apps, Cell(-2, 2))!!
        assertEquals(moved, RoomLayout.decode(moved.encode()))
        assertEquals(RoomLayout.DEFAULT, RoomLayout.decode(null))
        assertEquals(RoomLayout.DEFAULT, RoomLayout.decode(""))
        // Junk, duplicates and Home moves are ignored; missing main rooms come back.
        val odd = RoomLayout.decode("Home:2,2;Feed:0,0;Search:1,1;Apps:1,1;Nope:0,1;Notes:9,9")
        assertEquals(Cell(0, 0), odd.cell(Room.Home))
        assertEquals(Cell(1, 1), odd.cell(Room.Search))
        assertFalse(odd.has(Room.Apps))
        assertFalse(odd.has(Room.Notes))
        for (r in Room.entries.filter { !it.optional }) assertTrue(r.name, odd.has(r))
        assertEquals(odd.rooms.size, odd.rooms.map { odd.cell(it) }.toSet().size)
    }

    @Test
    fun optionalRoomsComeAndGo() {
        val with = RoomLayout.DEFAULT.show(Room.Apps)!!
        // The free spot nearest Home.
        val c = with.cell(Room.Apps)!!
        assertEquals(1, maxOf(abs(c.col), abs(c.row)))
        assertFalse(with.hide(Room.Apps).has(Room.Apps))
        assertTrue(map.hide(Room.Feed).has(Room.Feed)) // main rooms always stay
    }

    // --- Rooms that went away (calendar into Plans, music and weather onto Home) ---

    @Test
    fun aMapFromBeforeKeepsEveryOtherRoomWhereYouPutIt() {
        // v0.1.82, moved around: Apps top right, Music far out, To-do on the right.
        val old = "Feed:0,-1;Search:0,1;Todo:1,0;Feedback:-1,0;Review:-1,-1;Calendar:1,1;Notes:-1,1;Music:2,1;Weather:-2,0;Apps:1,-1"
        val now = RoomLayout.decode(old)
        assertEquals("Feed:0,-1;Search:0,1;Todo:1,0;Feedback:-1,0;Review:-1,-1;Notes:-1,1;Apps:1,-1".split(";").toSet(), now.encode().split(";").toSet())
        assertEquals("reading it again changes nothing", now, RoomLayout.decode(now.encode()))
        assertNull(now.at(1, 1))
    }

    @Test
    fun aRoomLeftOnItsOwnComesBackWithinReach() {
        // Notes and Apps hung off Music and Weather, which are gone now.
        val old = "Feed:0,-1;Search:0,1;Todo:-1,0;Feedback:1,0;Review:-1,-1;Music:1,1;Notes:2,2;Weather:-1,1;Apps:-2,2"
        val now = RoomLayout.decode(old)
        assertReachable(now)
        // As close as it gets to where it was.
        val apps = now.cell(Room.Apps)!!
        assertTrue("$apps", abs(apps.col + 2) <= 1 && abs(apps.row - 2) <= 1)
        assertEquals(Cell(-1, 0), now.cell(Room.Todo))
    }

    @Test
    fun hidingARoomNeverStrandsAnother() {
        val chain = RoomLayout.decode("Feed:0,-1;Search:0,1;Todo:-1,0;Feedback:0,2;Review:-1,-1;Notes:1,-1;Apps:2,-2")
        assertReachable(chain)
        assertReachable(chain.hide(Room.Notes))
    }

    private fun assertReachable(map: RoomLayout) {
        val seen = linkedSetOf(Room.Home)
        do { val more = seen.flatMap { PlaneMap.neighbors(map, it) }.filter { it !in seen }; seen += more } while (more.isNotEmpty())
        assertEquals(map.rooms.toSet(), seen.toSet())
        assertEquals(map.rooms.size, map.rooms.map { map.cell(it) }.toSet().size)
    }
}
