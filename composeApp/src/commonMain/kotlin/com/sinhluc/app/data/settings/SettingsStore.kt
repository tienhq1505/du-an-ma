package com.sinhluc.app.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.datetime.LocalDate

interface SettingsGateway {
    suspend fun hasSeededDefaultTasks(): Boolean
    suspend fun setHasSeededDefaultTasks(seeded: Boolean)
    suspend fun getTrackingStartDate(): LocalDate?
    suspend fun setTrackingStartDate(date: LocalDate)
    fun observeTrackingStartDate(): Flow<LocalDate?>
}

class DataStoreSettingsGateway(
    private val dataStore: DataStore<Preferences>
) : SettingsGateway {

    override suspend fun hasSeededDefaultTasks(): Boolean {
        return dataStore.data.first()[KEY_SEEDED] == true
    }

    override suspend fun setHasSeededDefaultTasks(seeded: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_SEEDED] = seeded
        }
    }

    override suspend fun getTrackingStartDate(): LocalDate? {
        val raw = dataStore.data.first()[KEY_TRACKING_START_DATE] ?: return null
        return runCatching { LocalDate.parse(raw) }.getOrNull()
    }

    override suspend fun setTrackingStartDate(date: LocalDate) {
        dataStore.edit { prefs ->
            prefs[KEY_TRACKING_START_DATE] = date.toString()
        }
    }

    override fun observeTrackingStartDate(): Flow<LocalDate?> {
        return dataStore.data.map { prefs ->
            prefs[KEY_TRACKING_START_DATE]?.let { raw ->
                runCatching { LocalDate.parse(raw) }.getOrNull()
            }
        }
    }

    companion object {
        private val KEY_SEEDED = booleanPreferencesKey("has_seeded_default_tasks")
        private val KEY_TRACKING_START_DATE = stringPreferencesKey("tracking_start_date")
    }
}
