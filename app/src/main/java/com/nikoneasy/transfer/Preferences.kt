package com.nikoneasy.transfer

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("camera_settings")

data class CameraSettings(
    val ssid: String = "",
    val password: String = "",
    val destination: String = "Pictures",
    val autoReconnect: Boolean = true,
    val reconnectAttempts: Int = 3
)

class SettingsStore(private val context: Context) {
    val settings: Flow<CameraSettings> = context.dataStore.data.map { values ->
        CameraSettings(
            ssid = values[SSID].orEmpty(),
            password = values[PASSWORD].orEmpty(),
            destination = values[DESTINATION] ?: "Pictures",
            autoReconnect = values[AUTO_RECONNECT] ?: true,
            reconnectAttempts = values[RECONNECT_ATTEMPTS] ?: 3
        )
    }

    suspend fun save(settings: CameraSettings) {
        context.dataStore.edit {
            it[SSID] = settings.ssid.trim()
            it[PASSWORD] = settings.password
            it[DESTINATION] = settings.destination
            it[AUTO_RECONNECT] = settings.autoReconnect
            it[RECONNECT_ATTEMPTS] = settings.reconnectAttempts
        }
    }

    private companion object {
        val SSID = stringPreferencesKey("ssid")
        val PASSWORD = stringPreferencesKey("password")
        val DESTINATION = stringPreferencesKey("destination")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val RECONNECT_ATTEMPTS = intPreferencesKey("reconnect_attempts")
    }
}

