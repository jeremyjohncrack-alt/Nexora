package com.nexora.identity

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import java.security.SecureRandom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "nexora_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class UserSettings(
    val username: String = "",
    /** Random install ID. NOT a cryptographic identity; it can be spoofed. */
    val deviceId: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val discoverable: Boolean = true,
    val shareUsername: Boolean = true
)

class SettingsRepository(private val context: Context) {
    private val usernameKey = stringPreferencesKey("username")
    private val deviceIdKey = stringPreferencesKey("device_id")
    private val themeKey = stringPreferencesKey("theme")
    private val discoverableKey = booleanPreferencesKey("discoverable")
    private val shareNameKey = booleanPreferencesKey("share_username")

    val settings: Flow<UserSettings> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it.toSettings() }

    private fun Preferences.toSettings() = UserSettings(
        username = this[usernameKey].orEmpty(),
        deviceId = this[deviceIdKey].orEmpty(),
        themeMode = ThemeMode.entries.firstOrNull { it.name == this[themeKey] } ?: ThemeMode.SYSTEM,
        discoverable = this[discoverableKey] ?: true,
        shareUsername = this[shareNameKey] ?: true
    )

    suspend fun ensureDeviceId() {
        context.dataStore.edit {
            if (it[deviceIdKey] == null) it[deviceIdKey] = newDeviceId()
        }
    }

    suspend fun setUsername(value: String) { context.dataStore.edit { it[usernameKey] = value.trim() } }
    suspend fun setThemeMode(value: ThemeMode) { context.dataStore.edit { it[themeKey] = value.name } }
    suspend fun setDiscoverable(value: Boolean) { context.dataStore.edit { it[discoverableKey] = value } }
    suspend fun setShareUsername(value: Boolean) { context.dataStore.edit { it[shareNameKey] = value } }

    suspend fun reset() {
        context.dataStore.edit {
            it.clear()
            it[deviceIdKey] = newDeviceId()
        }
    }

    private fun newDeviceId(): String =
        ByteArray(8).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
}
