package dev.landen.env.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchShortcutTest {
    @Test
    fun settingsWordsOpenSettings() {
        assertTrue(SearchShortcut.OpenSettings in SearchShortcut.forQuery("settings"))
        assertTrue(SearchShortcut.OpenSettings in SearchShortcut.forQuery("sett"))
        assertTrue(SearchShortcut.OpenSettings in SearchShortcut.forQuery("phone env"))
        assertTrue(SearchShortcut.OpenModes in SearchShortcut.forQuery("modes"))
    }

    @Test
    fun todoPrefixAddsATodo() {
        assertEquals(listOf(SearchShortcut.AddTodo("buy milk tomorrow")), SearchShortcut.forQuery("todo buy milk tomorrow"))
        assertEquals(listOf(SearchShortcut.AddTodo("email Dr. Lee")), SearchShortcut.forQuery("add: email Dr. Lee"))
    }

    @Test
    fun notePrefixAddsANote() {
        assertEquals(listOf(SearchShortcut.AddNote("gate code 4417")), SearchShortcut.forQuery("note gate code 4417"))
        assertEquals(listOf(SearchShortcut.AddNote("gate code")), SearchShortcut.forQuery("Note: gate code"))
        assertEquals(emptyList<SearchShortcut>(), SearchShortcut.forQuery("notes"))
        assertEquals(emptyList<SearchShortcut>(), SearchShortcut.forQuery("note"))
    }

    @Test
    fun appNamesDontTrigger() {
        assertEquals(emptyList<SearchShortcut>(), SearchShortcut.forQuery("spotify"))
        assertEquals(emptyList<SearchShortcut>(), SearchShortcut.forQuery("adobe"))
        assertEquals(emptyList<SearchShortcut>(), SearchShortcut.forQuery("s"))
    }

    @Test
    fun feedbackAndPrivateSpace() {
        assertTrue(SearchShortcut.OpenFeedback in SearchShortcut.forQuery("feedback"))
        assertTrue(SearchShortcut.OpenFeedback in SearchShortcut.forQuery("bug"))
        assertTrue(SearchShortcut.UnlockPrivateSpace !in SearchShortcut.forQuery("private"))
        assertTrue(SearchShortcut.UnlockPrivateSpace in SearchShortcut.forQuery("private", privateLocked = true))
        assertTrue(SearchShortcut.UnlockPrivateSpace in SearchShortcut.forQuery("priv", privateLocked = true))
    }
}
