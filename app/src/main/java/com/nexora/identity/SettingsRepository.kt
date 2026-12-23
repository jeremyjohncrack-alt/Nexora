package com.nexora.identity

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nexora.security.SecureChannel
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.dataStore by preferencesDataStore(name = "nexora_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class UserSettings(
    val username: String = "",
    /** Fingerprint of this phone's public key. */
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
        val id = withContext(Dispatchers.IO) { SecureChannel.myId() }
        context.dataStore.edit { it[deviceIdKey] = id }
    }

    suspend fun setUsername(value: String) { context.dataStore.edit { it[usernameKey] = value.trim() } }
    suspend fun setThemeMode(value: ThemeMode) { context.dataStore.edit { it[themeKey] = value.name } }
    suspend fun setDiscoverable(value: Boolean) { context.dataStore.edit { it[discoverableKey] = value } }
    suspend fun setShareUsername(value: Boolean) { context.dataStore.edit { it[shareNameKey] = value } }

    suspend fun reset() {
        withContext(Dispatchers.IO) { SecureChannel.deleteKey() }
        context.dataStore.edit { it.clear() }
        ensureDeviceId()
    }
}
