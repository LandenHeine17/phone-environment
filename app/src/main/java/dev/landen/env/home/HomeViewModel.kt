package dev.landen.env.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.landen.env.core.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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
) : ViewModel() {

    private val query = MutableStateFlow("")

    private val safePins = pins.pinned
        .onStart { emit(emptyList()) } // Home draws right away, pins fill in when read
        .catch { emit(emptyList()) }

    val state: StateFlow<HomeUiState> =
        combine(apps.apps, safePins, query) { all, pinnedKeys, q ->
            val byKey = all.associateBy { it.key }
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
        viewModelScope.launch { runCatching { pins.togglePin(key) } }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { HomeViewModel(container.apps, container.pins) }
        }
    }
}
