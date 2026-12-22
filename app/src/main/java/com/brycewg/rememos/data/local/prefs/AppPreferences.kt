package com.brycewg.rememos.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.AppThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

/** Single process-wide DataStore for non-secret user preferences and account metadata. */
val Context.rememosDataStore: DataStore<Preferences> by preferencesDataStore(name = "rememos_preferences")

data class UserPreferences(
    val themeMode: AppThemeMode = AppThemeMode.FollowSystem,
    val monetEnabled: Boolean = false,
    val account: AccountInfo? = null,
)

/** Result of reading persisted account metadata without swallowing transient storage errors. */
sealed interface AccountReadResult {
    data class Found(val account: AccountInfo) : AccountReadResult
    data object Missing : AccountReadResult
    data class Unavailable(val cause: Throwable? = null) : AccountReadResult
}

class AppPreferences(
    private val dataStore: DataStore<Preferences>,
) {
    val preferences: Flow<UserPreferences> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            val account = prefs[KEY_SERVER_URL]?.takeIf { it.isNotBlank() }?.let { serverUrl ->
                AccountInfo(
                    serverUrl = serverUrl,
                    username = prefs[KEY_USERNAME].orEmpty(),
                    displayName = prefs[KEY_DISPLAY_NAME].orEmpty(),
                    name = prefs[KEY_USER_NAME].orEmpty(),
                )
            }
            UserPreferences(
                themeMode = parseThemeMode(prefs[KEY_THEME_MODE]),
                monetEnabled = prefs[KEY_MONET_ENABLED] ?: false,
                account = account,
            )
        }

    suspend fun setThemeMode(mode: AppThemeMode) {
        dataStore.edit { prefs -> prefs[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setMonetEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_MONET_ENABLED] = enabled }
    }

    /**
     * Reads account metadata without converting DataStore `IOException`s into "no account".
     * Callers must keep stored credentials intact when this returns [AccountReadResult.Unavailable].
     */
    suspend fun readAccount(): AccountReadResult {
        val prefs = try {
            dataStore.data.first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return AccountReadResult.Unavailable(e)
        }
        val serverUrl = prefs[KEY_SERVER_URL]?.takeIf { it.isNotBlank() }
            ?: return AccountReadResult.Missing
        return AccountReadResult.Found(
            AccountInfo(
                serverUrl = serverUrl,
                username = prefs[KEY_USERNAME].orEmpty(),
                displayName = prefs[KEY_DISPLAY_NAME].orEmpty(),
                name = prefs[KEY_USER_NAME].orEmpty(),
            ),
        )
    }

    /**
     * Atomically persists account metadata and the encrypted PAT in a single DataStore edit.
     * Callers should run the commit inside `NonCancellable` once it starts.
     */
    suspend fun saveSession(account: AccountInfo, encryptedPat: String) {
        require(encryptedPat.isNotBlank()) { "encrypted PAT must not be blank" }
        dataStore.edit { prefs ->
            prefs[KEY_SERVER_URL] = account.serverUrl
            prefs[KEY_USERNAME] = account.username
            prefs[KEY_DISPLAY_NAME] = account.displayName
            prefs[KEY_USER_NAME] = account.name
            prefs[SecureVault.PAT_CIPHERTEXT_KEY] = encryptedPat
        }
    }

    /** Atomically clears both account metadata and the encrypted PAT in a single DataStore edit. */
    suspend fun clearSession() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_SERVER_URL)
            prefs.remove(KEY_USERNAME)
            prefs.remove(KEY_DISPLAY_NAME)
            prefs.remove(KEY_USER_NAME)
            prefs.remove(SecureVault.PAT_CIPHERTEXT_KEY)
        }
    }

    private fun parseThemeMode(raw: String?): AppThemeMode =
        AppThemeMode.entries.firstOrNull { it.name == raw } ?: AppThemeMode.FollowSystem

    companion object {
        internal const val KEY_THEME_MODE_NAME = "theme_mode"
        const val KEY_MONET_ENABLED_NAME = "monet_enabled"
        const val KEY_SERVER_URL_NAME = "account_server_url"
        const val KEY_USERNAME_NAME = "account_username"
        const val KEY_DISPLAY_NAME_NAME = "account_display_name"
        const val KEY_USER_NAME_NAME = "account_user_name"

        val KEY_THEME_MODE = stringPreferencesKey(KEY_THEME_MODE_NAME)
        val KEY_MONET_ENABLED = booleanPreferencesKey(KEY_MONET_ENABLED_NAME)
        val KEY_SERVER_URL = stringPreferencesKey(KEY_SERVER_URL_NAME)
        val KEY_USERNAME = stringPreferencesKey(KEY_USERNAME_NAME)
        val KEY_DISPLAY_NAME = stringPreferencesKey(KEY_DISPLAY_NAME_NAME)
        val KEY_USER_NAME = stringPreferencesKey(KEY_USER_NAME_NAME)
    }
}
