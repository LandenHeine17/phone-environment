package dev.landen.env.home

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Installed apps, kept up to date as apps are installed and removed. */
interface AppSource {
    val apps: StateFlow<List<AppEntry>>
}

/** Pinned app keys, in the order they show on Home. */
interface PinSource {
    val pinned: Flow<List<String>>
    suspend fun togglePin(key: String)
}
