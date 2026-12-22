package com.brycewg.rememos.data.ai

import com.brycewg.rememos.data.local.prefs.AiSecretCiphertexts
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.local.prefs.SecretCipher
import com.brycewg.rememos.domain.model.AiConfig
import com.brycewg.rememos.domain.model.AiConfigPublic
import com.brycewg.rememos.domain.model.PolishPreset
import com.brycewg.rememos.domain.model.normalizePolishPresets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Holds non-secret AI configuration in DataStore and encrypts API keys through [SecretCipher].
 * Plaintext keys live only in memory and are never written to DataStore, logs or SavedState.
 */
class AiConfigRepository(
    private val preferences: AppPreferences,
    private val cipher: SecretCipher,
    private val clientFactory: (baseUrl: String, apiKey: String) -> AiClient = { baseUrl, key ->
        AiClient(baseUrl, key)
    },
) {
    private val _config = MutableStateFlow(AiConfig())
    val config: StateFlow<AiConfig> = _config.asStateFlow()

    suspend fun load(): AiConfig {
        val snapshot = try {
            preferences.snapshot()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return _config.value
        }
        val secrets = try {
            preferences.readAiSecrets()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            AiSecretCiphertexts()
        }
        val chatKey = secrets.chatKeyCipher?.let { decrypt(AAD_CHAT, it) }.orEmpty()
        val embedKey = secrets.embeddingKeyCipher?.let { decrypt(AAD_EMBEDDING, it) }.orEmpty()
        val loaded = snapshot.aiPublic.toAiConfig(chatKey, embedKey)
        _config.value = loaded
        return loaded
    }

    fun current(): AiConfig = _config.value

    /** Encrypts and persists [config]. Returns false when encryption/storage fails. */
    suspend fun save(config: AiConfig): Boolean {
        val public = AiConfigPublic.from(config.copy(polishPresets = normalizePolishPresets(config.polishPresets)))
        val chatKey = config.chat.apiKey.trim()
        val embedKey = config.embedding.apiKey.trim()
        val chatCipher = if (chatKey.isEmpty()) {
            null
        } else {
            cipher.encryptSecret(AAD_CHAT, chatKey) ?: return false
        }
        val embedCipher = if (embedKey.isEmpty()) {
            null
        } else {
            cipher.encryptSecret(AAD_EMBEDDING, embedKey) ?: return false
        }
        return try {
            preferences.setAiPreferences(
                public = public,
                secrets = AiSecretCiphertexts(
                    chatKeyCipher = chatCipher,
                    embeddingKeyCipher = embedCipher,
                ),
            )
            _config.value = public.toAiConfig(chatKey, embedKey)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun savePolishPresets(presets: List<PolishPreset>): Boolean =
        save(current().copy(polishPresets = normalizePolishPresets(presets)))

    suspend fun fetchModels(baseUrl: String, apiKey: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            val base = baseUrl.trim().trimEnd('/')
            if (base.isEmpty()) return@withContext Result.failure(AiException("请先填写 API Base URL"))
            val key = apiKey.trim()
            val client = clientFactory(base, key)
            try {
                Result.success(client.listModels())
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                Result.failure(e)
            } catch (_: Exception) {
                Result.failure(AiException("拉取模型列表失败"))
            } finally {
                client.close()
            }
        }

    private suspend fun decrypt(aad: String, ciphertext: String): String? =
        cipher.decryptSecret(aad, ciphertext)

    companion object {
        private const val AAD_CHAT = "rememos.ai.chat.v1"
        private const val AAD_EMBEDDING = "rememos.ai.embedding.v1"
    }
}
