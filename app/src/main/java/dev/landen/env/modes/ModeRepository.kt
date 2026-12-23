package dev.landen.env.modes

import androidx.room.withTransaction
import dev.landen.env.data.EnvDatabase
import dev.landen.env.data.ModeEntity
import dev.landen.env.data.RuleEntity
import dev.landen.env.notifications.model.Section
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Modes and their rules in Room. The first time, the starter modes are added. */
class ModeRepository(
    private val db: suspend () -> EnvDatabase,
    /** One-time fix flags (a prefs file), so the Class change below runs once and never fights your edits. */
    private val classFixDone: () -> Boolean = { true },
    private val markClassFixDone: () -> Unit = {},
    /** Runs once each time the app starts, when the modes are there. */
    private val onReady: (List<Mode>) -> Unit = {},
) {
    private val seedLock = Mutex()

    fun observeModes(): Flow<List<Mode>> = flow { ensureSeeded(); emitAll(db().modes().observeModes()) }.map { l -> l.map { it.toMode() } }
    fun observeRules(): Flow<List<Rule>> = flow { ensureSeeded(); emitAll(db().modes().observeRules()) }.map { l -> l.mapNotNull { it.toRule() } }

    suspend fun modes(): List<Mode> { ensureSeeded(); return db().modes().modes().map { it.toMode() } }
    suspend fun rules(): List<Rule> { ensureSeeded(); return db().modes().rules().mapNotNull { it.toRule() } }

    private var ready = false

    suspend fun ensureSeeded() = seedLock.withLock {
        seed()
        if (!ready) {
            onReady(db().modes().modes().map { it.toMode() })
            ready = true
        }
    }

    private suspend fun seed() {
        val dao = db().modes()
        if (dao.count() > 0) {
            if (!classFixDone()) {
                letClassThrough()
                markClassFixDone()
            }
            return
        }
        val ids = HashMap<String, Long>()
        StarterModes.all().forEach { m -> ids[m.name] = dao.insertMode(m.toEntity()) }
        StarterModes.rules(ids).forEach { dao.insertRule(it.toEntity()) }
    }

    /**
     * One-time (Dec 18): the old starter Class mode held everything but People and School.
     * You asked for Class to let everything through like normal, so any mode named Class gets every section.
     */
    private suspend fun letClassThrough() {
        val dao = db().modes()
        val all = Section.entries.toSet()
        dao.modes().map { it.toMode() }
            .filter { it.name.trim().equals("Class", ignoreCase = true) && it.breakthrough != all }
            .forEach { dao.updateMode(it.copy(breakthrough = all).toEntity()) }
    }

    suspend fun saveMode(mode: Mode): Long {
        val dao = db().modes()
        return if (mode.id == 0L) {
            val order = (dao.modes().maxOfOrNull { it.sortOrder } ?: 0) + 1
            dao.insertMode(mode.copy(sortOrder = order, isDefault = false).toEntity())
        } else {
            dao.updateMode(mode.toEntity())
            mode.id
        }
    }

    suspend fun deleteMode(id: Long) {
        val database = db()
        database.runInTransactionSuspend {
            database.modes().deleteRulesForMode(id)
            database.modes().deleteModeRow(id)
        }
    }

    suspend fun saveRule(rule: Rule): Long {
        val dao = db().modes()
        return if (rule.id == 0L) dao.insertRule(rule.toEntity()) else { dao.updateRule(rule.toEntity()); rule.id }
    }

    suspend fun deleteRule(id: Long) = db().modes().deleteRule(id)

    /** Import: replaces every mode and rule. Returns each mode's new id by the id it had in [modes]. */
    suspend fun replaceAll(modes: List<Mode>, rules: List<Rule>): Map<Long, Long> {
        val dao = db().modes()
        val database = db()
        val idMap = HashMap<Long, Long>()
        database.runInTransactionSuspend {
            dao.deleteAllRules()
            dao.deleteAllModes()
            val list = if (modes.none { it.isDefault }) StarterModes.all().take(1) + modes else modes
            var defaultSeen = false
            list.forEach { m ->
                val isDefault = m.isDefault && !defaultSeen
                if (isDefault) defaultSeen = true
                idMap[m.id] = dao.insertMode(m.copy(id = 0, isDefault = isDefault).toEntity())
            }
            rules.forEach { r -> idMap[r.modeId]?.let { dao.insertRule(r.copy(id = 0, modeId = it).toEntity()) } }
        }
        return idMap
    }
}

private suspend fun EnvDatabase.runInTransactionSuspend(block: suspend () -> Unit) {
    withTransaction { block() }
}

fun ModeEntity.toMode() = Mode(
    id = id,
    name = name,
    accent = accent,
    priority = priority,
    pinnedApps = pinnedApps?.lines()?.filter { it.isNotBlank() },
    hiddenApps = hiddenApps.lines().filter { it.isNotBlank() }.toSet(),
    breakthrough = breakthrough.split(',').mapNotNull { Section.parse(it.trim()) }.toSet(),
    cards = HomeCard.parseList(cards),
    isDefault = isDefault,
    sortOrder = sortOrder,
)

fun Mode.toEntity() = ModeEntity(
    id = id,
    name = name.trim().ifEmpty { "Mode" }.take(30),
    accent = accent,
    priority = priority,
    pinnedApps = pinnedApps?.joinToString("\n"),
    hiddenApps = hiddenApps.joinToString("\n"),
    breakthrough = breakthrough.joinToString(",") { it.name },
    cards = HomeCard.encode(cards),
    isDefault = isDefault,
    sortOrder = sortOrder,
)

fun RuleEntity.toRule(): Rule? {
    val t = RuleType.entries.firstOrNull { it.name == type } ?: return null
    return Rule(
        id = id,
        modeId = modeId,
        type = t,
        enabled = enabled,
        days = days.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.toSet(),
        startMinute = startMinute,
        endMinute = endMinute,
        text = text.ifBlank { null },
        calendarId = calendarId,
        lat = lat,
        lon = lon,
        radiusMeters = radiusMeters,
    )
}

fun Rule.toEntity() = RuleEntity(
    id = id,
    modeId = modeId,
    type = type.name,
    enabled = enabled,
    days = days.sorted().joinToString(","),
    startMinute = startMinute.coerceIn(0, 1439),
    endMinute = endMinute.coerceIn(0, 1439),
    text = text.orEmpty().take(300),
    calendarId = calendarId,
    lat = lat,
    lon = lon,
    radiusMeters = radiusMeters.coerceIn(50, 5000),
)
