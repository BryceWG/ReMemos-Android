package com.brycewg.rememos.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.AiConfigPublic
import com.brycewg.rememos.domain.model.AppThemeMode
import com.brycewg.rememos.domain.model.MemoSortField
import com.brycewg.rememos.domain.model.PolishPreset
import com.brycewg.rememos.domain.model.defaultPolishPresets
import com.brycewg.rememos.domain.model.normalizePolishPresets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException

/** Single process-wide DataStore for non-secret user preferences and account metadata. */
val Context.rememosDataStore: DataStore<Preferences> by preferencesDataStore(name = "rememos_preferences")

data class UserPreferences(
    val themeMode: AppThemeMode = AppThemeMode.FollowSystem,
    val monetEnabled: Boolean = false,
    val account: AccountInfo? = null,
    val memoSortField: MemoSortField = MemoSortField.CREATE_TIME,
    val memoSortDescending: Boolean = true,
    val uiFontSize: Int = DEFAULT_UI_FONT_SIZE,
    val editorFontSize: Int = DEFAULT_EDITOR_FONT_SIZE,
    val noteFontSize: Int = DEFAULT_NOTE_FONT_SIZE,
    val uiFontFamily: String = "",
    val editorFontFamily: String = "",
    val noteFontFamily: String = "",
    val codeFontFamily: String = "",
    val preserveLineBreaks: Boolean = true,
    val collapseHeightDp: Int = DEFAULT_COLLAPSE_HEIGHT_DP,
    val pageSize: Int = DEFAULT_PAGE_SIZE,
    val defaultVisibility: String = "PRIVATE",
    val composerPreview: Boolean = false,
    val autoCheckUpdate: Boolean = true,
    val updateCheckUrl: String = "",
    val aiPublic: AiConfigPublic = AiConfigPublic(),
)

/** Result of reading persisted account metadata without swallowing transient storage errors. */
sealed interface AccountReadResult {
    data class Found(val account: AccountInfo) : AccountReadResult
    data object Missing : AccountReadResult
    data class Unavailable(val cause: Throwable? = null) : AccountReadResult
}

data class AiSecretCiphertexts(
    val chatKeyCipher: String? = null,
    val embeddingKeyCipher: String? = null,
)

const val DEFAULT_UI_FONT_SIZE = 13
const val DEFAULT_EDITOR_FONT_SIZE = 14
const val DEFAULT_NOTE_FONT_SIZE = 14
const val DEFAULT_COLLAPSE_HEIGHT_DP = 360
const val DEFAULT_PAGE_SIZE = 30
val ALLOWED_PAGE_SIZES = listOf(20, 30, 50, 100)
const val MIN_UI_FONT_SIZE = 11
const val MAX_UI_FONT_SIZE = 18
const val MIN_EDITOR_FONT_SIZE = 12
const val MAX_EDITOR_FONT_SIZE = 22
const val MIN_NOTE_FONT_SIZE = 12
const val MAX_NOTE_FONT_SIZE = 22

private val preferencesJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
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
        .map { prefs -> prefs.toUserPreferences() }

    suspend fun snapshot(): UserPreferences = preferences.first()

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

    suspend fun setTypography(
        uiFontSize: Int,
        editorFontSize: Int,
        noteFontSize: Int,
        preserveLineBreaks: Boolean,
        collapseHeightDp: Int? = null,
        composerPreview: Boolean? = null,
    ) {
        val current = if (collapseHeightDp == null || composerPreview == null) snapshot() else null
        val resolvedCollapse = collapseHeightDp ?: current?.collapseHeightDp ?: DEFAULT_COLLAPSE_HEIGHT_DP
        val resolvedPreview = composerPreview ?: current?.composerPreview ?: false
        dataStore.edit { prefs ->
            prefs[KEY_UI_FONT_SIZE] = uiFontSize.coerceIn(MIN_UI_FONT_SIZE, MAX_UI_FONT_SIZE)
            prefs[KEY_EDITOR_FONT_SIZE] =
                editorFontSize.coerceIn(MIN_EDITOR_FONT_SIZE, MAX_EDITOR_FONT_SIZE)
            prefs[KEY_NOTE_FONT_SIZE] = noteFontSize.coerceIn(MIN_NOTE_FONT_SIZE, MAX_NOTE_FONT_SIZE)
            prefs[KEY_PRESERVE_LINE_BREAKS] = preserveLineBreaks
            prefs[KEY_COLLAPSE_HEIGHT] = normalizeCollapseHeight(resolvedCollapse)
            prefs[KEY_COMPOSER_PREVIEW] = resolvedPreview
        }
    }

    suspend fun setFontFamily(role: com.brycewg.rememos.domain.model.FontRole, value: String) {
        val trimmed = value.trim()
        dataStore.edit { prefs ->
            val key = when (role) {
                com.brycewg.rememos.domain.model.FontRole.UI -> KEY_UI_FONT_FAMILY
                com.brycewg.rememos.domain.model.FontRole.EDITOR -> KEY_EDITOR_FONT_FAMILY
                com.brycewg.rememos.domain.model.FontRole.NOTE -> KEY_NOTE_FONT_FAMILY
                com.brycewg.rememos.domain.model.FontRole.CODE -> KEY_CODE_FONT_FAMILY
            }
            if (trimmed.isEmpty()) prefs.remove(key) else prefs[key] = trimmed
        }
    }

    suspend fun resetFontFamilies() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_UI_FONT_FAMILY)
            prefs.remove(KEY_EDITOR_FONT_FAMILY)
            prefs.remove(KEY_NOTE_FONT_FAMILY)
            prefs.remove(KEY_CODE_FONT_FAMILY)
        }
    }

    suspend fun setWritingPreferences(
        defaultVisibility: String,
        preserveLineBreaks: Boolean,
        collapseHeightDp: Int,
        composerPreview: Boolean,
        pageSize: Int? = null,
    ) {
        val visibility = normalizeVisibility(defaultVisibility)
        dataStore.edit { prefs ->
            prefs[KEY_DEFAULT_VISIBILITY] = visibility
            prefs[KEY_PRESERVE_LINE_BREAKS] = preserveLineBreaks
            prefs[KEY_COLLAPSE_HEIGHT] = normalizeCollapseHeight(collapseHeightDp)
            prefs[KEY_COMPOSER_PREVIEW] = composerPreview
            if (pageSize != null) prefs[KEY_PAGE_SIZE] = normalizePageSize(pageSize)
        }
    }

    suspend fun setPageSize(pageSize: Int) {
        dataStore.edit { prefs ->
            prefs[KEY_PAGE_SIZE] = normalizePageSize(pageSize)
        }
    }

    suspend fun setUpdatePreferences(autoCheck: Boolean, updateCheckUrl: String) {
        val trimmed = updateCheckUrl.trim()
        dataStore.edit { prefs ->
            prefs[KEY_AUTO_CHECK_UPDATE] = autoCheck
            if (trimmed.isEmpty()) prefs.remove(KEY_UPDATE_CHECK_URL) else prefs[KEY_UPDATE_CHECK_URL] = trimmed
        }
    }

    /** Updates only the persisted polish presets; AI key ciphertexts are untouched. */
    suspend fun setAiPolishPresets(polishPresets: List<PolishPreset>) {
        val normalized = normalizePolishPresets(polishPresets)
        dataStore.edit { prefs ->
            val current = parseAiPublic(prefs[KEY_AI_PUBLIC])
            prefs[KEY_AI_PUBLIC] = preferencesJson.encodeToString(
                current.copy(polishPresets = normalized),
            )
        }
    }

    suspend fun setAiPreferences(
        public: AiConfigPublic,
        secrets: AiSecretCiphertexts,
    ) {
        val clean = public.copy(
            polishPresets = normalizePolishPresets(public.polishPresets),
        )
        dataStore.edit { prefs ->
            prefs[KEY_AI_PUBLIC] = preferencesJson.encodeToString(clean)
            if (secrets.chatKeyCipher.isNullOrBlank()) {
                prefs.remove(KEY_AI_CHAT_KEY_CIPHER)
            } else {
                prefs[KEY_AI_CHAT_KEY_CIPHER] = secrets.chatKeyCipher
            }
            if (secrets.embeddingKeyCipher.isNullOrBlank()) {
                prefs.remove(KEY_AI_EMBEDDING_KEY_CIPHER)
            } else {
                prefs[KEY_AI_EMBEDDING_KEY_CIPHER] = secrets.embeddingKeyCipher
            }
        }
    }

    suspend fun readAiSecrets(): AiSecretCiphertexts {
        val prefs = dataStore.data.first()
        return AiSecretCiphertexts(
            chatKeyCipher = prefs[KEY_AI_CHAT_KEY_CIPHER],
            embeddingKeyCipher = prefs[KEY_AI_EMBEDDING_KEY_CIPHER],
        )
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
     * Atomically clears account metadata and the encrypted PAT. AI settings and encrypted AI keys
     * are deliberately preserved across logout. When [dataCleanupPending] is non-null the local
     * memo cleanup marker is written/cleared in the same edit; null preserves any existing marker.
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

    private fun Preferences.toUserPreferences(): UserPreferences {
        val account = this[KEY_SERVER_URL]?.takeIf { it.isNotBlank() }?.let { serverUrl ->
            AccountInfo(
                serverUrl = serverUrl,
                username = this[KEY_USERNAME].orEmpty(),
                displayName = this[KEY_DISPLAY_NAME].orEmpty(),
                name = this[KEY_USER_NAME].orEmpty(),
            )
        }
        return UserPreferences(
            themeMode = parseThemeMode(this[KEY_THEME_MODE]),
            monetEnabled = this[KEY_MONET_ENABLED] ?: false,
            account = account,
            memoSortField = MemoSortField.fromStorage(this[KEY_MEMO_SORT_FIELD]),
            memoSortDescending = this[KEY_MEMO_SORT_DESCENDING] ?: true,
            uiFontSize = (this[KEY_UI_FONT_SIZE] ?: DEFAULT_UI_FONT_SIZE)
                .coerceIn(MIN_UI_FONT_SIZE, MAX_UI_FONT_SIZE),
            editorFontSize = (this[KEY_EDITOR_FONT_SIZE] ?: DEFAULT_EDITOR_FONT_SIZE)
                .coerceIn(MIN_EDITOR_FONT_SIZE, MAX_EDITOR_FONT_SIZE),
            noteFontSize = (this[KEY_NOTE_FONT_SIZE] ?: DEFAULT_NOTE_FONT_SIZE)
                .coerceIn(MIN_NOTE_FONT_SIZE, MAX_NOTE_FONT_SIZE),
            uiFontFamily = this[KEY_UI_FONT_FAMILY]?.trim().orEmpty(),
            editorFontFamily = this[KEY_EDITOR_FONT_FAMILY]?.trim().orEmpty(),
            noteFontFamily = this[KEY_NOTE_FONT_FAMILY]?.trim().orEmpty(),
            codeFontFamily = this[KEY_CODE_FONT_FAMILY]?.trim().orEmpty(),
            preserveLineBreaks = this[KEY_PRESERVE_LINE_BREAKS] ?: true,
            collapseHeightDp = normalizeCollapseHeight(this[KEY_COLLAPSE_HEIGHT] ?: DEFAULT_COLLAPSE_HEIGHT_DP),
            pageSize = normalizePageSize(this[KEY_PAGE_SIZE] ?: DEFAULT_PAGE_SIZE),
            defaultVisibility = normalizeVisibility(this[KEY_DEFAULT_VISIBILITY].orEmpty()),
            composerPreview = this[KEY_COMPOSER_PREVIEW] ?: false,
            autoCheckUpdate = this[KEY_AUTO_CHECK_UPDATE] ?: true,
            updateCheckUrl = this[KEY_UPDATE_CHECK_URL]?.trim().orEmpty(),
            aiPublic = parseAiPublic(this[KEY_AI_PUBLIC]),
        )
    }

    private fun parseThemeMode(raw: String?): AppThemeMode =
        AppThemeMode.entries.firstOrNull { it.name == raw } ?: AppThemeMode.FollowSystem

    private fun parseAiPublic(raw: String?): AiConfigPublic {
        if (raw.isNullOrBlank()) return AiConfigPublic()
        return try {
            val parsed = preferencesJson.decodeFromString<AiConfigPublic>(raw)
            parsed.copy(
                polishPresets = if (parsed.polishPresets.isEmpty()) {
                    defaultPolishPresets()
                } else {
                    normalizePolishPresets(parsed.polishPresets)
                },
            )
        } catch (_: Exception) {
            AiConfigPublic()
        }
    }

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

        val KEY_UI_FONT_SIZE = intPreferencesKey("ui_font_size")
        val KEY_EDITOR_FONT_SIZE = intPreferencesKey("editor_font_size")
        val KEY_NOTE_FONT_SIZE = intPreferencesKey("note_font_size")
        val KEY_UI_FONT_FAMILY = stringPreferencesKey("ui_font_family")
        val KEY_EDITOR_FONT_FAMILY = stringPreferencesKey("editor_font_family")
        val KEY_NOTE_FONT_FAMILY = stringPreferencesKey("note_font_family")
        val KEY_CODE_FONT_FAMILY = stringPreferencesKey("code_font_family")
        val KEY_PRESERVE_LINE_BREAKS = booleanPreferencesKey("preserve_line_breaks")
        val KEY_COLLAPSE_HEIGHT = intPreferencesKey("collapse_height_dp")
        val KEY_PAGE_SIZE = intPreferencesKey("page_size")
        val KEY_DEFAULT_VISIBILITY = stringPreferencesKey("default_visibility")
        val KEY_COMPOSER_PREVIEW = booleanPreferencesKey("composer_preview")
        val KEY_AUTO_CHECK_UPDATE = booleanPreferencesKey("auto_check_update")
        val KEY_UPDATE_CHECK_URL = stringPreferencesKey("update_check_url")
        val KEY_AI_PUBLIC = stringPreferencesKey("ai_config_public")
        internal val KEY_AI_CHAT_KEY_CIPHER_NAME = "ai_chat_api_key_cipher"
        internal val KEY_AI_EMBEDDING_KEY_CIPHER_NAME = "ai_embedding_api_key_cipher"
        internal val KEY_AI_CHAT_KEY_CIPHER = stringPreferencesKey(KEY_AI_CHAT_KEY_CIPHER_NAME)
        internal val KEY_AI_EMBEDDING_KEY_CIPHER = stringPreferencesKey(KEY_AI_EMBEDDING_KEY_CIPHER_NAME)
    }
}

fun normalizeCollapseHeight(value: Int): Int = when {
    value <= 0 -> 0
    value < 140 -> 140
    value > 1600 -> 1600
    else -> value
}

fun normalizeVisibility(raw: String): String {
    val value = raw.trim().uppercase()
    return if (value in setOf("PRIVATE", "PROTECTED", "PUBLIC")) value else "PRIVATE"
}

fun normalizePageSize(value: Int): Int =
    if (value in ALLOWED_PAGE_SIZES) value else DEFAULT_PAGE_SIZE
