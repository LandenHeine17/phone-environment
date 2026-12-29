package dev.landen.env.modes

import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.room.withTransaction
import dev.landen.env.data.EnvDatabase
import dev.landen.env.looks.ModeLooksStore

/**
 * Changes an update makes to modes you already have. Each happens once and is remembered in [done],
 * so what you change afterwards stays the way you put it.
 */
class StartupSteps(private val done: SharedPreferences, private val looks: ModeLooksStore, private val showNotes: () -> Unit = {}, private val showAlarms: () -> Unit = {}) {

    suspend fun run(db: EnvDatabase) {
        suspend fun modes() = db.modes().modes().map { it.toMode() }
        once("winddown_gray") { looks.grayWindDown(modes()) }
        // Before the modes go, because the background may be one of theirs.
        once("one_background") { looks.shareBackground(modes()) }
        once("three_modes") { onlyThree(db) }
        once("morning_music") { musicInTheMorning(db) }
        // Notes is a page of real notes now, so it's on the map again even if you took the old one off.
        once("notes_room") { showNotes() }
        // Alarms are new: their bubble goes on your map, in the free spot nearest Home.
        once("alarms_room") { showAlarms() }
    }

    private suspend fun once(name: String, step: suspend () -> Unit) {
        if (done.getBoolean(name, false)) return
        step()
        done.edit(commit = true) { putBoolean(name, true) }
    }

    /**
     * Dec 23: just Normal, Morning and Wind-down. The old starters Class, Build and Work go with
     * their rules, Free is called Normal, and Morning is new. A mode you made yourself stays.
     */
    private suspend fun onlyThree(db: EnvDatabase) = db.withTransaction {
        val dao = db.modes()
        val modes = dao.modes().map { it.toMode() }
        fun named(name: String) = modes.filter { it.name.trim().equals(name, ignoreCase = true) }
        modes.filter { !it.isDefault && it.name.trim().lowercase() in OLD_STARTERS }.forEach {
            dao.deleteRulesForMode(it.id)
            dao.deleteModeRow(it.id)
        }
        if (named(StarterModes.MAIN).isEmpty()) {
            named("Free").firstOrNull { it.isDefault }?.let { dao.updateMode(it.copy(name = StarterModes.MAIN).toEntity()) }
        }
        if (named(StarterModes.MORNING).isEmpty()) {
            val id = dao.insertMode(StarterModes.morning.toEntity())
            dao.insertRule(StarterModes.morningRule(id).toEntity())
        }
    }

    /** There's no Music room anymore, so Morning shows what's playing too. Only if its cards are still the ones it came with. */
    private suspend fun musicInTheMorning(db: EnvDatabase) {
        val dao = db.modes()
        dao.modes().map { it.toMode() }
            .filter { it.name == StarterModes.MORNING && it.cards == listOf(HomeCard.Weather, HomeCard.Today, HomeCard.Todo) }
            .forEach { dao.updateMode(it.copy(cards = StarterModes.morning.cards).toEntity()) }
    }

    private companion object {
        val OLD_STARTERS = setOf("class", "build", "work")
    }
}
