package com.progeo.luaflasher.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.progeo.luaflasher.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class AppSettings(
    val channel: String = DEFAULT_CHANNEL,
    val baseUrl: String = DEFAULT_BASE_URL,
    val developerMode: Boolean = false,
    /** Classic DTR/RTS reset for boards that have the circuit; ours do not. */
    val autoReset: Boolean = false,
    /** ProGeo backend for the login (API.md). */
    val backendUrl: String = DEFAULT_BACKEND_URL,
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://api.progeo.com/firmware/"
        val DEFAULT_BACKEND_URL: String = BuildConfig.BACKEND_URL

        /** Only beta is published so far; stable answers 404. */
        const val DEFAULT_CHANNEL = "beta"
        val CHANNELS = listOf("stable", "beta")
    }
}

private val Context.dataStore by preferencesDataStore("settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val channel = stringPreferencesKey("channel")
        val baseUrl = stringPreferencesKey("base_url")
        val developerMode = booleanPreferencesKey("developer_mode")
        val autoReset = booleanPreferencesKey("auto_reset")
        val backendUrl = stringPreferencesKey("backend_url")
    }

    /**
     * Release builds (Play) have no developer mode: no unsigned bundles and always the ProGeo servers,
     * even if an older install left other values behind.
     */
    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            channel = p[Keys.channel] ?: AppSettings.DEFAULT_CHANNEL,
            baseUrl = p[Keys.baseUrl]?.takeIf { DEVELOPER_MODE_AVAILABLE } ?: AppSettings.DEFAULT_BASE_URL,
            developerMode = DEVELOPER_MODE_AVAILABLE && p[Keys.developerMode] == true,
            autoReset = p[Keys.autoReset] ?: false,
            backendUrl = p[Keys.backendUrl]?.takeIf { DEVELOPER_MODE_AVAILABLE } ?: AppSettings.DEFAULT_BACKEND_URL,
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setChannel(channel: String) = context.dataStore.edit { it[Keys.channel] = channel }

    suspend fun setBaseUrl(url: String) = context.dataStore.edit {
        val normalized = normalize(url)
        if (normalized == AppSettings.DEFAULT_BASE_URL || url.isBlank()) it.remove(Keys.baseUrl) else it[Keys.baseUrl] = normalized
    }

    suspend fun setBackendUrl(url: String) = context.dataStore.edit {
        val normalized = normalize(url)
        if (normalized == AppSettings.DEFAULT_BACKEND_URL || url.isBlank()) it.remove(Keys.backendUrl) else it[Keys.backendUrl] = normalized
    }

    suspend fun setDeveloperMode(on: Boolean) = context.dataStore.edit { it[Keys.developerMode] = on }

    suspend fun setAutoReset(on: Boolean) = context.dataStore.edit { it[Keys.autoReset] = on }

    private fun normalize(url: String) = url.trim().let { u -> if (u.endsWith("/")) u else "$u/" }

    companion object {
        /** Developer mode (unsigned bundles, other servers) exists only in debug builds. */
        val DEVELOPER_MODE_AVAILABLE: Boolean = BuildConfig.DEBUG
    }
}
