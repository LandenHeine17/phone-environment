package dev.landen.env.notifications

import dev.landen.env.backup.Backup
import dev.landen.env.backup.BackupFormat
import dev.landen.env.modes.HomeCard
import dev.landen.env.modes.Mode
import dev.landen.env.notifications.handlers.Handlers
import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.CapturedMessage
import dev.landen.env.notifications.model.Categories
import dev.landen.env.notifications.model.LearnAction
import dev.landen.env.notifications.model.LearnScope
import dev.landen.env.notifications.model.LearnSubject
import dev.landen.env.notifications.model.LearnText
import dev.landen.env.notifications.model.LearnedRule
import dev.landen.env.notifications.model.LearnedRules
import dev.landen.env.notifications.model.Pipeline
import dev.landen.env.notifications.model.Section
import dev.landen.env.modes.StarterModes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningTest {
    private val snap = "com.snapchat.android"

    private fun rule(
        scope: LearnScope,
        action: LearnAction = LearnAction.Hide,
        keywords: List<String> = emptyList(),
        sender: String? = null,
        pkg: String = snap,
        createdAt: Long = 1,
    ) = LearnedRule("id-$scope-$action-$createdAt", pkg, "Snapchat", scope, sender, keywords, action, createdAt)

    private fun LearnedRule.matches(pkg: String, sender: String?, title: String?, text: String) = matches(LearnSubject(pkg, listOfNotNull(sender, title), text))
    private fun first(rules: List<LearnedRule>, sender: String, text: String) = LearnedRules.firstMatch(rules, LearnSubject(snap, listOf(sender), text))

    @Test fun keywordsDropNamesNumbersAndFiller() {
        val kw = LearnText.keywords("Alex updated their location 2 min ago \uD83D\uDCCD", names = listOf("Alex", "Snapchat"))
        assertEquals(listOf("updated", "location"), kw)
    }

    @Test fun capitalizedMidSentenceWordsCountAsNames() {
        val kw = LearnText.keywords("Your friend Jordan is sharing their location", names = emptyList())
        assertFalse("jordan" in kw)
        assertTrue("sharing" in kw && "location" in kw)
    }

    @Test fun codePlaceholderIsNeverAKeyword() {
        assertFalse("code" in LearnText.keywords("Your [code] is ready", emptyList()))
    }

    @Test fun kindMatchesSimilarWordForms() {
        val r = rule(LearnScope.Kind, keywords = listOf("updated", "location"))
        assertTrue(r.matches(snap, "Sam", "Sam", "Sam updates their location"))
        assertTrue(r.matches(snap, null, null, "Location updated for Riley"))
        assertFalse(r.matches(snap, "Sam", "Sam", "Sam sent you a chat"))
        assertFalse(r.matches("com.other", "Sam", "Sam", "Sam updated their location"))
    }

    @Test fun senderAndAppScopes() {
        assertTrue(rule(LearnScope.Sender, sender = "Team Snapchat").matches(snap, null, "team snapchat", "anything"))
        assertFalse(rule(LearnScope.Sender, sender = "Team Snapchat").matches(snap, "Alex", "Alex", "anything"))
        assertTrue(rule(LearnScope.App).matches(snap, null, null, ""))
    }

    @Test fun mostSpecificRuleWins() {
        val app = rule(LearnScope.App, LearnAction.Quiet, createdAt = 5)
        val person = rule(LearnScope.Sender, LearnAction.Important, sender = "Mom", createdAt = 1)
        val kind = rule(LearnScope.Kind, LearnAction.Hide, keywords = listOf("location"), createdAt = 0)
        val rules = listOf(app, person, kind)
        assertEquals(person, first(rules, "Mom", "Mom sent a chat"))
        assertEquals(kind, first(rules, "Mom", "Mom updated her location"))
        assertEquals(app, first(rules, "Kai", "Kai sent a snap"))
    }

    @Test fun encodeDecodeRoundTrip() {
        val rules = listOf(
            rule(LearnScope.Kind, keywords = listOf("updated", "location"), sender = "Alex"),
            rule(LearnScope.Sender, LearnAction.Important, sender = "Mom\tTab", createdAt = 9),
            rule(LearnScope.App, LearnAction.Quiet),
        )
        val back = LearnedRule.decodeAll(LearnedRule.encodeAll(rules))
        assertEquals(3, back.size)
        assertEquals(rules[0], back[0])
        assertEquals("Mom Tab", back[1].sender)
        assertEquals(rules[2], back[2])
        assertNull(LearnedRule.decode("garbage"))
    }

    @Test fun describesInPlainWords() {
        val r = rule(LearnScope.Kind, keywords = listOf("updated", "location"))
        assertEquals("Snapchat notifications that mention \u201Cupdated\u201D and \u201Clocation\u201D won't show in the Feed.", LearnedRules.describe(r))
    }

    // --- Pipeline ---

    private fun pipeline(rules: List<LearnedRule>, lockParty: String? = null) =
        Pipeline(Handlers(), denylist = { emptySet() }, userRules = { emptyList() }, learned = { rules }, protectedPackage = { lockParty })

    private fun snapPing(text: String, title: String = "Alex", key: String = "k1") =
        Captured(packageName = snap, appLabel = "Snapchat", key = key, postTime = 1000, title = title, text = text)

    @Test fun hideDropsFromFeedButOthersStillShow() {
        val p = pipeline(listOf(rule(LearnScope.Kind, keywords = listOf("updated", "location"))))
        val hidden = p.normalize(p.prepare(snapPing("Alex updated their location"))!!)
        assertNull(hidden.draft)
        assertNotNull(hidden.learnedRuleId)
        val chat = p.normalize(p.prepare(snapPing("hey are you coming tonight", key = "k2"))!!)
        assertNotNull(chat.draft)
        assertEquals(Section.People, chat.draft!!.section)
    }

    @Test fun quietAndImportantMoveSections() {
        val quiet = pipeline(listOf(rule(LearnScope.App, LearnAction.Quiet)))
        assertEquals(Section.Noise, quiet.normalize(quiet.prepare(snapPing("hi"))!!).draft!!.section)
        val other = Captured(packageName = "com.shop", appLabel = "Shop", key = "s", postTime = 1, title = "Sale", text = "50% off today")
        val imp = pipeline(listOf(rule(LearnScope.App, LearnAction.Important, pkg = "com.shop")))
        assertEquals(Section.People, imp.normalize(imp.prepare(other)!!).draft!!.section)
    }

    @Test fun oldChatHistoryDoesNotHideANewMessage() {
        val p = pipeline(listOf(rule(LearnScope.Kind, keywords = listOf("updated", "location"))))
        val c = snapPing("are you coming?").copy(
            messages = listOf(
                CapturedMessage("Alex", "Alex updated their location", 500),
                CapturedMessage("Alex", "are you coming?", 900),
            ),
        )
        assertNotNull(p.normalize(p.prepare(c)!!).draft)
    }

    @Test fun neverTouchesCallsCodesOrLockParty() {
        val all = listOf(rule(LearnScope.App, pkg = "com.phone"), rule(LearnScope.App, pkg = "com.bank2"), rule(LearnScope.App, pkg = "com.lockparty"))
        val p = pipeline(all, lockParty = "com.lockparty")
        val call = Captured(packageName = "com.phone", key = "c", postTime = 1, title = "Mom", text = "Missed call", category = Categories.MISSED_CALL)
        assertNotNull(p.normalize(p.prepare(call)!!).draft)
        val code = Captured(packageName = "com.bank2", key = "d", postTime = 1, title = "Sign in", text = "Your verification code is 482913")
        assertNotNull(p.normalize(p.prepare(code)!!).draft)
        val lp = Captured(packageName = "com.lockparty", key = "e", postTime = 1, title = "Lock Party", text = "Locked")
        val lpOut = Pipeline(Handlers(lockPartyPackage = { "com.lockparty" }), { emptySet() }, { emptyList() }, { all }, { "com.lockparty" })
        assertNotNull(lpOut.normalize(lpOut.prepare(lp)!!).draft)
        assertNotNull(p.normalize(p.prepare(lp)!!).draft)
    }

    // --- Backup v3 ---

    @Test fun backupCarriesLearnedRulesAndOldFilesStillLoad() {
        val free = Mode(1, "Free", 0xFF8AB4F8, 0, null, emptySet(), Section.entries.toSet(), HomeCard.DEFAULT_ORDER, true)
        val learned = listOf(rule(LearnScope.Kind, keywords = listOf("updated", "location"), sender = "Alex"), rule(LearnScope.App, LearnAction.Quiet))
        val back = BackupFormat.decode(BackupFormat.encode(Backup(listOf(free), emptyList(), emptyList(), learned = learned), 5L))
        assertEquals(learned, back.learned)

        val status = rule(LearnScope.Kind, LearnAction.Persistent, keywords = listOf("updating")).copy(notMessages = true)
        val now = BackupFormat.decode(BackupFormat.encode(Backup(listOf(free), emptyList(), emptyList(), learned = listOf(status), panelHidden = setOf("com.a")), 5L))
        assertEquals(listOf(status), now.learned)
        assertEquals(setOf("com.a"), now.panelHidden)
        assertNull("an older file leaves the switches alone", back.panelHidden)

        val v2 = """{"app":"phone-env","version":2,"modes":[{"id":1,"name":"Free","isDefault":true}],"rules":[],"todos":[],"feedback":[]}"""
        assertTrue(BackupFormat.decode(v2).learned.isEmpty())
        val v1 = """{"app":"phone-env","version":1,"modes":[{"id":1,"name":"Free","isDefault":true}],"rules":[],"todos":[]}"""
        assertEquals(1, BackupFormat.decode(v1).modes.size)
    }

    // --- Only Wind-down holds anything back ---

    @Test fun normalAndMorningShowEverySection() {
        StarterModes.all().filter { it.name != StarterModes.WIND_DOWN }.forEach { assertEquals(it.name, Section.entries.toSet(), it.breakthrough) }
    }
}
