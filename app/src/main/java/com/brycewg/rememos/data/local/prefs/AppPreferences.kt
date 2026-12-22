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
import com.brycewg.rememos.domain.model.MemoSortField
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
    val memoSortField: MemoSortField = MemoSortField.CREATE_TIME,
    val memoSortDescending: Boolean = true,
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
                memoSortField = MemoSortField.fromStorage(prefs[KEY_MEMO_SORT_FIELD]),
                memoSortDescending = prefs[KEY_MEMO_SORT_DESCENDING] ?: true,
            )
        }

    suspend fun setThemeMode(mode: AppThemeMode) {
        dataStore.edit { prefs -> prefs[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setMonetEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_MONET_ENABLED] = enabled }
    }

    suspend fun setMemoSort(field: MemoSortField, descending: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_MEMO_SORT_FIELD] = field.storageKey
            prefs[KEY_MEMO_SORT_DESCENDING] = descending
        }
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
     * A successful login also clears any pending local-data cleanup marker because login clears
     * local memo data before committing the new session.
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
            prefs.remove(KEY_LOCAL_DATA_CLEANUP_PENDING)
        }
    }

    /**
     * Atomically clears account metadata and the encrypted PAT. When [dataCleanupPending] is
     * non-null the local memo cleanup marker is written/cleared in the same edit; null preserves
     * any existing marker (used when restoring a missing session so a failed logout cleanup can
     * still be detected and completed before the next login).
     */
    suspend fun clearSession(dataCleanupPending: Boolean? = null) {
        dataStore.edit { prefs ->
            prefs.remove(KEY_SERVER_URL)
            prefs.remove(KEY_USERNAME)
            prefs.remove(KEY_DISPLAY_NAME)
            prefs.remove(KEY_USER_NAME)
            prefs.remove(SecureVault.PAT_CIPHERTEXT_KEY)
            when (dataCleanupPending) {
                true -> prefs[KEY_LOCAL_DATA_CLEANUP_PENDING] = true
                false -> prefs.remove(KEY_LOCAL_DATA_CLEANUP_PENDING)
                null -> Unit
            }
        }
    }

    suspend fun isLocalDataCleanupPending(): Boolean = try {
        dataStore.data.first()[KEY_LOCAL_DATA_CLEANUP_PENDING] ?: false
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    suspend fun setLocalDataCleanupPending(pending: Boolean) {
        dataStore.edit { prefs ->
            if (pending) {
                prefs[KEY_LOCAL_DATA_CLEANUP_PENDING] = true
            } else {
                prefs.remove(KEY_LOCAL_DATA_CLEANUP_PENDING)
            }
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
        const val KEY_MEMO_SORT_FIELD_NAME = "memo_sort_field"
        const val KEY_MEMO_SORT_DESCENDING_NAME = "memo_sort_descending"
        val KEY_MEMO_SORT_FIELD = stringPreferencesKey(KEY_MEMO_SORT_FIELD_NAME)
        val KEY_MEMO_SORT_DESCENDING = booleanPreferencesKey(KEY_MEMO_SORT_DESCENDING_NAME)
        val KEY_SERVER_URL = stringPreferencesKey(KEY_SERVER_URL_NAME)
        val KEY_USERNAME = stringPreferencesKey(KEY_USERNAME_NAME)
        val KEY_DISPLAY_NAME = stringPreferencesKey(KEY_DISPLAY_NAME_NAME)
        val KEY_USER_NAME = stringPreferencesKey(KEY_USER_NAME_NAME)
        internal val KEY_LOCAL_DATA_CLEANUP_PENDING_NAME = "local_data_cleanup_pending"
        internal val KEY_LOCAL_DATA_CLEANUP_PENDING = booleanPreferencesKey(KEY_LOCAL_DATA_CLEANUP_PENDING_NAME)
    }
}
