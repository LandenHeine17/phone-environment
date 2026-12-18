package dev.landen.env.gmail

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayNameTest {
    @Test
    fun names() {
        assertEquals("Ada Lovelace", GmailClient.displayName("\"Ada Lovelace\" <ada@example.com>"))
        assertEquals("Ada", GmailClient.displayName("Ada <ada@example.com>"))
        assertEquals("ada@example.com", GmailClient.displayName("<ada@example.com>"))
        assertEquals("ada@example.com", GmailClient.displayName("ada@example.com"))
    }
}
