package com.brycewg.rememos.data.ai

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.local.prefs.SecretCipher
import com.brycewg.rememos.domain.model.AiConfig
import com.brycewg.rememos.domain.model.AiProviderConfig
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.PolishPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class AiConfigRepositoryTest {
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

    private class FakeCipher : SecretCipher {
        var fail = false
        var decryptFail = false
        var plaintextSeen = mutableListOf<String>()
        override suspend fun encryptSecret(associatedData: String, plaintext: String): String? {
            if (fail) return null
            plaintextSeen += plaintext
            return Base64.getEncoder().encodeToString("$associatedData|$plaintext".toByteArray())
        }

        override suspend fun decryptSecret(associatedData: String, ciphertext: String): String? {
            if (decryptFail) return null
            val raw = String(Base64.getDecoder().decode(ciphertext))
            val prefix = "$associatedData|"
            return if (raw.startsWith(prefix)) raw.removePrefix(prefix) else null
        }
    }

    @Test
    fun saveEncryptsKeysAndReloadDecryptsWithoutPlaintextOnDisk() = runBlocking {
        val store = FakeDataStore()
        val prefs = AppPreferences(store)
        val cipher = FakeCipher()
        val repo = AiConfigRepository(prefs, cipher)
        repo.load()
        val config = AiConfig(
            chat = AiProviderConfig("deepseek", "https://api.deepseek.com/v1/", "sk-chat-secret", "deepseek-chat"),
            embedding = AiProviderConfig("openai", "https://api.openai.com/v1", "sk-embed-secret", "text-embedding-3-small"),
            embedReuseChatKey = false,
            embedImages = true,
            polishPresets = repo.current().effectivePolishPresets(),
        )
        assertTrue(repo.save(config))
        assertEquals("sk-chat-secret", repo.current().chat.apiKey)
        assertEquals("sk-embed-secret", repo.current().embedding.apiKey)
        val diskText = store.snapshot().asMap().values.joinToString("|")
        assertFalse(diskText.contains("sk-chat-secret"))
        assertFalse(diskText.contains("sk-embed-secret"))
        assertTrue(diskText.contains(Base64.getEncoder().encodeToString("rememos.ai.chat.v1|sk-chat-secret".toByteArray())))

        val reloaded = AiConfigRepository(prefs, cipher).load()
        assertEquals("sk-chat-secret", reloaded.chat.apiKey)
        assertEquals("sk-embed-secret", reloaded.embedding.apiKey)
        assertEquals("deepseek-chat", reloaded.chat.model)
        assertEquals(true, reloaded.embedImages)
    }

    @Test
    fun encryptionFailureDoesNotOverwriteStoredConfig() = runBlocking {
        val store = FakeDataStore()
        val prefs = AppPreferences(store)
        val cipher = FakeCipher()
        val repo = AiConfigRepository(prefs, cipher)
        repo.load()
        assertTrue(
            repo.save(
                AiConfig(
                    chat = AiProviderConfig("openai", "https://api.openai.com/v1", "sk-old", "gpt"),
                ),
            ),
        )
        cipher.fail = true
        val ok = repo.save(
            AiConfig(chat = AiProviderConfig("openai", "https://api.openai.com/v1", "sk-new", "gpt2")),
        )
        assertFalse(ok)
        assertEquals("gpt", repo.current().chat.model)
        assertEquals("sk-old", AiConfigRepository(prefs, cipher).load().chat.apiKey)
        // Logout clears PAT/account but keeps encrypted AI keys intact.
        prefs.saveSession(AccountInfo("https://memos.example.com", "alice", name = "users/1"), "pat")
        prefs.clearSession()
        assertEquals(null, prefs.preferences.first().account)
        cipher.fail = false
        assertEquals("sk-old", AiConfigRepository(prefs, cipher).load().chat.apiKey)
    }

    @Test
    fun saveIsRejectedBeforeSuccessfulLoad() = runBlocking {
        val store = FakeDataStore()
        val prefs = AppPreferences(store)
        val repo = AiConfigRepository(prefs, FakeCipher())
        assertFalse(
            repo.save(
                AiConfig(chat = AiProviderConfig("openai", "https://api.openai.com/v1", "sk-new", "gpt")),
            ),
        )
        assertFalse(repo.savePolishPresets(listOf(PolishPreset("p", "名称", "提示"))))
        assertTrue(store.snapshot().asMap().isEmpty())
    }

    @Test
    fun decryptFailureIsDistinguishedFromMissingKeyAndPreservesCiphertext() = runBlocking {
        val store = FakeDataStore()
        val prefs = AppPreferences(store)
        val cipher = FakeCipher()
        val seed = AiConfigRepository(prefs, cipher)
        seed.load()
        val original = AiConfig(
            chat = AiProviderConfig("custom", "https://chat.example.com/v1", "sk-chat-old", "chat-model"),
            embedding = AiProviderConfig(
                "custom",
                "https://embed.example.com/v1",
                "sk-embed-old",
                "embed-model",
            ),
            embedReuseChatKey = false,
            polishPresets = defaultPolishPresetsForTest(),
        )
        assertTrue(seed.save(original))
        val originalSecrets = prefs.readAiSecrets()
        assertFalse(originalSecrets.chatKeyCipher.isNullOrBlank())
        assertFalse(originalSecrets.embeddingKeyCipher.isNullOrBlank())

        cipher.decryptFail = true
        val repo = AiConfigRepository(prefs, cipher)
        val loaded = repo.load()
        assertEquals("", loaded.chat.apiKey)
        assertEquals("", loaded.embedding.apiKey)
        assertTrue(repo.keyStatus.value.chatKeyDecryptFailed)
        assertTrue(repo.keyStatus.value.embeddingKeyDecryptFailed)

        // Saving only presets updates public presets and never touches key ciphertexts.
        assertTrue(repo.savePolishPresets(listOf(PolishPreset("custom", "自定义", "更简洁"))))
        assertEquals(originalSecrets.chatKeyCipher, prefs.readAiSecrets().chatKeyCipher)
        assertEquals(originalSecrets.embeddingKeyCipher, prefs.readAiSecrets().embeddingKeyCipher)
        val publicAfterPreset = AppPreferences(store).preferences.first().aiPublic
        assertEquals(listOf("custom"), publicAfterPreset.polishPresets.map { it.id })
        assertEquals("chat-model", publicAfterPreset.chatModel)

        // Saving other fields with empty key inputs must keep failed ciphertexts intact.
        val updated = repo.current().copy(
            chat = repo.current().chat.copy(model = "chat-model-v2", apiKey = ""),
            embedding = repo.current().embedding.copy(apiKey = ""),
        )
        assertTrue(repo.save(updated))
        assertEquals(originalSecrets.chatKeyCipher, prefs.readAiSecrets().chatKeyCipher)
        assertEquals(originalSecrets.embeddingKeyCipher, prefs.readAiSecrets().embeddingKeyCipher)
        assertTrue(repo.keyStatus.value.chatKeyDecryptFailed)
        assertTrue(repo.keyStatus.value.embeddingKeyDecryptFailed)
        assertEquals("chat-model-v2", repo.current().chat.model)

        // Entering a new key replaces that ciphertext and clears its failure flag.
        val withNewKey = repo.current().copy(
            chat = repo.current().chat.copy(apiKey = "sk-chat-new"),
        )
        assertTrue(repo.save(withNewKey))
        val newSecrets = prefs.readAiSecrets()
        assertFalse(newSecrets.chatKeyCipher == originalSecrets.chatKeyCipher)
        assertEquals(originalSecrets.embeddingKeyCipher, newSecrets.embeddingKeyCipher)
        assertFalse(repo.keyStatus.value.chatKeyDecryptFailed)
        assertTrue(repo.keyStatus.value.embeddingKeyDecryptFailed)

        cipher.decryptFail = false
        val reloaded = AiConfigRepository(prefs, cipher).load()
        assertEquals("sk-chat-new", reloaded.chat.apiKey)
        assertEquals("sk-embed-old", reloaded.embedding.apiKey)
    }

    private fun defaultPolishPresetsForTest(): List<PolishPreset> =
        listOf(PolishPreset("p1", "默认", "提示"))
}
