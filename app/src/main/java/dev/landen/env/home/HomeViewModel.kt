package dev.landen.env.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.landen.env.core.AppContainer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the active mode changes on Home: its own pins (null = your main pins) and apps hidden from Home. */
data class ModeHome(val pinnedApps: List<String>? = null, val hiddenApps: Set<String> = emptySet())

data class HomeUiState(
    val pinned: List<AppEntry> = emptyList(),
    val pinnedKeys: Set<String> = emptySet(),
    val query: String = "",
    val results: List<AppEntry> = emptyList(),
    val appsLoaded: Boolean = false,
)

class HomeViewModel(
    apps: AppSource,
    private val pins: PinSource,
    modeHome: Flow<ModeHome> = flowOf(ModeHome()),
    /** Pin/unpin while a mode has its own pins. Null = always the main pins. */
    private val toggleModePin: (suspend (String) -> Boolean)? = null,
) : ViewModel() {

    private val query = MutableStateFlow("")

    private val safePins = pins.pinned
        .onStart { emit(emptyList()) } // Home draws right away, pins fill in when read
        .catch { emit(emptyList()) }

    private val modeSafe = modeHome.catch { emit(ModeHome()) }

    val state: StateFlow<HomeUiState> =
        combine(apps.apps, safePins, query, modeSafe) { all, mainPins, q, mode ->
            val byKey = all.associateBy { it.key }
            val pinnedKeys = (mode.pinnedApps ?: mainPins).filter { it !in mode.hiddenApps }
            HomeUiState(
                pinned = pinnedKeys.mapNotNull { byKey[it] }, // uninstalled apps just drop out
                pinnedKeys = pinnedKeys.toSet(),
                query = q,
                results = AppSearch.filter(all, q),
                appsLoaded = all.isNotEmpty(),
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, HomeUiState())

    fun setQuery(text: String) {
        query.value = text
    }

    fun togglePin(key: String) {
        viewModelScope.launch {
            runCatching {
                val handled = toggleModePin?.invoke(key) == true
                if (!handled) pins.togglePin(key)
            }
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                HomeViewModel(
                    apps = container.apps,
                    pins = container.pins,
                    modeHome = container.modes.active.map { ModeHome(it.mode.pinnedApps, it.mode.hiddenApps) },
                    toggleModePin = { key -> container.toggleModePin(key) },
                )
            }
        }
    }
}
