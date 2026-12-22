package com.brycewg.rememos.data.local.prefs

import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.crypto.tink.Aead
import com.google.crypto.tink.integration.android.AndroidKeystore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException

/** Result of trying to read the encrypted PAT from device storage. */
sealed interface PatLoadResult {
    data class Available(val token: String) : PatLoadResult

    /** No ciphertext is stored on this device. */
    data object Missing : PatLoadResult

    /** Ciphertext exists but can never be decrypted (malformed, wrong key, tag mismatch). */
    data object Corrupt : PatLoadResult

    /** Storage/Keystore could not be read right now; the stored session must be kept for retry. */
    data class Unavailable(val cause: Throwable? = null) : PatLoadResult
}

/** Encrypts and decrypts the Memos PAT without exposing plaintext to disk. */
interface PatVault {
    /** Encrypts [token], or returns null when the Keystore operation fails. */
    suspend fun encryptPat(token: String): String?

    /** Reads and decrypts the stored PAT, distinguishing missing/corrupt/transient failures. */
    suspend fun loadPat(): PatLoadResult
}

/** Generic additional-authenticated-data encryption backed by the same Android Keystore key. */
interface SecretCipher {
    suspend fun encryptSecret(associatedData: String, plaintext: String): String?

    suspend fun decryptSecret(associatedData: String, ciphertext: String): String?
}

/**
 * Encrypts the Memos PAT with Tink AEAD backed by a hardware-protected Android Keystore key.
 *
 * Design notes:
 * - Tink 1.24.0 marks `AndroidKeysetManager` as deprecated/not recommended. The recommended
 *   Android integration is the direct `AndroidKeystore` API: generate an AES-256-GCM key inside
 *   Android Keystore (`generateNewAes256GcmKey`) and obtain a Tink [Aead] primitive
 *   (`getAead`). The raw key never leaves the Keystore, so no keyset file has to be managed.
 * - Only the Base64 ciphertext is stored in the process-wide DataStore; no plaintext secret is
 *   ever written to disk or logs.
 * - Missing ciphertext, deterministic corruption and transient Keystore/storage failures are
 *   reported separately so session recovery never deletes credentials because of a temporary
 *   error. Atomic persistence of the ciphertext together with account metadata lives in
 *   [AppPreferences.saveSession] / [AppPreferences.clearSession].
 */
class SecureVault(
    private val dataStore: DataStore<Preferences>,
) : PatVault, SecretCipher {
    override suspend fun encryptSecret(associatedData: String, plaintext: String): String? {
        if (plaintext.isEmpty()) return null
        return try {
            withContext(Dispatchers.IO) {
                val aead = synchronized(KEY_LOCK) {
                    if (!AndroidKeystore.hasKey(KEY_ALIAS)) {
                        AndroidKeystore.generateNewAes256GcmKey(KEY_ALIAS)
                    }
                    AndroidKeystore.getAead(KEY_ALIAS)
                }
                val ciphertext = aead.encrypt(
                    plaintext.toByteArray(Charsets.UTF_8),
                    associatedData.toByteArray(Charsets.UTF_8),
                )
                Base64.getEncoder().encodeToString(ciphertext)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun decryptSecret(associatedData: String, ciphertext: String): String? {
        if (ciphertext.isBlank()) return null
        val decoded = try {
            Base64.getDecoder().decode(ciphertext)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (decoded.size < MIN_CIPHERTEXT_LENGTH) return null
        return try {
            withContext(Dispatchers.IO) {
                val aead = synchronized(KEY_LOCK) {
                    if (!AndroidKeystore.hasKey(KEY_ALIAS)) return@synchronized null
                    AndroidKeystore.getAead(KEY_ALIAS)
                } ?: return@withContext null
                val plaintext = aead.decrypt(
                    decoded,
                    associatedData.toByteArray(Charsets.UTF_8),
                ).toString(Charsets.UTF_8)
                plaintext.ifBlank { null }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
    override suspend fun encryptPat(token: String): String? {
        val normalized = token.trim()
        if (normalized.isEmpty()) return null
        return try {
            withContext(Dispatchers.IO) { encrypt(normalized) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun loadPat(): PatLoadResult {
        val stored = try {
            withContext(Dispatchers.IO) {
                dataStore.data.first()[PAT_CIPHERTEXT_KEY]
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return PatLoadResult.Unavailable(e)
        }
        if (stored == null) return PatLoadResult.Missing

        val ciphertext = try {
            Base64.getDecoder().decode(stored)
        } catch (_: IllegalArgumentException) {
            return PatLoadResult.Corrupt
        }
        if (ciphertext.size < MIN_CIPHERTEXT_LENGTH) return PatLoadResult.Corrupt

        return try {
            withContext(Dispatchers.IO) { decrypt(ciphertext) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PatLoadResult.Unavailable(e)
        }
    }

    private fun encrypt(plaintext: String): String {
        val aead = synchronized(KEY_LOCK) {
            if (!AndroidKeystore.hasKey(KEY_ALIAS)) {
                AndroidKeystore.generateNewAes256GcmKey(KEY_ALIAS)
            }
            AndroidKeystore.getAead(KEY_ALIAS)
        }
        val ciphertext = aead.encrypt(plaintext.toByteArray(Charsets.UTF_8), ASSOCIATED_DATA)
        return Base64.getEncoder().encodeToString(ciphertext)
    }

    private fun decrypt(ciphertext: ByteArray): PatLoadResult {
        val aead = try {
            synchronized(KEY_LOCK) {
                if (!AndroidKeystore.hasKey(KEY_ALIAS)) {
                    // The ciphertext exists but its Keystore key is gone; it can never be decrypted.
                    return PatLoadResult.Corrupt
                }
                AndroidKeystore.getAead(KEY_ALIAS)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keystore may be temporarily unavailable (for example while the device is locked).
            return PatLoadResult.Unavailable(e)
        }
        return try {
            val plaintext = aead.decrypt(ciphertext, ASSOCIATED_DATA).toString(Charsets.UTF_8)
            if (plaintext.isBlank()) PatLoadResult.Corrupt else PatLoadResult.Available(plaintext)
        } catch (_: AEADBadTagException) {
            // GCM tag mismatch: the ciphertext or key is deterministically unusable.
            PatLoadResult.Corrupt
        } catch (_: BadPaddingException) {
            PatLoadResult.Corrupt
        } catch (_: KeyPermanentlyInvalidatedException) {
            // The Keystore key was permanently invalidated (for example after a lock-screen reset).
            PatLoadResult.Corrupt
        } catch (e: Exception) {
            // Other provider/Keystore errors may be transient; keep the ciphertext for retry.
            PatLoadResult.Unavailable(e)
        }
    }

    companion object {
        private const val KEY_ALIAS = "rememos_pat_v1"
        private const val MIN_CIPHERTEXT_LENGTH = 12 + 16
        private val ASSOCIATED_DATA = "rememos.pat.v1".toByteArray(Charsets.UTF_8)
        private val KEY_LOCK = Any()

        const val PAT_CIPHERTEXT_KEY_NAME = "secure_pat_ciphertext"
        internal val PAT_CIPHERTEXT_KEY = stringPreferencesKey(PAT_CIPHERTEXT_KEY_NAME)
    }
}
