package dev.landen.env.notifications

import dev.landen.env.notifications.handlers.Handlers
import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.CapturedMessage
import dev.landen.env.notifications.model.Categories
import dev.landen.env.notifications.model.FeedDraft
import dev.landen.env.notifications.model.LearnAction
import dev.landen.env.notifications.model.LearnCard
import dev.landen.env.notifications.model.LearnChoices
import dev.landen.env.notifications.model.LearnScope
import dev.landen.env.notifications.model.LearnedRule
import dev.landen.env.notifications.model.LearnedRules
import dev.landen.env.notifications.model.Pipeline
import dev.landen.env.notifications.model.Running
import dev.landen.env.notifications.model.RunningKind
import dev.landen.env.notifications.model.RunningNote
import dev.landen.env.notifications.model.Section
import dev.landen.env.notifications.model.StatusNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SNAP = "com.snapchat.android"
private const val ONGOING = 0x2
private const val SERVICE = 0x40

private fun n(
    pkg: String, label: String, title: String?, text: String?, flags: Int = 0, category: String? = null, key: String = "$pkg|1",
) = Captured(
    packageName = pkg, appLabel = label, key = key, postTime = 1000, flags = flags, category = category,
    title = title, text = text, isOngoing = flags and ONGOING != 0,
)

private fun snap(title: String?, text: String?, flags: Int = 0, category: String? = null) = n(SNAP, "Snapchat", title, text, flags, category)

private fun pipeline(rules: List<LearnedRule> = emptyList(), lockParty: String? = null) =
    Pipeline(Handlers(lockPartyPackage = { lockParty }), denylist = { emptySet() }, userRules = { emptyList() }, learned = { rules }, protectedPackage = { lockParty }, hidePromos = { true })

private fun Pipeline.run(c: Captured) = normalize(prepare(c)!!)
private fun Pipeline.draft(c: Captured): FeedDraft? = run(c).draft
private fun Pipeline.note(c: Captured): RunningNote? = run(c).running

private fun FeedDraft.card(label: String) = LearnCard(threadKey.substringBefore('|'), label, threadKey, title, preview, sender, isConversation, isGroup)
private fun rule(card: LearnCard, action: LearnAction, index: Int) = LearnChoices.rule(card, action, LearnChoices.forCard(card)[index], 5, "r")

/** The app talking about itself, told apart from people. */
class StatusNoteTest {
    private fun find(title: String?, text: String?, app: String = "Snapchat") = StatusNote.find(title, text, app)

    @Test fun appsTalkingAboutThemselves() {
        assertEquals("Updating messages...", find("Updating messages...", null))
        assertEquals("Updating messages…", find("Snapchat", "Updating messages…"))
        assertEquals("Updating Messages", find("Updating Messages", ""))
        assertEquals("Checking for new messages", find("WhatsApp", "Checking for new messages", "WhatsApp"))
        assertEquals("WhatsApp Web is running", find("WhatsApp Web is running", null, "WhatsApp"))
        assertEquals("Syncing", find("Syncing", "Syncing…", "Outlook"))
        assertEquals("Sending 2 photos (40%)", find("Sending 2 photos (40%)", null))
        assertEquals("Backing up media…", find("Photos", "Backing up media…", "Photos"))
        assertEquals("Finishing up", find("Finishing up", null))
        assertEquals("GroupMe is running in the background", find("GroupMe is running in the background", "Tap for more information or to stop the app.", "GroupMe"))
    }

    @Test fun peopleAndOrdinaryNews() {
        assertNull(find("Alex", "Updating messages…"))
        assertNull(find("Alex", "updating my resume rn"))
        assertNull(find("Alex", null))
        assertNull(find("Updating messages…", "are you coming tonight?"))
        assertNull(find("Snapchat", "Alex is typing"))
        assertNull(find("Snapchat", "New snap from Alex"))
        assertNull(find("Checking in", "How was your day?", "Finch"))
        assertNull(find("Sending love", null, "Finch"))
        assertNull(find("Your order is on the way", "Arriving 5:40 PM", "DoorDash"))
        assertNull(find("Starting Strength session at 5", null, "Gym"))
    }

    @Test fun realChatsAreNeverStatusNotes() {
        val c = snap("Loading…", "Loading…")
        assertNotNull(StatusNote.find(c))
        assertNull("a chat with an id", StatusNote.find(c.copy(shortcutId = "abc")))
        assertNull("real messages", StatusNote.find(c.copy(messages = listOf(CapturedMessage("Loading…", "Loading…", 1)))))
    }
}

/** What the hold menu offers, and what each choice then does. */
class HoldMenuTest {
    private val updating = snap("Updating messages...", null)
    private val chat = snap("Alex", "sent you a chat")

    @Test fun theSnapchatOne() {
        val d = pipeline().draft(updating)!!
        assertEquals("Updating messages...", d.title)
        assertNull("nobody is called Updating messages", d.sender)
        assertFalse(d.isConversation)
        assertEquals("folded away by itself", Section.Noise, d.section)
        val card = d.card("Snapchat")
        val offered = LearnChoices.forCard(card)
        assertEquals(listOf("Just \u201CUpdating messages...\u201D", "Every Snapchat status note"), offered.map { it.title })
        assertTrue(offered.all { it.detail.contains("Messages from people aren't touched") })
        assertEquals(listOf(LearnAction.Hide, LearnAction.Persistent), LearnChoices.actions(card))
    }

    @Test fun hidingItLeavesEveryRealSnapAlone() {
        val card = pipeline().draft(updating)!!.card("Snapchat")
        for (i in 0..1) {
            val p = pipeline(listOf(rule(card, LearnAction.Hide, i)))
            assertNull("choice $i", p.draft(updating))
            assertNull(p.draft(snap("Snapchat", "Updating messages…")))
            assertNotNull(p.draft(chat))
            assertNotNull(p.draft(snap("Alex", null)))
            assertNotNull("the same words from a person", p.draft(snap("Alex", "why is it always updating messages")))
            assertNotNull(p.draft(snap("Updating messages...", "it's me, Sam, new name lol")))
            assertNotNull("another app", p.draft(n("com.whatsapp", "WhatsApp", "Updating messages...", null)))
        }
        // Only the wide one covers the app's other notes.
        assertNotNull(pipeline(listOf(rule(card, LearnAction.Hide, 0))).draft(snap("Sending snap…", null)))
        assertNull(pipeline(listOf(rule(card, LearnAction.Hide, 1))).draft(snap("Sending snap…", null)))
    }

    /** What build 82 saved for the same notification: the title as a person, and words that aren't its own. */
    @Test fun cardsAndRulesFromBeforeStillWork() {
        val old = LearnCard(SNAP, "Snapchat", "$SNAP|t:updating messages...", "Updating messages...", "New chat from Updating messages...", "Updating messages...", isConversation = true, isGroup = false)
        assertEquals(LearnChoices.Kind.Status, LearnChoices.kind(old))
        assertEquals("Just \u201CUpdating messages...\u201D", LearnChoices.forCard(old).first().title)
        val bySender = LearnedRule("r1", SNAP, "Snapchat", LearnScope.Sender, "Updating messages...", emptyList(), LearnAction.Hide, 1)
        assertNull("his old rule still hides it", pipeline(listOf(bySender)).draft(updating))
        assertNotNull(pipeline(listOf(bySender)).draft(chat))
        val service = snap("Updating messages...", null, flags = SERVICE)
        assertFalse(pipeline(listOf(bySender)).note(service)!!.shown)
    }

    @Test fun aChatOffersThePersonAndTheApp() {
        val card = pipeline().draft(chat)!!.card("Snapchat")
        assertEquals("New chat from Alex", card.preview)
        assertEquals("never just the word chat, which every message has", listOf("Everything from Alex", "All of Snapchat"), LearnChoices.forCard(card).map { it.title })
        val p = pipeline(listOf(rule(card, LearnAction.Hide, 0)))
        assertNull(p.draft(chat))
        assertNotNull(p.draft(snap("Sam", "sent you a chat")))
    }

    @Test fun newsAboutSomeoneOffersItsWordsToo() {
        val ping = snap("Alex", "Alex updated their location")
        val card = pipeline().draft(ping)!!.card("Snapchat")
        assertEquals(listOf("Ones that say \u201Cupdated\u201D and \u201Clocation\u201D", "Everything from Alex", "All of Snapchat"), LearnChoices.forCard(card).map { it.title })
        val p = pipeline(listOf(rule(card, LearnAction.Hide, 0)))
        assertNull(p.draft(snap("Sam", "Sam updated their location")))
        assertNotNull(p.draft(chat))
        // Something they wrote isn't offered by its words.
        val wrote = pipeline().draft(snap("Alex", "lol see you friday"))!!.card("Snapchat")
        assertEquals(2, LearnChoices.forCard(wrote).size)
    }

    @Test fun aGroupMeansTheGroup() {
        val c = n("com.groupme.android", "GroupMe", "Robotics Club", "Taylor: anyone have the notes")
        val card = pipeline().draft(c)!!.card("GroupMe")
        assertEquals("Everything in \u201CRobotics Club\u201D", LearnChoices.forCard(card).first().title)
        val p = pipeline(listOf(rule(card, LearnAction.Hide, 0)))
        assertNull(p.draft(c))
        assertNull(p.draft(c.copy(text = "Sam: me")))
        assertNotNull(p.draft(c.copy(title = "Taylor", text = "Taylor: hey")))
    }

    @Test fun anAppsTitleIsNotAPerson() {
        val c = n("com.duolingo", "Duolingo", "Time to practice Spanish!", "It only takes 5 minutes")
        val card = pipeline().draft(c)!!.card("Duolingo")
        val offered = LearnChoices.forCard(card)
        assertEquals(listOf(LearnScope.Kind, LearnScope.App), offered.map { it.scope })
        assertTrue(offered[0].title, offered[0].title.startsWith("Ones that say \u201C") && "practice" in offered[0].keywords)
        assertTrue("short enough to read", offered[0].keywords.size <= 3)
        assertNull(pipeline(listOf(rule(card, LearnAction.Hide, 0))).draft(c))
    }

    @Test fun mailOffersTheSender() {
        val c = n("com.microsoft.office.outlook", "Outlook", "Canvas Notifications", "HW 9 graded")
        val card = pipeline().draft(c)!!.card("Outlook")
        assertEquals("Everything from Canvas Notifications", LearnChoices.forCard(card).first().title)
        assertNull(pipeline(listOf(rule(card, LearnAction.Hide, 0))).draft(c.copy(text = "New announcement")))
        assertNotNull(pipeline(listOf(rule(card, LearnAction.Hide, 0))).draft(c.copy(title = "Dr. Lee")))
    }

    @Test fun everyChoiceCatchesTheCardItWasMadeFrom() {
        val all = listOf(
            updating, chat, snap("Alex", "Alex updated their location"), n("com.duolingo", "Duolingo", "Time to practice!", "Keep your streak"),
            n("com.groupme.android", "GroupMe", "Club", "Taylor: joined"), n("com.google.android.gm", "Gmail", "Mom", "Christmas list"),
            n("com.instagram.android", "Instagram", "Instagram", "sam liked your photo"), n("com.instructure.candroid", "Canvas", "HW 3 posted", "CSCE 155"),
        )
        for (c in all) {
            val card = pipeline().draft(c)!!.card(c.label)
            LearnChoices.forCard(card).forEachIndexed { i, choice ->
                assertNull("${c.title}: ${choice.title}", pipeline(listOf(rule(card, LearnAction.Hide, i))).draft(c))
            }
        }
    }

    @Test fun rulesReadBackTheSame() {
        val card = pipeline().draft(updating)!!.card("Snapchat")
        val rules = listOf(rule(card, LearnAction.Hide, 0), rule(card, LearnAction.Persistent, 1))
        assertEquals(rules, LearnedRule.decodeAll(LearnedRule.encodeAll(rules)))
        assertEquals("Snapchat status notes that mention \u201Cupdating\u201D and \u201Cmessages\u201D won't show in the Feed.", LearnedRules.describe(rules[0]))
        // A line exactly as build 82 wrote it, and one it wouldn't have known.
        val v1 = "v1\tr9\t$SNAP\tSnapchat\tKind\tAlex\tupdated location\tHide\t7"
        val back = LearnedRule.decode(v1)!!
        assertFalse(back.notMessages)
        assertEquals("unchanged when it's saved again", v1, back.encode())
    }

    @Test fun anOldRuleThatHidesEveryMessageIsPointedOut() {
        val bad = LearnedRule("r", SNAP, "Snapchat", LearnScope.Kind, null, listOf("chat"), LearnAction.Hide, 1)
        assertTrue(bad.catchesMessages)
        assertFalse(bad.copy(keywords = listOf("updated", "location")).catchesMessages)
    }
}

/** What goes in the Running row, and what may leave Samsung's bar. */
class RunningTest {
    private val tailscale = n("com.tailscale.ipn", "Tailscale", "Tailscale", "Connected", flags = ONGOING or SERVICE)

    @Test fun ongoingOnesAndServicesGoToRunningNotToCards() {
        for (flags in listOf(ONGOING, SERVICE, ONGOING or SERVICE, 0x8000)) {
            val r = pipeline().run(tailscale.copy(flags = flags, isOngoing = flags and ONGOING != 0))
            assertNull(r.draft)
            assertTrue("flags $flags", r.running!!.shown)
            assertNull("free to leave Samsung's bar", r.running!!.stuck)
        }
        assertNull("an ordinary one is a card", pipeline().note(tailscale.copy(flags = 0, isOngoing = false)))
    }

    @Test fun kinds() {
        assertEquals(RunningKind.Other, pipeline().note(tailscale)!!.kind)
        assertEquals(RunningKind.Music, pipeline().note(n("com.spotify.music", "Spotify", "Song", "Artist", ONGOING).copy(isMedia = true))!!.kind)
        val maps = pipeline().note(n("com.google.android.apps.maps", "Maps", "400 ft", "Turn right onto 27th St", ONGOING, Categories.NAVIGATION))!!
        assertEquals(RunningKind.Directions, maps.kind)
        assertTrue(maps.wide)
        val auto = pipeline().note(n(Running.ANDROID_AUTO, "Android Auto", "Connected", null, ONGOING))!!
        assertEquals("stays in Samsung's bar like Maps", RunningKind.Directions, auto.kind)
        assertFalse("but it's only a button", auto.wide)
    }

    @Test fun callsAlarmsCodesAndLockPartyAreNeverMoved() {
        val lp = "com.lockparty"
        val hideAll = listOf("com.phone", "com.bank2", lp, "com.clock").map { LearnedRule("r$it", it, it, LearnScope.App, null, emptyList(), LearnAction.Persistent, 1) } +
            listOf("com.phone", "com.bank2", lp, "com.clock").map { LearnedRule("h$it", it, it, LearnScope.Ongoing, null, emptyList(), LearnAction.Hide, 1) }
        val p = pipeline(hideAll, lockParty = lp)
        val call = n("com.phone", "Phone", "Mom", "Incoming call", ONGOING or SERVICE, Categories.CALL)
        assertNotNull("a call is a card", p.draft(call))
        assertNotNull(p.draft(n("com.phone", "Phone", "Mom", "Missed call", category = Categories.MISSED_CALL)))
        assertNotNull(p.draft(n("com.bank2", "Bank", "Sign in", "Your verification code is 482913")))
        assertNotNull(p.draft(n(lp, "Lock Party", "Lock Party", "Locked")))
        assertNotNull(p.draft(n("com.clock", "Clock", "Alarm", "7:00 AM", SERVICE, Categories.ALARM)))
        for (c in listOf(
            n("com.bank2", "Bank", "Sign in", "Your verification code is 482913", ONGOING), n(lp, "Lock Party", "Locked", "until 5", ONGOING),
            n("com.clock", "Clock", "Alarm", "7:00 AM", ONGOING, Categories.ALARM),
        )) {
            val note = p.note(c)!!
            assertTrue(c.label, note.shown)
            assertNotNull("never leaves Samsung's bar", note.stuck)
            assertTrue("and the menu doesn't offer to hide it", note.fixed)
        }
        assertNotNull(p.note(n("com.sec.android.app.clockpackage", "Clock", "Timer", "4:59", ONGOING))!!.stuck)
    }

    @Test fun chatterStaysOut() {
        assertFalse("Snapchat's note about itself", pipeline().note(snap("Updating messages...", null, SERVICE))!!.shown)
        assertFalse(pipeline().note(n("android", "Android System", "USB debugging connected", "Tap to turn off", ONGOING))!!.shown)
        assertNull("our own", pipeline().note(n("dev.landen.env", "Phone Env", "Voice launch", "", ONGOING)))
        assertTrue("a real download counts", pipeline().note(n("com.dl", "Files", "Downloading file.zip", null, ONGOING).copy(hasProgress = true))!!.shown)
        assertTrue(pipeline().note(n("com.wispr.flowapp", "Wispr Flow", "Wispr Flow is running", null, SERVICE))!!.shown)
        val group = pipeline().run(tailscale.copy(isGroupSummary = true))
        assertNull(group.running); assertNull(group.draft)
    }

    @Test fun someoneWritingIsACardEvenFromARunningApp() {
        val c = n("com.chat", "Chat", "Alex", "hey", SERVICE, Categories.MESSAGE).copy(messages = listOf(CapturedMessage("Alex", "hey", 1000)))
        assertNotNull(pipeline().draft(c))
    }

    @Test fun markingACardPersistentMovesItAndForgettingBringsItBack() {
        val plain = n("com.vpn", "Vpn", "Protected", "Connected to Omaha")
        val card = pipeline().draft(plain)!!.card("Vpn")
        assertTrue(LearnAction.Persistent in LearnChoices.actions(card))
        LearnChoices.forCard(card).indices.forEach { i ->
            val r = rule(card, LearnAction.Persistent, i)
            val out = pipeline(listOf(r)).run(plain)
            assertNull(out.draft)
            assertTrue(out.running!!.shown)
            assertEquals(r.id, out.running!!.ruleId)
        }
        assertNotNull(pipeline().draft(plain))
        val status = pipeline().draft(snap("Updating messages...", null))!!.card("Snapchat")
        val marked = pipeline(listOf(rule(status, LearnAction.Persistent, 0)))
        assertTrue("asked for, so shown", marked.note(snap("Updating messages...", null, SERVICE))!!.shown)
        assertNotNull(marked.draft(snap("Alex", "sent you a chat")))
    }

    @Test fun hidingItFromRunningKeepsTheAppsOtherNotifications() {
        val note = pipeline().note(tailscale)!!
        val card = LearnCard(note.packageName, note.appLabel, "", note.title, note.text, null, false, false)
        val p = pipeline(listOf(LearnChoices.rule(card, LearnAction.Hide, LearnChoices.forRunning(note), 1, "r")))
        assertFalse(p.note(tailscale)!!.shown)
        assertNotNull(p.draft(n("com.tailscale.ipn", "Tailscale", "Login expired", "Tap to sign in")))
    }

    @Test fun whatStaysInSamsungsBarUnlessYouSaySo() {
        assertEquals(setOf("com.tailscale.ipn", "com.wispr.flowapp"), Running.HIDE_BY_DEFAULT)
        assertTrue(Running.hideWhenMarked(tailscale, tailscale.packageName))
        assertFalse(Running.hideWhenMarked(null, "com.google.android.apps.maps"))
        assertFalse(Running.hideWhenMarked(tailscale.copy(isMedia = true), "com.spotify.music"))
    }
}
