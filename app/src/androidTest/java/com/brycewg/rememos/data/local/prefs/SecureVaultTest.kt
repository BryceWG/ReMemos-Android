package com.brycewg.rememos.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.brycewg.rememos.domain.model.AccountInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Base64
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SecureVaultTest {
    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private lateinit var file: File
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var preferences: AppPreferences
    private lateinit var vault: SecureVault

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        file = File(context.filesDir, "vault_test_${UUID.randomUUID()}.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { file },
        )
        preferences = AppPreferences(dataStore)
        vault = SecureVault(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
        file.delete()
    }

    @Test
    fun savesLoadsAndClearsEncryptedSessionWithoutPlaintextOnDisk() = runBlocking {
        val token = "memos_pat_vault_test_token"
        val account = AccountInfo(
            serverUrl = "https://memos.example.com",
            username = "alice",
            displayName = "Alice",
            name = "users/1",
        )
        val encrypted = vault.encryptPat(token)
        assertNotNull(encrypted)
        preferences.saveSession(account, encrypted!!)

        val loaded = vault.loadPat()
        assertTrue(loaded is PatLoadResult.Available)
        assertEquals(token, (loaded as PatLoadResult.Available).token)

        val read = preferences.readAccount()
        assertTrue(read is AccountReadResult.Found)
        assertEquals(account, (read as AccountReadResult.Found).account)

        val raw = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(raw.contains(token))
        assertTrue(raw.contains(SecureVault.PAT_CIPHERTEXT_KEY_NAME))
        assertTrue(raw.contains(AppPreferences.KEY_USER_NAME_NAME))

        preferences.clearSession()
        assertEquals(PatLoadResult.Missing, vault.loadPat())
        assertEquals(AccountReadResult.Missing, preferences.readAccount())
    }

    @Test
    fun distinguishesMissingFromCorruptCiphertext() = runBlocking {
        assertEquals(PatLoadResult.Missing, vault.loadPat())

        val key = stringPreferencesKey(SecureVault.PAT_CIPHERTEXT_KEY_NAME)
        dataStore.edit { prefs -> prefs[key] = "not-valid-base64!!!" }
        assertEquals(PatLoadResult.Corrupt, vault.loadPat())

        dataStore.edit { prefs ->
            prefs[key] = Base64.getEncoder().encodeToString(ByteArray(64) { 7 })
        }
        assertEquals(PatLoadResult.Corrupt, vault.loadPat())

        val encrypted = vault.encryptPat("memos_pat_after_corruption")
        assertNotNull(encrypted)
        preferences.saveSession(
            AccountInfo("https://memos.example.com", "alice", "Alice", "users/1"),
            encrypted!!,
        )
        val loaded = vault.loadPat()
        assertTrue(loaded is PatLoadResult.Available)
        assertEquals("memos_pat_after_corruption", (loaded as PatLoadResult.Available).token)
    }
}
