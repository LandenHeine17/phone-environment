package dev.landen.env.home

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.homeStore by preferencesDataStore(
    name = "home",
    // A corrupted file resets pins instead of crashing Home.
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Pinned apps, saved in DataStore as newline-separated app keys. */
class PinStore(context: Context) : PinSource {

    private val store = context.applicationContext.homeStore

    override val pinned: Flow<List<String>> = store.data
        .catch { emit(emptyPreferences()) }
        .map { decode(it[PINNED]) }

    override suspend fun togglePin(key: String) {
        store.edit { prefs ->
            val current = decode(prefs[PINNED])
            prefs[PINNED] = encode(if (key in current) current - key else current + key)
        }
    }

    companion object {
        private val PINNED: Preferences.Key<String> = stringPreferencesKey("pinned_apps")

        fun decode(raw: String?): List<String> =
            raw?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()

        fun encode(keys: List<String>): String = keys.joinToString("\n")
    }
}
