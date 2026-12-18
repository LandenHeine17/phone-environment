package dev.landen.env.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppSearchTest {

    private fun app(label: String) = AppEntry(key = "pkg.$label/.Main#0", label = label, packageName = "pkg.$label")

    private val apps = listOf(
        app("GroupMe"), app("Google Maps"), app("Gmail"), app("Messages"), app("Samsung Messages"),
        app("Snapchat"), app("Instagram"), app("Outlook"), app("Canvas Student"), app("Clock"), app("Café Mobile"),
    )

    private fun top(query: String, n: Int = 1) = AppSearch.filter(apps, query).take(n).map { it.label }

    @Test fun emptyQueryReturnsEverythingAlphabetically() {
        val result = AppSearch.filter(apps, "").map { it.label }
        assertEquals(apps.map { it.label }.sortedWith(String.CASE_INSENSITIVE_ORDER), result)
    }

    @Test fun twoOrThreeLettersFindTheApp() {
        assertEquals(listOf("Snapchat"), top("sn"))
        assertEquals(listOf("Outlook"), top("ou"))
        assertEquals(listOf("Instagram"), top("ins"))
        assertEquals(listOf("Canvas Student"), top("can"))
    }

    @Test fun prefixBeatsWordMatch() {
        // "Messages" starts with "mes"; "Samsung Messages" only has a word that does.
        assertEquals(listOf("Messages", "Samsung Messages"), top("mes", 2))
    }

    @Test fun camelCaseWordsMatch() {
        assertEquals("GroupMe", AppSearch.filter(apps, "me").first { it.label == "GroupMe" }.label)
        assertEquals(2, AppSearch.score("GroupMe", "me"))
    }

    @Test fun initialsMatch() {
        assertEquals(3, AppSearch.score("Google Maps", "gm"))
        // "Gmail" starts with "gm", so it still ranks first.
        assertEquals(listOf("Gmail", "Google Maps"), top("gm", 2))
    }

    @Test fun caseAndAccentsAreIgnored() {
        assertEquals(listOf("Café Mobile"), top("CAFE"))
    }

    @Test fun containsIsLastResort() {
        assertEquals(4, AppSearch.score("Snapchat", "chat"))
        assertNull(AppSearch.score("Snapchat", "xyz"))
    }

    @Test fun noMatchGivesEmptyList() {
        assertEquals(emptyList<String>(), top("zzzz", 5))
    }
}
