package dev.landen.env.notifications

import android.app.Application
import android.content.Context
import android.service.notification.NotificationListenerService as L
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.data.EnvDatabase
import dev.landen.env.notifications.handlers.Handlers
import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.Pipeline
import dev.landen.env.notifications.model.ShadeSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

class ShadeSyncRulesTest {
    @Test fun dealtWithMeansHandled() {
        listOf(L.REASON_CLICK, L.REASON_CANCEL, L.REASON_CANCEL_ALL, L.REASON_APP_CANCEL, L.REASON_GROUP_SUMMARY_CANCELED, L.REASON_TIMEOUT)
            .forEach { assertEquals("reason $it", ShadeSync.Removal.Handled, ShadeSync.classify(it)) }
    }

    @Test fun ourOwnClearsAndRegroupingAreIgnored() {
        listOf(L.REASON_LISTENER_CANCEL, L.REASON_LISTENER_CANCEL_ALL, L.REASON_GROUP_OPTIMIZATION, L.REASON_UNAUTOBUNDLED)
            .forEach { assertEquals("reason $it", ShadeSync.Removal.Ignore, ShadeSync.classify(it)) }
        assertEquals(ShadeSync.Removal.Snoozed, ShadeSync.classify(L.REASON_SNOOZED))
    }

    private fun card(id: Long, key: String?, thread: String = "t$id", cleared: Boolean = false, sample: Boolean = false, dismissed: Boolean = false) =
        ShadeSync.Card(id, thread, key, dismissed, cleared, sample)

    @Test fun keepsTheCardWhileAnotherNotificationForItShows() {
        assertFalse(ShadeSync.clearCard(card(1, "k"), stillShowingForThread = true))
        assertTrue(ShadeSync.clearCard(card(1, "k"), stillShowingForThread = false))
        assertFalse("takeover cards live only in the Feed", ShadeSync.clearCard(card(1, "k", cleared = true), false))
        assertFalse(ShadeSync.clearCard(card(1, "k", sample = true), false))
    }

    @Test fun staleCardsAreTheOnesNoLongerInThePanel() {
        val cards = listOf(
            card(1, "gone"),
            card(2, "here"),
            card(3, "gone2", thread = "still"),
            card(4, "gone3", cleared = true),
            card(5, null),
        )
        assertEquals(listOf(1L), ShadeSync.staleCards(cards, activeKeys = setOf("here"), activeThreads = setOf("still")))
    }
}

/** The real database: cards leave and come back the way Samsung's panel does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ShadeSyncRepositoryTest {
    private lateinit var db: EnvDatabase
    private lateinit var repo: FeedRepository

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = EnvDatabase.build(context, null)
        repo = FeedRepository(
            db = { db },
            pipeline = Pipeline(Handlers(), denylist = { emptySet() }, userRules = { emptyList() }),
            codes = CodeStore(context, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)),
        )
    }

    @After
    fun tearDown() = db.close()

    private fun note(key: String = "0|com.example.shop|7|null|10001", time: Long = 1_000, text: String = "Your order shipped") =
        Captured(packageName = "com.example.shop", appLabel = "Shop", key = key, postTime = time, title = "Order update", text = text, hasContentIntent = true)

    private fun visible() = runBlocking { db.feed().visibleBackedByShade() }

    @Test fun clearedInThePanelLeavesTheFeedAndARepostBringsItBack() = runBlocking {
        val r = repo.ingest(note(), "listener")
        assertEquals(1, visible().size)

        assertTrue(repo.onRemoved(note().key, r.threadKey, L.REASON_CANCEL, syncOn = true, stillShowing = { false }))
        assertEquals(0, visible().size)
        val row = db.feed().byThread(r.threadKey!!)!!
        assertTrue(row.isDismissed && row.clearedElsewhere)

        // The app posts the same thing again: it's in the panel, so it's in the Feed.
        repo.ingest(note(time = 2_000), "listener")
        val back = db.feed().byThread(r.threadKey!!)!!
        assertFalse(back.isDismissed)
        assertFalse(back.clearedElsewhere)
    }

    @Test fun staysWhileAnotherNotificationForTheSameRowShows() = runBlocking {
        val r = repo.ingest(note(), "listener")
        assertFalse(repo.onRemoved(note().key, r.threadKey, L.REASON_APP_CANCEL, syncOn = true, stillShowing = { true }))
        assertEquals(1, visible().size)
    }

    @Test fun withSyncOffItIsOnlyMarkedRead() = runBlocking {
        val r = repo.ingest(note(), "listener")
        assertFalse(repo.onRemoved(note().key, r.threadKey, L.REASON_CANCEL, syncOn = false, stillShowing = { false }))
        val row = db.feed().byThread(r.threadKey!!)!!
        assertFalse(row.isDismissed)
        assertEquals(0, row.unreadCount)
    }

    @Test fun findsTheRowByKeyAfterARestart() = runBlocking {
        repo.ingest(note(), "listener")
        assertTrue(repo.onRemoved(note().key, threadKey = null, reason = L.REASON_CLICK, syncOn = true, stillShowing = { false }))
        assertEquals(0, visible().size)
    }

    @Test fun regroupingAndSnoozeKeepTheCard() = runBlocking {
        val r = repo.ingest(note(), "listener")
        repo.onRemoved(note().key, r.threadKey, L.REASON_GROUP_OPTIMIZATION, syncOn = true, stillShowing = { false })
        repo.onRemoved(note().key, r.threadKey, L.REASON_SNOOZED, syncOn = true, stillShowing = { false })
        assertEquals(1, visible().size)
    }

    @Test fun onReconnectCardsHandledWhileAwayLeave() = runBlocking {
        val a = note(key = "a")
        val b = note(key = "b", text = "Another order")
        repo.ingest(a, "listener")
        val rb = repo.ingest(b, "listener")
        assertEquals(1, repo.clearStale(activeKeys = setOf("b"), activeThreads = setOfNotNull(rb.threadKey)))
        assertEquals(listOf("b"), visible().map { it.lastKey })
    }

    /** Build 82 made a card of a running service's note; the first post after the update takes it away. */
    @Test fun aCardLeavesWhenItsNotificationIsSomethingRunning() = runBlocking {
        repo.ingest(note(), "listener")
        val r = repo.ingest(note(time = 2_000).copy(flags = 0x40), "listener")
        assertEquals("Order update", r.running!!.title)
        assertEquals(0, visible().size)
        // Seen before (a restart): still known as running.
        assertTrue(repo.ingest(note(time = 2_000).copy(flags = 0x40), "active").running!!.shown)
    }
}
