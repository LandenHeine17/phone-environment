package dev.landen.env.modes

import android.content.Context
import androidx.core.content.edit
import dev.landen.env.core.ProblemLog
import dev.landen.env.core.SafeModeStore
import dev.landen.env.data.ModeEntity
import dev.landen.env.notifications.model.Section
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** The mode Home and the Feed use right now. */
data class ActiveMode(
    val mode: Mode,
    /** You picked it from the mode chip (lasts until the matching rules change). */
    val manual: Boolean,
    val reason: String,
)

/**
 * Decides the active mode: on Home's resume, once a minute while the app is open, and when a time
 * rule starts or ends ([ModeAlarm]).
 * The result is cached in a small prefs file, so Home shows the right pins and color the moment it
 * opens, without touching the database. In safe mode it always uses plain Normal.
 */
class ModeController(
    context: Context,
    private val repo: ModeRepository,
    private val sensors: ModeSensors,
    private val safeMode: SafeModeStore,
    private val problems: ProblemLog,
    private val scope: CoroutineScope,
    /** Sets the wake-up for the next time rule. */
    private val wakeAt: (java.time.ZonedDateTime?) -> Unit = {},
) {
    private val prefs = context.getSharedPreferences("mode_state", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    /** You picked a mode yourself. */
    var onPicked: () -> Unit = {}
    private var nextWake: java.time.ZonedDateTime? = null

    private val _active = MutableStateFlow(if (safeMode.isOn) plainNormal() else readCache() ?: plainNormal())
    val active: StateFlow<ActiveMode> = _active.asStateFlow()

    /** @param inBackground the app isn't on screen, so Wi-Fi and place rules keep their last answer. */
    suspend fun evaluate(inBackground: Boolean = false) = mutex.withLock {
        if (safeMode.isOn) {
            _active.value = plainNormal()
            return@withLock
        }
        runCatching {
            val modes = repo.modes()
            val rules = repo.rules()
            val ctx = sensors.read(ModeSensors.Needs.of(rules))
            val wake = ModeEngine.nextTimeChange(rules, ctx.now)
            if (wake != nextWake) runCatching { wakeAt(wake) }
            nextWake = wake
            val carried = if (inBackground) parseIds(prefs.getString("last_matched", "")) else null
            val pick = ModeEngine.pick(modes, rules, ctx, carried) ?: return@runCatching
            prefs.edit { putString("last_matched", pick.matchedRules.joinToString(",")) }
            val override = readOverride()
            val chosen = override?.takeIf { ModeOverride.stillValid(it.second, pick.matchedRules) }
                ?.let { (id, _) -> modes.firstOrNull { it.id == id } }
            if (override != null && chosen == null) clearOverride()
            val next = if (chosen != null) {
                ActiveMode(chosen, manual = true, reason = "you picked it")
            } else {
                ActiveMode(pick.mode, manual = false, reason = pick.reason)
            }
            _active.value = next
            writeCache(next)
        }.onFailure { problems.add("modes", it) }
    }

    /**
     * From the mode chip. Switches right away (Home recolors in the same frame), then works out
     * how long the pick lasts in the background.
     */
    fun choose(mode: Mode) {
        if (safeMode.isOn) return
        onPicked()
        val picked = ActiveMode(mode, manual = true, reason = "you picked it")
        _active.value = picked
        // Saved straight away (with the last known matches) so a check running right now keeps it.
        prefs.edit {
            putLong("override_id", mode.id)
            putString("override_sig", prefs.getString("last_matched", "").orEmpty())
        }
        scope.launch {
            mutex.withLock {
                writeCache(picked)
                // Fresh read, so the pick lasts until the rules matching right now change.
                val signature = runCatching {
                    val modes = repo.modes()
                    val rules = repo.rules()
                    ModeEngine.pick(modes, rules, sensors.read(ModeSensors.Needs.of(rules)))?.matchedRules
                }.getOrNull() ?: parseIds(prefs.getString("last_matched", ""))
                prefs.edit {
                    putLong("override_id", mode.id)
                    putString("override_sig", signature.joinToString(","))
                }
            }
            evaluate()
        }
    }

    /** null = back to automatic. */
    fun choose(modeId: Long?) {
        scope.launch {
            if (modeId == null) {
                clearOverride()
            } else {
                val mode = runCatching { repo.modes().firstOrNull { it.id == modeId } }.getOrNull()
                if (mode != null) {
                    choose(mode)
                    return@launch
                }
            }
            evaluate()
        }
    }

    fun refreshSoon() {
        scope.launch { evaluate() }
    }

    private fun readOverride(): Pair<Long, Set<Long>>? {
        val id = prefs.getLong("override_id", -1L).takeIf { it > 0 } ?: return null
        return id to parseIds(prefs.getString("override_sig", ""))
    }

    private fun clearOverride() = prefs.edit { remove("override_id"); remove("override_sig") }

    private fun parseIds(s: String?): Set<Long> = s.orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

    private fun writeCache(a: ActiveMode) {
        val e = a.mode.toEntity()
        val o = JSONObject()
            .put("id", e.id).put("name", e.name).put("accent", e.accent).put("priority", e.priority)
            .put("pinned", e.pinnedApps ?: JSONObject.NULL).put("hidden", e.hiddenApps).put("breakthrough", e.breakthrough)
            .put("cards", e.cards).put("default", e.isDefault).put("manual", a.manual).put("reason", a.reason)
        prefs.edit { putString("cache", o.toString()) }
    }

    private fun readCache(): ActiveMode? = runCatching {
        val o = JSONObject(prefs.getString("cache", null) ?: return null)
        val e = ModeEntity(
            id = o.getLong("id"),
            name = o.getString("name"),
            accent = o.getLong("accent"),
            priority = o.getInt("priority"),
            pinnedApps = if (o.isNull("pinned")) null else o.getString("pinned"),
            hiddenApps = o.getString("hidden"),
            breakthrough = o.getString("breakthrough"),
            cards = o.getString("cards"),
            isDefault = o.getBoolean("default"),
            sortOrder = 0,
        )
        ActiveMode(e.toMode(), o.getBoolean("manual"), o.getString("reason"))
    }.getOrNull()

    companion object {
        fun plainNormal() = ActiveMode(
            StarterModes.normal.copy(id = -1),
            manual = false,
            reason = "default",
        )
    }
}
