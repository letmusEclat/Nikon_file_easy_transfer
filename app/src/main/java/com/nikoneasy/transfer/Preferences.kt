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
    val destination: String = "ChirpLink",
    val mascot: Boolean = true,
    val notifyCompleted: Boolean = true,
    val connectOnOpen: Boolean = false,
    val autoReconnect: Boolean = true,
    val reconnectAttempts: Int = 3
)

class SettingsStore(private val context: Context) {
    val settings: Flow<CameraSettings> = context.dataStore.data.map { values ->
        CameraSettings(
            ssid = values[SSID].orEmpty(),
            password = values[PASSWORD].orEmpty(),
            destination = values[DESTINATION] ?: "ChirpLink",
            mascot = values[MASCOT] ?: true,
            notifyCompleted = values[NOTIFY_COMPLETED] ?: true,
            connectOnOpen = values[CONNECT_ON_OPEN] ?: false,
            autoReconnect = values[AUTO_RECONNECT] ?: true,
            reconnectAttempts = values[RECONNECT_ATTEMPTS] ?: 3
        )
    }

    suspend fun save(settings: CameraSettings) {
        context.dataStore.edit {
            it[SSID] = settings.ssid.trim()
            it[PASSWORD] = settings.password
            it[DESTINATION] = settings.destination
            it[MASCOT] = settings.mascot
            it[NOTIFY_COMPLETED] = settings.notifyCompleted
            it[CONNECT_ON_OPEN] = settings.connectOnOpen
            it[AUTO_RECONNECT] = settings.autoReconnect
            it[RECONNECT_ATTEMPTS] = settings.reconnectAttempts
        }
    }

    private companion object {
        val SSID = stringPreferencesKey("ssid")
        val PASSWORD = stringPreferencesKey("password")
        val DESTINATION = stringPreferencesKey("destination")
        val MASCOT = booleanPreferencesKey("mascot")
        val CONNECT_ON_OPEN = booleanPreferencesKey("connect_on_open")
        val NOTIFY_COMPLETED = booleanPreferencesKey("completed_notifications")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val RECONNECT_ATTEMPTS = intPreferencesKey("reconnect_attempts")
    }
}

