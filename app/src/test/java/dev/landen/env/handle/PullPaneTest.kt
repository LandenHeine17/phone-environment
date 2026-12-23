package dev.landen.env.handle

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.core.theme.EnvTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Feed coming down with your finger, and the strip that starts it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PullPaneTest {
    @get:Rule val rule = createComposeRule()
    private val pull = FeedPull()
    private var closed = 0

    private fun show(following: Boolean) = rule.setContent {
        EnvTheme {
            PullPane(pull.state, following = following, onClosed = { closed++ }) {
                LazyColumn(Modifier.fillMaxSize()) { items((1..40).toList()) { Text("Chat $it") } }
            }
        }
    }

    private fun screen() = rule.onRoot().getUnclippedBoundsInRoot().let { it.bottom - it.top }
    /** Bottom edge of what's uncovered, as a share of the screen. */
    private fun shown() = rule.onNodeWithTag("bar").getUnclippedBoundsInRoot().bottom / screen()
    private fun pixels(share: Float) = with(rule.density) { (screen() * share).toPx() }

    @Test
    fun itFollowsYourFingerAndRestsAtAPeek() {
        pull.drag(10f)
        show(following = true)
        rule.runOnIdle { pull.drag(pixels(0.3f)) }
        rule.waitForIdle()
        assertEquals("right behind your finger", 0.3f, shown(), 0.02f)
        rule.runOnIdle { pull.letGo(pixels(0.35f), 0f) }
        rule.waitForIdle()
        assertEquals(FeedStop.Peek.fraction, shown(), 0.02f)
        rule.onNodeWithText("Chat 1").assertIsDisplayed()
        assertEquals(0, closed)
    }

    @Test
    fun pullingOnOpensAllOfIt() {
        pull.drag(10f)
        show(following = true)
        rule.runOnIdle { pull.letGo(pixels(0.85f), 0f) }
        rule.waitForIdle()
        assertEquals(FeedStop.Full.fraction, shown(), 0.02f)
    }

    @Test
    fun aTinyPullClosesAgain() {
        pull.drag(10f)
        show(following = true)
        rule.runOnIdle { pull.letGo(pixels(0.05f), 0f) }
        rule.waitForIdle()
        assertEquals(1, closed)
    }

    @Test
    fun aTapOpensAllOfItAndTheBarAndTheOutsideCloseIt() {
        show(following = false)
        rule.waitForIdle()
        assertEquals(FeedStop.Full.fraction, shown(), 0.02f)
        rule.onNodeWithTag("bar").performClick()
        rule.waitForIdle()
        assertEquals(1, closed)
    }

    // --- The strip ---

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val opened = ArrayList<Boolean>()
    private var letGo = 0
    private fun strip() = HandleView(context, top = true, right = false, pull = pull, onOpen = { opened += it }) { letGo++ }
        .also { it.layout(0, 0, 168, 24) }

    private fun HandleView.touch(action: Int, y: Float, at: Long, from: Long) {
        val e = MotionEvent.obtain(from, at, action, 80f, y, 0)
        dispatchTouchEvent(e)
        e.recycle()
    }

    @Test
    fun aDragOnTheStripOpensTheFeedOnceAndPassesYourFingerOn() {
        val v = strip()
        val t = SystemClock.uptimeMillis()
        v.touch(MotionEvent.ACTION_DOWN, 5f, t, t)
        v.touch(MotionEvent.ACTION_MOVE, 60f, t + 16, t)
        assertTrue(v.dragging)
        assertEquals(FeedPull.State.Dragging(60f), pull.state.value)
        v.touch(MotionEvent.ACTION_MOVE, 300f, t + 32, t)
        assertEquals(FeedPull.State.Dragging(300f), pull.state.value)
        v.touch(MotionEvent.ACTION_UP, 300f, t + 48, t)
        assertEquals("opened once, following the finger", listOf(true), opened)
        assertTrue(pull.state.value is FeedPull.State.LetGo)
        assertFalse(v.dragging)
        assertEquals(1, letGo)
    }

    @Test
    fun aTapOpensItAndHoldingDoesNothing() {
        val v = strip()
        val t = SystemClock.uptimeMillis()
        v.touch(MotionEvent.ACTION_DOWN, 5f, t, t)
        v.touch(MotionEvent.ACTION_UP, 6f, t + 40, t)
        assertEquals(listOf(false), opened)
        assertFalse("nothing hides it on a long press", v.isLongClickable)
    }
}
