package com.brycewg.rememos.data.local.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.brycewg.rememos.domain.model.AiConfigPublic
import com.brycewg.rememos.domain.model.AppThemeMode
import com.brycewg.rememos.domain.model.FontRole
import com.brycewg.rememos.domain.model.MemoSortField
import com.brycewg.rememos.domain.model.PolishPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPreferencesTest {
    private class FakeDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow<Preferences>(emptyPreferences())

        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }

        fun snapshot(): Preferences = state.value
    }

    @Test
    fun defaultsAndNewSettingsPersistAcrossInstances() = runBlocking {
        val store = FakeDataStore()
        val prefs = AppPreferences(store)
        val defaults = prefs.preferences.first()
        assertEquals(AppThemeMode.FollowSystem, defaults.themeMode)
        assertEquals(13, defaults.uiFontSize)
        assertEquals(14, defaults.editorFontSize)
        assertEquals(14, defaults.noteFontSize)
        assertTrue(defaults.preserveLineBreaks)
        assertEquals(360, defaults.collapseHeightDp)
        assertEquals(30, defaults.pageSize)
        assertEquals("PRIVATE", defaults.defaultVisibility)
        assertTrue(defaults.autoCheckUpdate)
        assertEquals("", defaults.updateCheckUrl)

        prefs.setThemeMode(AppThemeMode.Dark)
        prefs.setMonetEnabled(true)
        prefs.setMemoSort(MemoSortField.UPDATE_TIME, false)
        prefs.setTypography(
            uiFontSize = 18,
            editorFontSize = 20,
            noteFontSize = 22,
            preserveLineBreaks = false,
            collapseHeightDp = 500,
            composerPreview = true,
        )
        prefs.setFontFamily(FontRole.UI, "curated:inter")
        prefs.setFontFamily(FontRole.CODE, "imported:imported-123.ttf")
        prefs.setWritingPreferences(
            defaultVisibility = "PUBLIC",
            preserveLineBreaks = false,
            collapseHeightDp = 480,
            composerPreview = true,
            pageSize = 100,
        )
        prefs.setUpdatePreferences(autoCheck = false, updateCheckUrl = "https://updates.example.com/version.json")

        val reloaded = AppPreferences(store).preferences.first()
        assertEquals(AppThemeMode.Dark, reloaded.themeMode)
        assertTrue(reloaded.monetEnabled)
        assertEquals(MemoSortField.UPDATE_TIME, reloaded.memoSortField)
        assertEquals(false, reloaded.memoSortDescending)
        assertEquals(18, reloaded.uiFontSize)
        assertEquals(20, reloaded.editorFontSize)
        assertEquals(22, reloaded.noteFontSize)
        assertEquals(false, reloaded.preserveLineBreaks)
        assertEquals(480, reloaded.collapseHeightDp)
        assertEquals(100, reloaded.pageSize)
        assertEquals(true, reloaded.composerPreview)
        assertEquals("curated:inter", reloaded.uiFontFamily)
        assertEquals("imported:imported-123.ttf", reloaded.codeFontFamily)
        assertEquals("PUBLIC", reloaded.defaultVisibility)
        assertEquals(false, reloaded.autoCheckUpdate)
        assertEquals("https://updates.example.com/version.json", reloaded.updateCheckUrl)
    }

    @Test
    fun outOfRangeValuesAreClampedAndNormalized() = runBlocking {
        val store = FakeDataStore()
        val prefs = AppPreferences(store)
        prefs.setTypography(
            uiFontSize = 99,
            editorFontSize = 1,
            noteFontSize = 100,
            preserveLineBreaks = true,
            collapseHeightDp = 50,
            composerPreview = false,
        )
        prefs.setWritingPreferences(
            defaultVisibility = "invalid",
            preserveLineBreaks = true,
            collapseHeightDp = 9999,
            composerPreview = false,
        )
        val snapshot = prefs.preferences.first()
        assertEquals(18, snapshot.uiFontSize)
        assertEquals(12, snapshot.editorFontSize)
        assertEquals(22, snapshot.noteFontSize)
        assertEquals("PRIVATE", snapshot.defaultVisibility)
        assertEquals(1600, snapshot.collapseHeightDp)

        prefs.setWritingPreferences("protected", true, 0, false, pageSize = 37)
        assertEquals(0, prefs.preferences.first().collapseHeightDp)
        assertEquals("PROTECTED", prefs.preferences.first().defaultVisibility)
        assertEquals(30, prefs.preferences.first().pageSize)
        prefs.setPageSize(20)
        assertEquals(20, prefs.preferences.first().pageSize)
        prefs.setPageSize(999)
        assertEquals(30, prefs.preferences.first().pageSize)
    }

    @Test
    fun aiPublicSettingsPersistAndLogoutPreservesKeysAndAiConfig() = runBlocking {
        val store = FakeDataStore()
        val prefs = AppPreferences(store)
        val public = AiConfigPublic(
            chatProvider = "deepseek",
            chatBaseUrl = "https://api.deepseek.com/v1/",
            chatModel = "deepseek-chat",
            embeddingProvider = "openai",
            embeddingBaseUrl = "https://api.openai.com/v1",
            embeddingModel = "text-embedding-3-small",
            embedReuseChatKey = false,
            embedImages = true,
            polishPresets = listOf(PolishPreset("p1", " 名称 ", " Prompt ")),
        )
        prefs.setAiPreferences(
            public = public,
            secrets = AiSecretCiphertexts(chatKeyCipher = "CIPHER_CHAT", embeddingKeyCipher = "CIPHER_EMBED"),
        )
        prefs.saveSession(
            account = com.brycewg.rememos.domain.model.AccountInfo(
                serverUrl = "https://memos.example.com",
                username = "alice",
                name = "users/1",
            ),
            encryptedPat = "pat-cipher",
        )

        val loaded = AppPreferences(store).preferences.first()
        assertEquals("deepseek", loaded.aiPublic.chatProvider)
        assertEquals("deepseek-chat", loaded.aiPublic.chatModel)
        assertEquals(false, loaded.aiPublic.embedReuseChatKey)
        assertTrue(loaded.aiPublic.embedImages)
        assertEquals("名称", loaded.aiPublic.polishPresets.single().name)
        assertEquals("Prompt", loaded.aiPublic.polishPresets.single().prompt)
        assertEquals(
            AiSecretCiphertexts("CIPHER_CHAT", "CIPHER_EMBED"),
            prefs.readAiSecrets(),
        )

        prefs.clearSession()
        val afterLogout = prefs.preferences.first()
        assertEquals(null, afterLogout.account)
        assertEquals("deepseek-chat", afterLogout.aiPublic.chatModel)
        assertEquals(
            AiSecretCiphertexts("CIPHER_CHAT", "CIPHER_EMBED"),
            prefs.readAiSecrets(),
        )
        assertTrue(store.snapshot().asMap().keys.none { it.name == SecureVault.PAT_CIPHERTEXT_KEY.name })
        assertNotEquals(null, store.snapshot().asMap()[AppPreferences.KEY_AI_CHAT_KEY_CIPHER])
    }
}
