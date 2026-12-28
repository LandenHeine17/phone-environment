package dev.landen.env.immich

import dev.landen.env.immich.ImmichAddress.Typed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmichAddressTest {
    private fun urls(typed: String) = (ImmichAddress.read(typed) as Typed.Try).urls

    @Test
    fun aPublicAddressIsAlwaysEncrypted() {
        assertEquals(listOf("https://photos.example.com"), urls("photos.example.com"))
        assertEquals(listOf("https://photos.example.com:8443"), urls(" https://photos.example.com:8443/ "))
        assertTrue(ImmichAddress.read("http://photos.example.com") is Typed.Wrong)
        assertTrue(ImmichAddress.read("http://8.8.8.8:2283") is Typed.Wrong)
    }

    @Test
    fun aHomeOrTailscaleAddressMayBePlain() {
        assertEquals(listOf("http://192.168.1.20:2283"), urls("http://192.168.1.20:2283"))
        assertEquals(listOf("http://192.168.1.20:2283", "https://192.168.1.20:2283"), urls("192.168.1.20:2283"))
        assertEquals(listOf("https://nas.tail1234.ts.net", "http://nas.tail1234.ts.net:2283", "http://nas.tail1234.ts.net"), urls("nas.tail1234.ts.net"))
        assertEquals(listOf("http://nas:2283", "https://nas:2283"), urls("nas:2283"))
    }

    @Test
    fun whatTheBrowserShowsWorksToo() {
        assertEquals(listOf("https://photos.example.com"), urls("https://photos.example.com/albums/0123-abc?x=1"))
        assertEquals(listOf("https://photos.example.com"), urls("https://photos.example.com/api"))
        assertEquals(listOf("https://example.com/immich"), urls("https://example.com/immich/photos"))
    }

    @Test
    fun nonsenseIsRefused() {
        for (t in listOf("", "  ", "ftp://nas", "https://", "two words", "https://me:secret@nas.local", "javascript:alert(1)")) assertTrue(t, ImmichAddress.read(t) is Typed.Wrong)
    }

    @Test
    fun whatCountsAsNear() {
        for (h in listOf("10.0.2.2", "172.16.0.1", "172.31.9.9", "192.168.0.1", "100.64.0.1", "100.127.1.1", "nas", "nas.local", "x.ts.net", "[fd7a:115c:a1e0::1]", "[fe80::1]", "127.0.0.1")) assertTrue(h, ImmichAddress.isNear(h))
        for (h in listOf("172.32.0.1", "192.169.0.1", "100.128.0.1", "100.63.0.1", "1.1.1.1", "example.com", "ts.net.example.com", "10.example.com", "192.168.1.1.example.com", "[2001:db8::1]")) assertFalse(h, ImmichAddress.isNear(h))
    }
}
