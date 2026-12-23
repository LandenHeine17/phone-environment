package dev.landen.env.rooms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Filling the Apps room: most-used on top, the rest in folders, and never over what you arranged. */
class AppsLayoutTest {
    private fun app(pkg: String, label: String, minutes: Long = 0, pinned: Boolean = false) = AppFacts("$pkg/.Main#0", label, pkg, usedMs = minutes * 60_000, pinned = pinned)

    private val phone = listOf(
        app("com.spotify.music", "Spotify", 900), app("com.instagram.android", "Instagram", 1200), app("com.groupme.android", "GroupMe", 300),
        app("com.google.android.apps.messaging", "Messages", 800), app("com.android.chrome", "Chrome", 700), app("com.instructure.candroid", "Canvas", 250),
        app("com.google.android.youtube", "YouTube", 2000), app("com.Slack", "Slack", 200), app("com.microsoft.office.outlook", "Outlook", 150),
        app("com.snapchat.android", "Snapchat", 90), app("com.discord", "Discord", 80), app("com.google.android.apps.docs", "Drive", 20),
        app("com.google.android.keep", "Keep", 10), app("com.sec.android.app.popupcalculator", "Calculator", 5), app("com.sec.android.app.voicenote", "Voice Recorder"),
        app("com.venmo", "Venmo", 4), app("org.example.oddone", "Odd one"),
    )

    private fun singles(g: AppGrid) = g.items.mapNotNull { (it.thing as? GridThing.App)?.key?.substringBefore('/') }
    private fun folders(g: AppGrid) = g.items.mapNotNull { it.thing as? GridThing.Folder }

    @Test
    fun theEightYouUseMostAreOnTopInOrder() {
        val g = AppsLayout.fill(AppGrid(), phone)
        assertEquals(
            listOf("com.google.android.youtube", "com.instagram.android", "com.spotify.music", "com.google.android.apps.messaging", "com.android.chrome", "com.groupme.android", "com.instructure.candroid", "com.Slack"),
            singles(g),
        )
        assertTrue("they come before the folders", g.items.filter { it.thing is GridThing.Folder }.all { it.row >= 2 })
    }

    @Test
    fun everyAppIsThereOnceAndNoFolderHasOnlyOne() {
        val g = AppsLayout.fill(AppGrid(), phone)
        assertEquals(phone.map { it.key }.toSet(), g.appKeys)
        assertEquals(phone.size, singles(g).size + folders(g).sumOf { it.apps.size })
        folders(g).forEach { assertTrue("${it.name} has ${it.apps.size}", it.apps.size > 1) }
        assertTrue("com.snapchat.android/.Main#0" in folders(g).first { it.name == "Chat" }.apps)
        assertEquals("Tools", folders(g).last().name)
        assertEquals("it loads again the same", g, AppGrid.decode(g.encode()))
    }

    @Test
    fun withoutUsageAccessPinsAndEverydayAppsComeFirst() {
        val g = AppsLayout.fill(AppGrid(), phone.map { it.copy(usedMs = 0, pinned = it.packageName == "com.discord") })
        assertEquals("com.discord", singles(g).first())
        assertTrue("com.google.android.apps.messaging" in singles(g))
        assertFalse("nobody's everyday app", "org.example.oddone" in singles(g))
        assertTrue(folders(g).isNotEmpty())
    }

    @Test
    fun whatYouPlacedStaysWhereItIs() {
        val mine = AppGrid().add(GridThing.Widget(4), 4, 2).add(GridThing.App("com.venmo/.Main#0")).addFolder("Chat", listOf("com.discord/.Main#0"))
        val g = AppsLayout.fill(mine, phone)
        mine.items.filter { it.thing !is GridThing.Folder }.forEach { assertTrue("$it moved", it in g.items) }
        val chat = g.items.first { (it.thing as? GridThing.Folder)?.name == "Chat" }
        assertEquals(mine.items.last().let { it.col to it.row }, chat.col to chat.row)
        assertEquals("your folder first gets its own kind added", "com.discord/.Main#0", (chat.thing as GridThing.Folder).apps.first())
        assertEquals("filling again adds nothing", g, AppsLayout.fill(g, phone))
    }

    @Test
    fun itFillsOnceAndSortsOnlyAnUntouchedRoom() {
        fun next(saved: String, filled: String?, byUse: Boolean, allowed: Boolean) = AppsFill.decide(saved, filled, byUse, allowed)
        assertEquals(AppsFill.Todo.FirstFill, next("", null, false, false))
        assertEquals("you emptied it", AppsFill.Todo.Nothing, next("", "x", false, true))
        assertEquals("you had your own grid already", AppsFill.Todo.Nothing, next("mine", null, false, true))
        assertEquals("usage access turned on later", AppsFill.Todo.SortByUse, next("x", "x", false, true))
        assertEquals("already sorted", AppsFill.Todo.Nothing, next("x", "x", true, true))
        assertEquals("you moved something", AppsFill.Todo.Nothing, next("y", "x", false, true))
    }
}
