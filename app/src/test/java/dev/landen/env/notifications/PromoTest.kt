package dev.landen.env.notifications

import dev.landen.env.notifications.handlers.Handlers
import dev.landen.env.notifications.model.Captured
import dev.landen.env.notifications.model.CapturedMessage
import dev.landen.env.notifications.model.LearnAction
import dev.landen.env.notifications.model.LearnScope
import dev.landen.env.notifications.model.LearnedRule
import dev.landen.env.notifications.model.Pipeline
import dev.landen.env.notifications.model.Promo
import dev.landen.env.notifications.model.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromoTest {
    private fun notif(pkg: String, title: String, text: String, category: String? = null, channel: String? = null, messages: List<CapturedMessage> = emptyList()) =
        Captured(packageName = pkg, appLabel = pkg.substringAfterLast('.'), key = "k|$title", postTime = 1L, title = title, text = text, category = category, channelId = channel, messages = messages)

    private fun pipeline(hide: Boolean, rules: List<LearnedRule> = emptyList()) =
        Pipeline(Handlers(), denylist = { emptySet() }, userRules = { emptyList() }, learned = { rules }, hidePromos = { hide })

    private fun run(p: Pipeline, c: Captured) = p.normalize(p.prepare(c)!!)

    @Test
    fun adsAreSpotted() {
        assertTrue(Promo.looksLikeAd("Grab 20% off any pizza today"))
        assertTrue(Promo.looksLikeAd("You earned 50 points! Redeem them on your next visit"))
        assertTrue(Promo.looksLikeAd("Special offer just for you"))
        assertFalse(Promo.looksLikeAd("Save the date: Lunabotics workday Saturday"))
        assertFalse(Promo.looksLikeAd("Free pizza at the Raikes special event tonight"))
        assertFalse(Promo.looksLikeAd("Your order has shipped"))
    }

    @Test
    fun promotionsLeaveTheFeedWhenHidden() {
        val ad = notif("com.maverik.app", "Maverik", "Earn double points on fountain drinks this weekend")
        val out = run(pipeline(hide = true), ad)
        assertNull(out.draft)
        assertEquals(Pipeline.PROMO_RULE, out.learnedRuleId)
        assertEquals(Section.Noise, run(pipeline(hide = false), ad).draft!!.section)
    }

    @Test
    fun androidsPromoLabelAndChannelCount() {
        assertNull(run(pipeline(true), notif("com.shop.app", "New for you", "Take a look", category = Promo.CATEGORY)).draft)
        assertNull(run(pipeline(true), notif("com.shop.app", "Hi", "Take a look", channel = "marketing_push")).draft)
    }

    @Test
    fun chatsAndYourOwnRulesAreNeverTouched() {
        val chat = notif(
            "com.samsung.android.messaging", "Mom", "Big sale at Target, 30% off",
            category = "msg", messages = listOf(CapturedMessage("Mom", "Big sale at Target, 30% off", 1L)),
        )
        assertTrue(run(pipeline(true), chat).draft != null)
        val keep = LearnedRule(id = "r1", packageName = "com.maverik.app", appLabel = "Maverik", scope = LearnScope.App, action = LearnAction.Important, createdAt = 1L)
        val ad = notif("com.maverik.app", "Maverik", "Earn double points on fountain drinks this weekend")
        assertEquals("r1", run(pipeline(true, listOf(keep)), ad).learnedRuleId)
    }

    @Test
    fun aShopsPushIsAnAdEvenWithoutAdWords() {
        for ((title, text) in listOf(
            "Hungry?" to "Burritos are hot and ready. Swing by today!", "Adventure awaits" to "Grab a fresh pizza for dinner tonight",
            "Don't forget your treat" to "You have a free cookie waiting. Pick it up by Sunday", "Road trip?" to "Fill up before you go tomorrow",
        )) assertNull(text, run(pipeline(true), notif("com.maverik.app", title, text).copy(appLabel = "Maverik")).draft)
        for ((title, text) in listOf("Your order is ready" to "Pick up your pizza at the counter", "Receipt" to "You paid $5.45", "Prescription ready" to "Your prescription is ready at the pharmacy")) {
            assertTrue(text, run(pipeline(true), notif("com.target.app", title, text).copy(appLabel = "Target")).draft != null)
        }
        // Names that only start the same, and apps that mostly bring you things.
        for (app in listOf("Target Practice Timer", "Subway Surfers", "Sonic Visualiser", "Wishbone", "Nike Run Club", "DoorDash", "Amazon Shopping")) {
            assertTrue(app, run(pipeline(true), notif("com.some.app", "Almost there", "Two stops away").copy(appLabel = app)).draft != null)
        }
    }

    @Test
    fun adMailNeedsMoreThanAnUnsubscribeLink() {
        val foot = " You get this because you signed up. Unsubscribe"
        assertTrue(Promo.isAdMail("Your next pair is waiting", "New colors just dropped. Shop now and get them by Friday.$foot"))
        assertTrue(Promo.isAdMail("The deals you asked for", "Doorbusters end tonight.$foot"))
        assertFalse(Promo.isAdMail("Retreat sign-up", "Please fill out the retreat form by January 8 so we can order food.$foot"))
        assertFalse(Promo.isAdMail("Peer mentor meeting", "Our meeting is Tuesday at 5 PM. Save the date!$foot"))
        assertFalse(Promo.isAdMail("Your order", "Your order ships free. Sale ends soon, 20% off everything!"))
    }
}
