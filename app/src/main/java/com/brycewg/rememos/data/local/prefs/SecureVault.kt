package com.brycewg.rememos.data.local.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.crypto.tink.Aead
import com.google.crypto.tink.integration.android.AndroidKeystore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import java.util.Base64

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
 * - Any failure to load/decrypt (missing key, corrupted ciphertext, tag mismatch, Keystore
 *   error) is treated as "logged out": [loadPat] returns null and never crashes the app.
 */
class SecureVault(
    private val dataStore: DataStore<Preferences>,
) {
    suspend fun savePat(token: String): Boolean {
        val normalized = token.trim()
        if (normalized.isEmpty()) return false
        return try {
            withContext(Dispatchers.IO) {
                val encrypted = encrypt(normalized)
                dataStore.edit { prefs -> prefs[PAT_CIPHERTEXT_KEY] = encrypted }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun loadPat(): String? {
        return try {
            withContext(Dispatchers.IO) {
                val stored = dataStore.data.first()[PAT_CIPHERTEXT_KEY] ?: return@withContext null
                decrypt(stored)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun clearPat() {
        try {
            dataStore.edit { prefs -> prefs.remove(PAT_CIPHERTEXT_KEY) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Clearing is best effort; a missing entry or IO error still means no usable token.
        }
    }

    internal suspend fun hasStoredCiphertext(): Boolean = try {
        dataStore.data.first()[PAT_CIPHERTEXT_KEY] != null
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private fun encrypt(plaintext: String): String {
        val aead = getOrCreateAead()
        val ciphertext = aead.encrypt(plaintext.toByteArray(Charsets.UTF_8), ASSOCIATED_DATA)
        return Base64.getEncoder().encodeToString(ciphertext)
    }

    private fun decrypt(encoded: String): String? {
        val ciphertext = try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (ciphertext.size < MIN_CIPHERTEXT_LENGTH) return null
        val aead = loadAead() ?: return null
        return try {
            aead.decrypt(ciphertext, ASSOCIATED_DATA).toString(Charsets.UTF_8)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrCreateAead(): Aead {
        synchronized(KEY_LOCK) {
            if (!AndroidKeystore.hasKey(KEY_ALIAS)) {
                AndroidKeystore.generateNewAes256GcmKey(KEY_ALIAS)
            }
            return AndroidKeystore.getAead(KEY_ALIAS)
        }
    }

    private fun loadAead(): Aead? {
        synchronized(KEY_LOCK) {
            return try {
                if (!AndroidKeystore.hasKey(KEY_ALIAS)) {
                    null
                } else {
                    AndroidKeystore.getAead(KEY_ALIAS)
                }
            } catch (_: GeneralSecurityException) {
                null
            } catch (_: Exception) {
                null
            }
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
