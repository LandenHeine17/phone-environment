package dev.landen.env.home

import org.junit.Assert.assertEquals
import org.junit.Test

class PinStoreCodecTest {
    @Test fun roundTripKeepsOrder() {
        val keys = listOf("b/.Main#0", "a/.Main#0", "c/.Main#10")
        assertEquals(keys, PinStore.decode(PinStore.encode(keys)))
    }

    @Test fun nullOrBlankDecodesToEmpty() {
        assertEquals(emptyList<String>(), PinStore.decode(null))
        assertEquals(emptyList<String>(), PinStore.decode("\n \n"))
    }

    @Test fun duplicatesAreDropped() {
        assertEquals(listOf("a", "b"), PinStore.decode("a\nb\na"))
    }
}
