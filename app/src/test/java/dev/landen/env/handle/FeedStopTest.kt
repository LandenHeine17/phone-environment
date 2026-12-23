package dev.landen.env.handle

import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the pulled-down Feed rests when you let go. */
class FeedStopTest {
    private fun after(shown: Float, velocity: Float = 0f) = FeedStop.after(shown, velocity)

    @Test
    fun aSlowLetGoGoesToTheNearestStop() {
        assertEquals(FeedStop.Closed, after(0.05f))
        assertEquals(FeedStop.Peek, after(0.25f))
        assertEquals(FeedStop.Peek, after(0.6f))
        assertEquals(FeedStop.Full, after(0.8f))
    }

    @Test
    fun aFlickGoesTheWayItWasFlicked() {
        assertEquals("a quick short pull peeks", FeedStop.Peek, after(0.1f, 1_500f))
        assertEquals(FeedStop.Full, after(0.42f, 1_500f))
        assertEquals("up from all of it: back to a peek", FeedStop.Peek, after(0.85f, -1_500f))
        assertEquals("up from a peek: gone", FeedStop.Closed, after(0.4f, -1_500f))
    }
}
