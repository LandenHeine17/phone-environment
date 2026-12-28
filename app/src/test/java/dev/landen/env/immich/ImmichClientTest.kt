package dev.landen.env.immich

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import dev.landen.env.immich.StandIn.Answer

class ImmichClientTest {
    private val key = "a-key-that-is-long-enough"
    private fun id(n: Int) = "00000000-0000-4000-8000-%012d".format(n)
    private fun photo(n: Int, more: String = "") = """{"id":"${id(n)}","type":"IMAGE","isTrashed":false,"visibility":"timeline"$more}"""
    private fun version(a: Int, b: Int) = Answer(200, """{"major":$a,"minor":$b,"patch":1}""")
    private val gone = Answer(400, """{"message":"Not found or no album.read access"}""")

    private fun kind(block: () -> Unit): ImmichError.Kind {
        try { block() } catch (e: ImmichError) {
            assertFalse("no key or address in what it says", key in e.text || key in e.message.orEmpty() || "127.0.0.1" in e.text)
            return e.kind
        }
        fail("that should have failed")
        throw AssertionError()
    }

    @Test
    fun newServersArePagedWithACursor() {
        StandIn { a ->
            when {
                a.path == "/api/server/version" -> version(4, 0)
                a.path.startsWith("/api/albums/") -> Answer(200, "{}")
                a.path == "/api/search/metadata" -> {
                    val q = JSONObject(a.body)
                    assertEquals(id(9), q.getJSONObject("filter").getJSONObject("albumIds").getJSONArray("any").getString(0))
                    assertFalse("the old way isn't mixed in", q.has("albumIds") || q.has("page"))
                    if (!q.has("cursor")) Answer(200, """{"assets":{"items":[${photo(1)},${photo(2, ""","x":1""")}],"nextCursor":"more","nextPage":"2"}}""")
                    else Answer(200, """{"assets":{"items":[${photo(3).replace("IMAGE", "VIDEO")},${photo(4).replace("false", "true")},${photo(5).replace("timeline", "hidden")},${photo(6)}],"nextCursor":null,"nextPage":null}}""")
                }
                else -> Answer(404)
            }
        }.use { s ->
            val (url, v) = ImmichClient.find(listOf(s.url))
            assertEquals(listOf(id(1), id(2), id(6)), ImmichClient(url, key).photos(id(9), v))
            assertNull("the version is asked without the key", s.asked.first().key)
            assertTrue(s.asked.drop(1).all { it.key == key })
        }
    }

    @Test
    fun olderServersArePagedByNumber() {
        StandIn { a ->
            when {
                a.path.startsWith("/api/albums/") -> Answer(200, "{}")
                else -> {
                    val q = JSONObject(a.body)
                    assertEquals(id(9), q.getJSONArray("albumIds").getString(0))
                    assertFalse(q.has("filter"))
                    if (q.optInt("page", 1) == 1) Answer(200, """{"assets":{"items":[${photo(1)}],"nextPage":"2"}}""") else Answer(200, """{"assets":{"items":[${photo(2)}],"nextPage":null}}""")
                }
            }
        }.use { s -> assertEquals(listOf(id(1), id(2)), ImmichClient(s.url, key).photos(id(9), ImmichVersion(2, 5))) }
    }

    @Test
    fun sharedAlbumsShowOnceAndByName() {
        val one = """{"id":"a","albumName":"Zoo","assetCount":3}"""
        val two = """{"id":"b","albumName":"","assetCount":1}"""
        StandIn { a -> if ("shared" in a.path) Answer(200, "[$two,$one]") else Answer(200, "[$one]") }.use { s ->
            assertEquals(listOf(ImmichAlbum("b", "Untitled", 1), ImmichAlbum("a", "Zoo", 3)), ImmichClient(s.url, key).albums(ImmichVersion(2, 0)))
            s.asked.clear()
            ImmichClient(s.url, key).albums(ImmichVersion(3, 0))
            assertEquals("newer ones list them together", 1, s.asked.size)
        }
    }

    @Test
    fun eachProblemHasItsOwnWords() {
        val v = ImmichVersion(4, 0)
        fun with(a: Answer, block: (ImmichClient) -> Unit) = StandIn { a }.use { s -> kind { block(ImmichClient(s.url, key)) } }
        assertEquals(ImmichError.Kind.Key, with(Answer(401, "{}")) { it.albums(v) })
        assertEquals(ImmichError.Kind.Permission, with(Answer(403, """{"message":"Missing required permission: album.read"}""")) { it.albums(v) })
        assertEquals(ImmichError.Kind.AlbumGone, with(gone) { it.photos(id(9), v) })
        assertEquals(ImmichError.Kind.Server, with(Answer(500)) { it.albums(v) })
        assertEquals(ImmichError.Kind.NotImmich, with(Answer(200, "<html>Sign in</html>")) { it.version() })
        assertEquals(ImmichError.Kind.NotImmich, with(Answer(200, "<html>Sign in</html>")) { it.albums(v) })
        assertEquals(ImmichError.Kind.NotImmich, with(Answer(404)) { it.version() })
        assertEquals(ImmichError.Kind.TooOld, with(version(1, 134)) { it.version() })
        assertEquals(ImmichError.Kind.NoAnswer, kind { ImmichClient("http://127.0.0.1:1", key).version() })
    }

    @Test
    fun theKeyIsNeverSentOnToAnotherAddress() {
        StandIn { Answer(200, "[]") }.use { other ->
            StandIn { Answer(302, ByteArray(0), mapOf("Location" to "${other.url}/api/albums")) }.use { s ->
                assertEquals(ImmichError.Kind.Moved, kind { ImmichClient(s.url, key).albums(ImmichVersion(4, 0)) })
                assertTrue(other.asked.isEmpty())
            }
        }
    }

    @Test
    fun theFirstAddressThatAnswersIsUsed() {
        StandIn { version(3, 4) }.use { s -> assertEquals(s.url to ImmichVersion(3, 4, 1), ImmichClient.find(listOf("http://127.0.0.1:1", s.url))) }
        StandIn { Answer(404) }.use { s -> assertEquals("says more than nothing there", ImmichError.Kind.NotImmich, kind { ImmichClient.find(listOf("http://127.0.0.1:1", s.url)) }) }
    }

    /** Against a real Immich, when CI has one running (scripts/immich-server.sh). */
    @Test
    fun aRealServer() {
        val url = System.getenv("IMMICH_URL").orEmpty().ifEmpty { return }
        val real = System.getenv("IMMICH_KEY")
        val expected = System.getenv("IMMICH_COUNT").toInt()
        val (base, v) = ImmichClient.find((ImmichAddress.read(url) as ImmichAddress.Typed.Try).urls)
        val c = ImmichClient(base, real)
        val album = c.albums(v).single { it.name == "Wallpapers" }
        val photos = c.photos(album.id, v)
        println("REAL Immich $v: ${album.count} in the album, ${photos.size} photos listed")
        assertEquals(expected, photos.size)
        val dir = File(System.getProperty("java.io.tmpdir"), "immich-live").apply { mkdirs() }
        for (name in listOf("whole", "small", "screen")) {
            val f = File(dir, name)
            when (name) { "whole" -> c.original(photos[0], f); "small" -> c.small(photos[0], ImmichClient.Size.Small, f); else -> c.small(photos[0], ImmichClient.Size.Screen, f) }
            println("REAL Immich $v: $name is ${f.length()} bytes")
            assertTrue(name, f.length() > 500)
        }
        assertEquals(ImmichError.Kind.AlbumGone, kind { c.photos("11111111-1111-4111-8111-111111111111", v) })
        assertEquals(ImmichError.Kind.Key, kind { ImmichClient(base, "not-the-right-key-at-all").albums(v) })
        val weak = ImmichClient(base, System.getenv("IMMICH_WEAK_KEY"))
        // Older ones didn't guard downloads yet.
        if (v.atLeast(2, 0)) try { weak.original(photos[0], File(dir, "weak")); fail("that key can't download") } catch (e: ImmichError) { assertEquals("asset.download", e.detail) }
        weak.small(photos[0], ImmichClient.Size.Screen, File(dir, "weak"))
    }
}
