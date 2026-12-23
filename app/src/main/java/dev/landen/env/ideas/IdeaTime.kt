package dev.landen.env.ideas

import dev.landen.env.notifications.model.Section
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Whose clock a message's times are on. "Dinner at 7" from a friend means 7 where the phone is.
 * School and club messages mean Lincoln time, also while you're home on Mountain time. What the app
 * shows and writes is always on the phone's own clock.
 */
object IdeaTime {
    val SCHOOL: ZoneId = ZoneId.of(CalendarRules.ZONE)

    fun phone(): ZoneId = ZoneId.systemDefault()

    fun zoneFor(input: IdeaInput): ZoneId =
        if (input.section == Section.School || input.section == Section.Clubs) SCHOOL else phone()

    /**
     * The day something is on. A plan with no time is kept as 11:59 PM of its day, so it's read a few
     * hours early: that way it stays on the same day after you travel to another time zone.
     */
    fun day(start: Long, hasTime: Boolean, zone: ZoneId = phone()): LocalDate {
        val at = Instant.ofEpochMilli(start).atZone(zone)
        return (if (hasTime) at else at.minusHours(6)).toLocalDate()
    }
}
