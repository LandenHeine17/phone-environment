package dev.landen.env.cards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class NowCardLogicTest {
    private val zone = ZoneId.of("America/Chicago")
    private val now = LocalDateTime.of(2026, 12, 18, 10, 0).atZone(zone).toInstant().toEpochMilli()
    private val min = 60_000L
    private val fmt: (Long) -> String = { "T" }

    private fun ev(title: String, startMin: Long, lenMin: Long, allDay: Boolean = false) =
        CalendarEvent(title.hashCode().toLong(), title, now + startMin * min, now + (startMin + lenMin) * min, allDay, 1, "Cal", null)

    @Test fun currentEventWins() {
        val card = NowCardLogic.pick(listOf(ev("CSCE 156", -10, 50), ev("Lab", 60, 60)), now, zone, fmt)!!
        assertEquals("Now", card.label)
        assertEquals("CSCE 156", card.title)
        assertEquals("ends in 40 min", card.detail)
    }

    @Test fun nextEventCountsDown() {
        val card = NowCardLogic.pick(listOf(ev("Lab", 10, 60)), now, zone, fmt)!!
        assertEquals("Next", card.label)
        assertEquals("in 10 min", card.detail)
    }

    @Test fun deadlinesShowSeparately() {
        val card = NowCardLogic.pick(listOf(ev("Lab", 10, 60), ev("HW3 due", 300, 0)), now, zone, fmt)!!
        assertNotNull(card.deadline)
        assertTrue(card.deadline!!.startsWith("HW3 due"))
        assertTrue(NowCardLogic.isDeadline(ev("Quiz", 0, 0)))
    }

    @Test fun allDayEventsUseTheirUtcDate() {
        val midnightUtc = LocalDateTime.of(2026, 12, 18, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val e = CalendarEvent(1, "Finals week", midnightUtc, midnightUtc + 86_400_000L, true, 1, null, null)
        val card = NowCardLogic.pick(listOf(e), now, zone, fmt)!!
        assertEquals("Finals week", card.title)
    }

    @Test fun nothingScheduledIsNull() {
        assertNull(NowCardLogic.pick(emptyList(), now, zone, fmt))
    }
}

class WeatherParseTest {
    @Test fun parsesForecast() {
        val json = """{"current":{"temperature_2m":28.4,"weather_code":71,"is_day":1},"daily":{"temperature_2m_max":[33.1],"temperature_2m_min":[19.0]}}"""
        val w = WeatherParse.parseForecast(json, celsius = false, place = "Lincoln", now = 5)
        assertEquals("28°", w.temp(w.temperature))
        assertEquals("Snow", w.condition)
        assertEquals(33.1, w.high!!, 0.01)
        assertEquals(w, WeatherParse.decodeCache(WeatherParse.encodeCache(w)))
    }

    @Test fun readsTheHoursAndDaysAhead() {
        val json = """{"utc_offset_seconds":-21600,"current":{"temperature_2m":28.4,"weather_code":71,"is_day":1},
            "hourly":{"time":["2026-12-18T08:00","2026-12-18T10:00","2026-12-18T11:00","2026-12-18T12:00"],"temperature_2m":[20,28,30,null],"weather_code":[0,71,3,3]},
            "daily":{"time":["2026-12-18","2026-12-19"],"weather_code":[71,0],"temperature_2m_max":[33.1,40],"temperature_2m_min":[19.0,22]}}"""
        val at = LocalDateTime.of(2026, 12, 18, 10, 20).toInstant(ZoneOffset.ofHours(-6)).toEpochMilli()
        val w = WeatherParse.parseForecast(json, celsius = false, place = "Lincoln", now = at)
        assertEquals(listOf(28.0, 30.0), w.nextHours(at, 6).map { it.temperature })
        assertEquals("the hour it is now leaves when it's over", listOf(30.0), w.nextHours(at + 45 * 60_000, 6).map { it.temperature })
        assertEquals(listOf(40.0), w.nextDays(java.time.LocalDate.of(2026, 12, 18), 5).map { it.high })
        assertEquals(33.1, w.high!!, 0.01)
        assertEquals(w, WeatherParse.decodeCache(WeatherParse.encodeCache(w)))
        // What v0.1.82 saved.
        val old = WeatherParse.decodeCache("""{"t":28.4,"h":33.1,"l":19,"c":71,"d":true,"u":false,"p":"Lincoln","f":5}""")!!
        assertTrue(old.hours.isEmpty() && old.days.isEmpty())
        assertEquals("Snow", old.condition)
    }

    @Test fun locationIsRoundedToTwoDecimals() {
        val url = WeatherParse.forecastUrl(40.820123, -96.700456, celsius = true)
        assertTrue(url.contains("latitude=40.82&longitude=-96.70"))
        assertTrue(url.contains("celsius"))
    }

    @Test fun parsesGeocode() {
        val p = WeatherParse.parseGeocode("""{"results":[{"name":"Lincoln","admin1":"Nebraska","latitude":40.8,"longitude":-96.67}]}""")!!
        assertEquals("Lincoln, Nebraska", p.name)
        assertNull(WeatherParse.parseGeocode("{}"))
        assertNull(WeatherParse.decodeCache("not json"))
    }
}
