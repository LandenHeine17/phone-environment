package dev.landen.env.gmail

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.landen.env.data.EnvDatabase
import dev.landen.env.data.FeedItemEntity
import dev.landen.env.notifications.CodeStore
import dev.landen.env.notifications.FeedRepository
import dev.landen.env.notifications.handlers.Handlers
import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.Pipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Emails from the inbox are cards like any other: one a conversation, and never twice when Gmail posts them too. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MailFeedTest {
    private lateinit var db: EnvDatabase
    private lateinit var repo: FeedRepository
    private var hideAds = false
    private val now = System.currentTimeMillis()

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = EnvDatabase.build(context, null)
        repo = FeedRepository(
            db = { db },
            pipeline = Pipeline(Handlers(), denylist = { emptySet() }, userRules = { emptyList() }, hidePromos = { hideAds }),
            codes = CodeStore(context, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)),
        )
    }

    @After
    fun tearDown() = db.close()

    private fun mail(id: String, from: String = "Ada", subject: String = "Permission slip", thread: String = "t-$id", ago: Long = 60_000, body: String = "Please sign it by Friday.") =
        MailItem(id = id, from = from, subject = subject, time = now - ago, snippet = body.take(40), body = body, thread = thread)

    private suspend fun arrive(m: MailItem) = repo.ingest(MailCards.captured(m, now), FeedRepository.MAIL)
    private suspend fun cards(): List<FeedItemEntity> = db.feed().visibleStarting("", 0)

    private fun posted(from: String, subject: String, key: String = "0|com.google.android.gm|1", ago: Long = 50_000) = Captured(
        packageName = GmailClient.GMAIL_PACKAGE, appLabel = "Gmail", key = key, postTime = now - ago, category = "email", title = from, text = subject, bigText = "$subject\nPlease sign it",
    )

    @Test
    fun anEmailIsACardOfItsOwn() = runBlocking {
        arrive(mail("1"))
        arrive(mail("2", from = "Grace", subject = "Lunch"))
        val all = cards()
        assertEquals(setOf("Ada", "Grace"), all.map { it.sender }.toSet())
        assertTrue(all.all { it.packageName == GmailClient.GMAIL_PACKAGE && it.lastKey == null })
        assertTrue(repo.knowsMail("1"))
        assertFalse(repo.knowsMail("3"))
    }

    @Test
    fun aConversationIsOneCard() = runBlocking {
        arrive(mail("1", thread = "same", ago = 90_000))
        arrive(mail("2", from = "Grace", subject = "Re: Permission slip", thread = "same", ago = 30_000))
        assertEquals(1, cards().size)
    }

    @Test
    fun aNotificationAboutTheSameEmailSharesItsCard() = runBlocking {
        arrive(mail("1"))
        repo.ingest(posted("Ada", "Permission slip"), "listener")
        val one = cards().single()
        assertEquals("its buttons work, and it leaves with the notification", "0|com.google.android.gm|1", one.lastKey)
        repo.ingest(posted("Ada", "Something else", key = "0|com.google.android.gm|2"), "listener")
        assertEquals(2, cards().size)
    }

    @Test
    fun andTheOtherWayAround() = runBlocking {
        repo.ingest(posted("Ada", "Permission slip"), "listener")
        arrive(mail("1"))
        assertEquals(1, cards().size)
        assertNotNull(cards().single().lastKey)
        assertTrue("it isn't fetched again", repo.knowsMail("1"))
    }

    @Test
    fun readSomewhereElseMeansGone() = runBlocking {
        arrive(mail("1")); arrive(mail("2", from = "Grace", subject = "Lunch"))
        assertEquals(1, repo.mailRead(setOf("t-2")))
        assertEquals("Grace", cards().single().sender)
        // One you swiped away doesn't come back when it's read again from the inbox.
        db.feed().dismissHandled(cards().single().id, now)
        arrive(mail("2", from = "Grace", subject = "Lunch"))
        assertTrue(cards().isEmpty())
    }

    @Test
    fun disconnectingTakesOnlyTheInboxCards() = runBlocking {
        arrive(mail("1"))
        repo.ingest(posted("Grace", "Lunch"), "listener")
        repo.forgetMail()
        assertEquals("Grace", cards().single().sender)
        assertFalse(repo.knowsMail("1"))
    }

    @Test
    fun aSubjectThatShoutsIsAnAdButAWordInsideIsNot() {
        assertFalse(MailCards.isAd(MailCards.captured(mail("1", body = "Your order ships free. Sale ends soon, 20% off everything!"), now)))
    }

    @Test
    fun readsAMessageAsGmailGivesIt() {
        val m = MailBody.mail(
            """{"id":"m1","threadId":"t1","internalDate":"1766000000000","snippet":"It&#39;s on","payload":{"mimeType":"text/plain","headers":[{"name":"from","value":"\"Ada L\" <ada@example.com>"},{"name":"Subject","value":"Saturday"}],"body":{"data":"SXQncyBvbg"}}}""",
        )
        assertEquals(MailItem(id = "m1", from = "Ada L", subject = "Saturday", time = 1_766_000_000_000, snippet = "It's on", body = "It's on", thread = "t1"), m)
        assertNull(runCatching { MailBody.mail("{}") }.getOrNull())
    }

    /** Gmail's notification only has the first words, so its card is there before the whole mail shows it's an ad. */
    @Test
    fun anAdLeavesWithItsNotificationsCard() = runBlocking {
        hideAds = true
        repo.ingest(posted("Shoes", "Your next pair is waiting"), "listener")
        assertEquals(1, cards().size)
        arrive(mail("9", from = "Shoes", subject = "Your next pair is waiting", body = "New colors just dropped. Shop now. Unsubscribe"))
        assertEquals(0, cards().size)
    }
}
