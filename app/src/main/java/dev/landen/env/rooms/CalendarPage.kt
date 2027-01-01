package dev.landen.env.rooms

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.landen.env.cards.CalendarDays
import dev.landen.env.cards.CalendarEvent
import dev.landen.env.cards.CalendarGrid
import dev.landen.env.cards.CalendarView
import dev.landen.env.cards.GoogleCalendar
import dev.landen.env.core.AppContainer
import dev.landen.env.core.theme.Contrast
import dev.landen.env.core.ui.Dimens
import dev.landen.env.core.ui.EmptyState
import dev.landen.env.core.ui.EnvPanel
import dev.landen.env.core.ui.SectionLabel
import dev.landen.env.core.ui.WhileVisible
import dev.landen.env.core.ui.rememberZone
import dev.landen.env.core.ui.rememberHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Date
import java.util.Locale

/** The calendar half of Plans: a day, a week, a month, or what's coming up, from every calendar on the phone. */
@Composable
internal fun CalendarSide(container: AppContainer, onOpenSettings: () -> Unit, header: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val view = CalendarView.entries.firstOrNull { it.name == settings.calendarView } ?: CalendarView.Week
    val first = remember { WeekFields.of(Locale.getDefault()).firstDayOfWeek }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val zone = rememberZone()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    // The day you've gone to, or null for today (which moves along at midnight).
    var picked by rememberSaveable { mutableStateOf<Long?>(null) }
    val day = picked?.takeIf { view != CalendarView.List }?.let { LocalDate.ofEpochDay(it) } ?: today
    fun go(to: LocalDate) { picked = to.toEpochDay().takeIf { to != today } }

    var events by remember { mutableStateOf<List<CalendarEvent>?>(null) }
    var allowed by remember { mutableStateOf(true) }
    val days = remember(view, day, first) { CalendarGrid.days(view, day, first) }
    WhileVisible(settings.calendarIds, view, days.first(), zone) {
        while (true) {
            withContext(Dispatchers.IO) {
                runCatching {
                    allowed = container.calendar.hasPermission()
                    // The pages on both sides come along, so the arrows never show an empty one first.
                    val from = CalendarGrid.days(view, CalendarGrid.step(view, day, -1), first).first().minusDays(1)
                    val to = CalendarGrid.days(view, CalendarGrid.step(view, day, 1), first).last().plusDays(2)
                    fun at(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
                    events = if (allowed) container.calendar.between(settings.calendarIds, at(from), at(to)) else emptyList()
                }
            }
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000)
        }
    }
    CalendarPage(
        view = view,
        day = day,
        today = today,
        now = now,
        first = first,
        events = events,
        allowed = allowed,
        onView = { v -> container.settings.update { it.copy(calendarView = v.name) } },
        onGo = ::go,
        onOpen = { GoogleCalendar.open(context, it) },
        onOpenSettings = onOpenSettings,
        header = header,
    )
}

/** What [CalendarSide] shows, on its own so it can be tested. [events] is null while they're being read. */
@Composable
internal fun CalendarPage(
    view: CalendarView,
    day: LocalDate,
    today: LocalDate,
    now: Long,
    first: DayOfWeek,
    events: List<CalendarEvent>?,
    allowed: Boolean = true,
    onView: (CalendarView) -> Unit,
    onGo: (LocalDate) -> Unit,
    onOpen: (CalendarEvent) -> Unit,
    onOpenSettings: () -> Unit = {},
    header: @Composable () -> Unit = {},
) {
    val zone = rememberZone()
    val locale = Locale.getDefault()
    val haptics = rememberHaptics()
    val list = events.orEmpty()
    fun step(by: Long) {
        haptics.tick()
        val to = CalendarGrid.step(view, day, by)
        // Back on this week or month, you're on today again.
        onGo(if (view != CalendarView.Day && today in CalendarGrid.days(view, to, first) && (view != CalendarView.Month || to.month == today.month)) today else to)
    }
    EnvPanel(
        title = CalendarGrid.title(view, day, first, locale),
        titleStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
        onBack = null,
        actions = {
            if (view != CalendarView.List) {
                TodayButton(today) { haptics.tick(); onGo(today) }
                val what = view.name.lowercase()
                IconButton(onClick = { step(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous $what", tint = MaterialTheme.colorScheme.onSurface) }
                IconButton(onClick = { step(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next $what", tint = MaterialTheme.colorScheme.onSurface) }
            }
        },
    ) {
        header()
        if (!allowed) {
            Column(Modifier.fillMaxSize().padding(Dimens.ScreenPad)) {
                EmptyState(Icons.Filled.DateRange, "Calendar is off", "Allow calendar access in Settings and your Google Calendar shows up here.")
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick = onOpenSettings, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Open Settings") }
            }
            return@EnvPanel
        }
        SwitchBar(CalendarView.entries, view, { it.name }, onView)
        when (view) {
            CalendarView.Day, CalendarView.Week -> TimeGrid(CalendarGrid.days(view, day, first), list, today, now, zone, onDay = { onGo(it); onView(CalendarView.Day) }, onOpen = onOpen)
            CalendarView.Month -> MonthGrid(CalendarGrid.month(day, first), day, list, today, zone, onDay = { onGo(it); onView(CalendarView.Day) })
            CalendarView.List -> if (events != null) Upcoming(list, today, now, zone, onOpen)
        }
    }
}

/** Today's date in a little frame, like Google Calendar's: takes you back to today. */
@Composable
private fun TodayButton(today: LocalDate, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = "Go to today" }) {
        Box(
            Modifier.size(26.dp).border(1.5.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("${today.dayOfMonth}", fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

private val HOUR = 52.dp
private val GUTTER = 44.dp

/** One day or seven next to each other, with the hours down the side. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.TimeGrid(
    days: List<LocalDate>,
    events: List<CalendarEvent>,
    today: LocalDate,
    now: Long,
    zone: ZoneId,
    onDay: (LocalDate) -> Unit,
    onOpen: (CalendarEvent) -> Unit,
) {
    val one = days.size == 1
    val shown = remember(events, days, zone) { days.map { CalendarGrid.day(events, it, zone) } }
    if (!one) Row(Modifier.fillMaxWidth().padding(start = GUTTER, end = 4.dp, bottom = 4.dp)) {
        days.forEach { d -> DayHead(d, today, Modifier.weight(1f).clickable(onClickLabel = "Open this day") { onDay(d) }) }
    }
    if (shown.any { it.allDay.isNotEmpty() }) {
        Row(Modifier.fillMaxWidth().padding(start = GUTTER, end = 4.dp, bottom = 6.dp)) {
            shown.forEachIndexed { i, s ->
                Column(Modifier.weight(1f).padding(horizontal = 1.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val fit = if (one) 5 else 2
                    val cut = if (s.allDay.size > fit) fit - 1 else fit
                    s.allDay.take(cut).forEach { Chip(it, big = one, Modifier.clickable(onClickLabel = "Open in Google Calendar") { onOpen(it) }) }
                    if (s.allDay.size > cut) More(s.allDay.size - cut, Modifier.clickable { onDay(days[i]) })
                }
            }
        }
    }
    val density = LocalDensity.current
    val time = Instant.ofEpochMilli(now).atZone(zone).toLocalTime()
    val scroll = rememberScrollState(
        // Opens a little before now, or at seven on another day.
        initial = remember { with(density) { (HOUR * ((if (today in days) time.hour - 1.5f else 7f).coerceAtLeast(0f))).roundToPx() } },
    )
    val line = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val context = LocalContext.current
    val hours = remember {
        val f = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h a", Locale.getDefault())
        (1..23).map { f.format(LocalTime.of(it, 0)) }
    }
    Row(
        Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll).padding(end = 4.dp, bottom = 16.dp).height(HOUR * 24)
            .drawBehind {
                for (h in 0..24) drawLine(line, Offset(GUTTER.toPx() - 6.dp.toPx(), HOUR.toPx() * h), Offset(size.width, HOUR.toPx() * h), 1f)
                val w = (size.width - GUTTER.toPx()) / days.size
                if (!one) for (i in 0 until days.size) drawLine(line, Offset(GUTTER.toPx() + w * i, 0f), Offset(GUTTER.toPx() + w * i, size.height), 1f)
            },
    ) {
        Box(Modifier.width(GUTTER).fillMaxHeight()) {
            hours.forEachIndexed { i, h ->
                Text(
                    h,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.offset(y = HOUR * (i + 1) - 6.dp).width(GUTTER - 9.dp),
                )
            }
        }
        shown.forEachIndexed { i, s ->
            val isToday = days[i] == today
            val red = MaterialTheme.colorScheme.error
            DayColumn(
                s.blocks,
                big = one,
                onOpen = onOpen,
                modifier = Modifier.weight(1f).fillMaxHeight().then(
                    if (!isToday) Modifier else Modifier.drawWithContent {
                        drawContent()
                        val y = HOUR.toPx() * (time.hour + time.minute / 60f)
                        drawLine(red, Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
                        drawCircle(red, 4.dp.toPx(), Offset(0f, y))
                    },
                ),
            )
        }
    }
}

@Composable
private fun DayHead(d: LocalDate, today: LocalDate, modifier: Modifier) {
    val on = d == today
    Column(modifier.padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
            fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1,
            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DayNumber(d, on, 28.dp, 15)
    }
}

@Composable
private fun DayNumber(d: LocalDate, on: Boolean, size: Dp, text: Int, faint: Boolean = false) {
    Box(Modifier.size(size).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent), contentAlignment = Alignment.Center) {
        Text(
            "${d.dayOfMonth}",
            fontSize = text.sp, lineHeight = text.sp, maxLines = 1, softWrap = false,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                on -> MaterialTheme.colorScheme.onPrimary
                faint -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

/** An event's own color, and black or white on it, whichever reads. */
@Composable
private fun CalendarEvent.colors(): Pair<Color, Color> {
    val back = color ?: MaterialTheme.colorScheme.primary.toArgb()
    return Color(back) to Color(Contrast.onColor(back))
}

/** One day's blocks, each at its time and in its lane. */
@Composable
private fun DayColumn(blocks: List<CalendarGrid.Block>, big: Boolean, onOpen: (CalendarEvent) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val times = remember(rememberZone()) { DateFormat.getTimeFormat(context) }
    Layout(
        modifier = modifier,
        content = {
            blocks.forEach { b ->
                key(b.event.id, b.event.begin) {
                    val (back, ink) = b.event.colors()
                    val e = b.event
                    val hours = if (e.end - e.begin <= 60_000L) times.format(Date(e.begin)) else "${times.format(Date(e.begin))} – ${times.format(Date(e.end))}"
                    Column(
                        Modifier
                            .padding(start = 1.dp, end = 1.dp, bottom = 1.dp)
                            .clip(RoundedCornerShape(if (big) 8.dp else 5.dp))
                            .background(back)
                            .clickable(onClickLabel = "Open in Google Calendar") { onOpen(e) }
                            .semantics(mergeDescendants = true) { contentDescription = "${e.title}, $hours" }
                            .padding(horizontal = if (big) 8.dp else 3.dp, vertical = if (big) 3.dp else 2.dp),
                    ) {
                        val long = b.to - b.from
                        Text(
                            e.title,
                            color = ink,
                            fontSize = if (big) 14.sp else 10.sp,
                            lineHeight = if (big) 18.sp else 12.sp,
                            fontWeight = FontWeight.Medium,
                            overflow = if (big) TextOverflow.Ellipsis else TextOverflow.Clip,
                            maxLines = if (big) (if (long >= 90) 2 else 1) else ((long * HOUR.value / 60 - 5) / 12).toInt().coerceIn(1, 8),
                        )
                        if (big && long >= 45) Text(
                            listOfNotNull(hours, e.location).joinToString(" · "),
                            color = ink.copy(alpha = 0.85f), fontSize = 12.sp, lineHeight = 15.sp, maxLines = if (long >= 90) 2 else 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
    ) { items, c ->
        val hour = HOUR.toPx()
        val placed = items.mapIndexed { i, m ->
            val b = blocks[i]
            val w = c.maxWidth / b.lanes
            m.measure(Constraints.fixed(w.coerceAtLeast(0), ((b.to - b.from) * hour / 60f).toInt().coerceAtLeast(0))) to b
        }
        layout(c.maxWidth, c.maxHeight) {
            placed.forEach { (p, b) -> p.place(c.maxWidth * b.lane / b.lanes, (b.from * hour / 60f).toInt()) }
        }
    }
}

/** One line in its event's color: all day, or in a month. */
@Composable
private fun Chip(e: CalendarEvent, big: Boolean, modifier: Modifier = Modifier) {
    val (back, ink) = e.colors()
    Text(
        e.title,
        color = ink,
        fontSize = if (big) 13.sp else 10.sp,
        lineHeight = if (big) 18.sp else 12.sp,
        maxLines = 1,
        softWrap = false,
        overflow = if (big) TextOverflow.Ellipsis else TextOverflow.Clip,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(if (big) 6.dp else 3.dp)).background(back).then(modifier).padding(horizontal = if (big) 8.dp else 3.dp, vertical = if (big) 3.dp else 1.dp),
    )
}

@Composable
private fun More(n: Int, modifier: Modifier = Modifier) {
    Text("+$n", fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier.fillMaxWidth().padding(horizontal = 3.dp))
}

/** A whole month. Tap a day to open it. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.MonthGrid(
    weeks: List<List<LocalDate>>,
    month: LocalDate,
    events: List<CalendarEvent>,
    today: LocalDate,
    zone: ZoneId,
    onDay: (LocalDate) -> Unit,
) {
    val byDay = remember(events, weeks, zone) { weeks.flatten().associateWith { d -> CalendarGrid.day(events, d, zone).let { it.allDay + it.blocks.map { b -> b.event } } } }
    val line = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val names = remember { DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault()) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        weeks.first().forEach { d ->
            Text(
                d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
            )
        }
    }
    Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 4.dp).padding(bottom = 8.dp)) {
        weeks.forEach { week ->
            Row(Modifier.fillMaxWidth().weight(1f).drawBehind { drawLine(line, Offset.Zero, Offset(size.width, 0f), 1f) }) {
                week.forEach { d ->
                    val here = byDay[d].orEmpty()
                    val label = names.format(d) + if (here.isEmpty()) "" else ", ${here.size} ${if (here.size == 1) "event" else "events"}"
                    BoxWithConstraints(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Open this day") { onDay(d) }
                            .semantics(mergeDescendants = true) { contentDescription = label },
                    ) {
                        val fit = ((maxHeight - 27.dp) / 16.dp).toInt().coerceAtLeast(0)
                        Column(Modifier.fillMaxSize().padding(horizontal = 1.dp, vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            DayNumber(d, d == today, 22.dp, 12, faint = d.month != month.month)
                            val cut = if (here.size > fit) (fit - 1).coerceAtLeast(0) else fit
                            here.take(cut).forEach { Chip(it, big = false) }
                            if (here.size > cut) More(here.size - cut)
                        }
                    }
                }
            }
        }
    }
}

/** What's coming up in the next 7 days, one under another. */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Upcoming(events: List<CalendarEvent>, today: LocalDate, now: Long, zone: ZoneId, onOpen: (CalendarEvent) -> Unit) {
    val context = LocalContext.current
    val timeFormat = remember(zone) { DateFormat.getTimeFormat(context) }
    val days = remember(events, now) { CalendarDays.group(events, now, zone).filterKeys { it <= today.plusDays(7) } }
    if (days.isEmpty()) {
        EmptyState(Icons.Filled.DateRange, "Nothing coming up", "Your next 7 days are clear.", Modifier.padding(Dimens.ScreenPad))
        return
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
        days.forEach { (day, list) ->
            item(key = "d$day") { SectionLabel(dayName(day, today)) }
            items(list, key = { "e${it.id}-${it.begin}" }) { e ->
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = "Open in Google Calendar") { onOpen(e) }
                        .padding(horizontal = Dimens.ScreenPad, vertical = 6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        when {
                            e.allDay -> "All day"
                            CalendarDays.startedEarlier(e, now, zone) -> "Until ${timeFormat.format(Date(e.end))}".takeIf { e.end - now < 24 * 3_600_000L } ?: "All day"
                            else -> timeFormat.format(Date(e.begin))
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(76.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val sub = listOfNotNull(e.location?.takeIf { it.isNotBlank() }, e.calendarName).joinToString(" · ")
                        if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun dayName(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    else -> DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()).format(day)
}
