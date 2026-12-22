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

data class AiKeyStatus(
    val chatKeyDecryptFailed: Boolean = false,
    val embeddingKeyDecryptFailed: Boolean = false,
)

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

    private val _keyStatus = MutableStateFlow(AiKeyStatus())
    val keyStatus: StateFlow<AiKeyStatus> = _keyStatus.asStateFlow()

    @Volatile
    private var loadedSuccessfully = false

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
            // Never mark loaded when ciphertext could not be read; saving would risk wiping keys.
            return _config.value
        }
        val chatCipher = secrets.chatKeyCipher?.takeIf { it.isNotBlank() }
        val embedCipher = secrets.embeddingKeyCipher?.takeIf { it.isNotBlank() }
        val chatPlain = chatCipher?.let { decrypt(AAD_CHAT, it) }
        val embedPlain = embedCipher?.let { decrypt(AAD_EMBEDDING, it) }
        val chatDecryptFailed = chatCipher != null && chatPlain == null
        val embedDecryptFailed = embedCipher != null && embedPlain == null
        val loaded = snapshot.aiPublic.toAiConfig(
            chatKey = chatPlain.orEmpty(),
            embedKey = embedPlain.orEmpty(),
        )
        loadedSuccessfully = true
        _keyStatus.value = AiKeyStatus(
            chatKeyDecryptFailed = chatDecryptFailed,
            embeddingKeyDecryptFailed = embedDecryptFailed,
        )
        _config.value = loaded
        return loaded
    }

    fun current(): AiConfig = _config.value

    /** Encrypts and persists [config]. Returns false before load or when storage fails. */
    suspend fun save(config: AiConfig): Boolean {
        if (!loadedSuccessfully) return false
        val public = AiConfigPublic.from(config.copy(polishPresets = normalizePolishPresets(config.polishPresets)))
        val oldSecrets = try {
            preferences.readAiSecrets()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        val status = _keyStatus.value
        val chatKey = config.chat.apiKey.trim()
        val embedKey = config.embedding.apiKey.trim()
        val chatCipher = when {
            chatKey.isNotEmpty() -> cipher.encryptSecret(AAD_CHAT, chatKey) ?: return false
            // A failed decrypt is not the same as an intentionally empty key: keep old ciphertext.
            status.chatKeyDecryptFailed -> oldSecrets.chatKeyCipher
            else -> null
        }
        val embedCipher = when {
            embedKey.isNotEmpty() -> cipher.encryptSecret(AAD_EMBEDDING, embedKey) ?: return false
            status.embeddingKeyDecryptFailed -> oldSecrets.embeddingKeyCipher
            else -> null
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
            _keyStatus.value = AiKeyStatus(
                chatKeyDecryptFailed = chatKey.isEmpty() &&
                    status.chatKeyDecryptFailed &&
                    !chatCipher.isNullOrBlank(),
                embeddingKeyDecryptFailed = embedKey.isEmpty() &&
                    status.embeddingKeyDecryptFailed &&
                    !embedCipher.isNullOrBlank(),
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /** Updates only the preset list; ciphertexts and other public fields stay untouched. */
    suspend fun savePolishPresets(presets: List<PolishPreset>): Boolean {
        if (!loadedSuccessfully) return false
        val normalized = normalizePolishPresets(presets)
        return try {
            preferences.setAiPolishPresets(normalized)
            _config.value = _config.value.copy(polishPresets = normalized)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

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
