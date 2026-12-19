package dev.landen.env.notifications

import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.CapturedJson
import dev.landen.env.notifications.model.CapturedMessage
import dev.landen.env.notifications.model.Categories
import dev.landen.env.notifications.model.CodeDetector
import dev.landen.env.notifications.model.FeedDraft
import dev.landen.env.notifications.model.FeedMerge
import dev.landen.env.notifications.model.GroupMode
import dev.landen.env.notifications.model.Grouping
import dev.landen.env.notifications.model.Section
import dev.landen.env.notifications.model.SectionRule
import dev.landen.env.notifications.model.TakeoverPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeDetectorTest {
    @Test fun findsCodesNearKeywords() {
        assertEquals(listOf("482913"), CodeDetector.find("Your verification code is 482913"))
        assertEquals(listOf("123-456"), CodeDetector.find("Use 123-456 to sign in"))
        assertEquals(listOf("4821"), CodeDetector.find("PIN: 4821"))
    }

    @Test fun leavesOrdinaryNumbersAlone() {
        assertTrue(CodeDetector.find("Meet at room 2045 at 3:30").isEmpty())
        assertTrue(CodeDetector.find("Your order total is $1250").isEmpty())
        assertTrue(CodeDetector.find("Lab 4 due 11:59 PM").isEmpty())
    }

    @Test fun redactsEveryField() {
        val c = Captured(packageName = "x", key = "k", postTime = 1, title = "Code 778899", text = "Your login code is 778899", bigText = "778899 is your code")
        val r = CodeDetector.redact(c)
        assertEquals("778899", r.code)
        assertFalse(r.captured.allText().any { it.contains("778899") })
        assertTrue(r.hadCode)
    }
}

class GroupingTest {
    private fun c(shortcut: String? = null, key: String = "k1") = Captured(packageName = "p", key = key, postTime = 1, shortcutId = shortcut)

    @Test fun conversationsGroupByShortcutThenTitle() {
        assertEquals("p|c:abc", Grouping.threadKey(c("abc"), GroupMode.Conversation, "Anything"))
        assertEquals("p|t:robotics club", Grouping.threadKey(c(), GroupMode.Conversation, " Robotics Club "))
    }

    @Test fun batchSharesOneRow() {
        assertEquals(Grouping.threadKey(c(key = "a"), GroupMode.Batch, "x", "likes"), Grouping.threadKey(c(key = "b"), GroupMode.Batch, "y", "likes"))
    }

    @Test fun perItemSeparatesDifferentEmails() {
        val a = Grouping.threadKey(c(key = "same"), GroupMode.PerItem, "HW3 posted")
        val b = Grouping.threadKey(c(key = "same"), GroupMode.PerItem, "HW4 posted")
        assertTrue(a != b)
        assertEquals(Grouping.stableHash("abc"), Grouping.stableHash("abc"))
    }
}

class SectionRuleTest {
    @Test fun encodeDecodeRoundTrip() {
        val r = SectionRule("com.groupme.android", "Robotics Club", section = Section.Clubs)
        val back = SectionRule.decode(r.encode())!!
        assertEquals(r.packageName, back.packageName)
        assertEquals(r.sender, back.sender)
        assertEquals(Section.Clubs, back.section)
        assertNull(SectionRule.decode("garbage"))
        assertEquals(Section.Clubs, Section.parse("Clubs"))
    }
}

class FeedMergeTest {
    private fun draft(vararg msgs: CapturedMessage) = FeedDraft(
        threadKey = "t", section = Section.Clubs, sender = msgs.lastOrNull()?.sender, conversationId = "c",
        title = "Robotics Club", preview = msgs.lastOrNull()?.text ?: "", isConversation = true, isGroup = true,
        messages = msgs.toList(), handler = "test",
    )

    private val five = (1..5).map { CapturedMessage("Avery", "msg $it", 1000L + it) }.toTypedArray()

    @Test fun fiveMessagesCountAsFive() {
        val r = FeedMerge.merge(null, draft(*five), 1005)
        assertEquals(5, r.state.unreadCount)
        assertEquals(5, r.newMessages.size)
    }

    @Test fun repostDoesNotDoubleCount() {
        val first = FeedMerge.merge(null, draft(*five), 1005).state
        val again = FeedMerge.merge(first, draft(*five), 2000)
        assertEquals(5, again.state.unreadCount)
        assertTrue(again.newMessages.isEmpty())
        val sixth = FeedMerge.merge(first, draft(*five, CapturedMessage("Avery", "msg 6", 1006)), 2001)
        assertEquals(6, sixth.state.unreadCount)
        assertEquals(1, sixth.newMessages.size)
    }

    @Test fun yourOwnReplyMarksRead() {
        val first = FeedMerge.merge(null, draft(*five), 1005).state
        val replied = FeedMerge.merge(first, draft(*five, CapturedMessage("You", "on my way", 1010, isSelf = true)), 1010)
        assertEquals(0, replied.state.unreadCount)
    }
}

class TakeoverPolicyTest {
    private val ctx = TakeoverPolicy.Context(enabled = true, allowlist = setOf("com.groupme.android", "com.lockparty", "com.samsung.android.dialer"), lockPartyPackage = "com.lockparty", selfPackage = "dev.landen.env")
    private fun c(pkg: String = "com.groupme.android", category: String? = Categories.MESSAGE) =
        Captured(packageName = pkg, key = "k", postTime = 1, category = category)

    @Test fun everyAppModeStillKeepsTheNeverList() {
        val all = ctx.copy(allowlist = emptySet(), allApps = true)
        assertTrue(TakeoverPolicy.canDismiss(c("com.whatever.app"), hadCode = false, ctx = all))
        assertFalse(TakeoverPolicy.canDismiss(c("com.lockparty"), hadCode = false, ctx = all))
        assertFalse(TakeoverPolicy.canDismiss(c("com.samsung.android.dialer", Categories.CALL), hadCode = false, ctx = all))
        assertFalse(TakeoverPolicy.canDismiss(c("com.whatever.app"), hadCode = true, ctx = all))
        assertFalse(TakeoverPolicy.canDismiss(c("com.whatever.app"), hadCode = false, ctx = all.copy(enabled = false)))
    }

    @Test fun onlyAllowlistedAppsWhenOn() {
        assertTrue(TakeoverPolicy.canDismiss(c(), false, ctx))
        assertFalse(TakeoverPolicy.canDismiss(c(), false, ctx.copy(enabled = false)))
        assertFalse(TakeoverPolicy.canDismiss(c("com.snapchat.android"), false, ctx))
    }

    @Test fun neverCallsAlarmsCodesLockPartyOrSystem() {
        assertFalse(TakeoverPolicy.canDismiss(c(category = Categories.CALL), false, ctx))
        assertFalse(TakeoverPolicy.canDismiss(c(category = Categories.ALARM), false, ctx))
        assertFalse(TakeoverPolicy.canDismiss(c(), true, ctx))
        assertFalse(TakeoverPolicy.canDismiss(c("com.lockparty"), false, ctx))
        assertFalse(TakeoverPolicy.canDismiss(c("com.samsung.android.dialer", null), false, ctx))
        assertFalse(TakeoverPolicy.canDismiss(c().copy(hasFullScreenIntent = true), false, ctx))
        assertNotNull(TakeoverPolicy.blockedReason("com.android.cellbroadcastreceiver", null, "dev.landen.env"))
    }
}

class CapturedJsonTest {
    @Test fun roundTrip() {
        val c = Captured(
            packageName = "p", key = "k", postTime = 10, title = "t",
            messages = listOf(CapturedMessage("a", "hi", 5)), people = listOf("a"),
        )
        assertEquals(c, CapturedJson.decode(CapturedJson.encode(c).toString()))
    }

    @Test fun malformedJsonDoesNotCrash() {
        val c = CapturedJson.decode("""{"flags":"x","messages":[null, 3, {"sender":null}],"actions":"no"}""", 99)
        assertEquals(99, c.postTime)
        assertTrue(c.messages.isEmpty())
        assertTrue(c.actions.isEmpty())
    }
}
