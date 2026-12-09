package nl.constantdynamics.powerbooster.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import nl.constantdynamics.powerbooster.planner.DayType
import nl.constantdynamics.powerbooster.planner.Settings

private val Context.dataStore by preferencesDataStore(name = "powerbooster")

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    allowStructuredMapKeys = true
}

/** Settings and app preferences, as JSON in DataStore. Unknown or broken values fall back to defaults. */
class Store(private val context: Context) {
    private val settingsKey = stringPreferencesKey("settings")
    private val prefsKey = stringPreferencesKey("prefs")

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        p[settingsKey]?.let { runCatching { AppJson.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings()
    }
    val prefs: Flow<AppPrefs> = context.dataStore.data.map { p ->
        p[prefsKey]?.let { runCatching { AppJson.decodeFromString<AppPrefs>(it) }.getOrNull() } ?: AppPrefs()
    }

    suspend fun settingsNow(): Settings = settings.first()
    suspend fun prefsNow(): AppPrefs = prefs.first()

    suspend fun saveSettings(s: Settings) {
        context.dataStore.edit { it[settingsKey] = AppJson.encodeToString(Settings.serializer(), s) }
    }

    /**
     * One-time changes to what is stored, for a new version. 1 (version 1.2.0): Wednesday becomes a papadag.
     * Safe to call often.
     */
    suspend fun migrate() {
        context.dataStore.edit { p ->
            val prefs = p[prefsKey]?.let { runCatching { AppJson.decodeFromString<AppPrefs>(it) }.getOrNull() } ?: AppPrefs()
            if (prefs.settingsVersion >= 1) return@edit
            val s = p[settingsKey]?.let { runCatching { AppJson.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings()
            p[settingsKey] = AppJson.encodeToString(Settings.serializer(), s.copy(schedule = s.schedule + (3 to DayType.PAPA)))
            p[prefsKey] = AppJson.encodeToString(AppPrefs.serializer(), prefs.copy(settingsVersion = 1))
        }
    }

    suspend fun updatePrefs(change: (AppPrefs) -> AppPrefs): AppPrefs {
        var out = AppPrefs()
        context.dataStore.edit { p ->
            val current = p[prefsKey]?.let { runCatching { AppJson.decodeFromString<AppPrefs>(it) }.getOrNull() } ?: AppPrefs()
            out = change(current)
            p[prefsKey] = AppJson.encodeToString(AppPrefs.serializer(), out)
        }
        return out
    }
}
