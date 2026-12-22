package com.brycewg.rememos.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.brycewg.rememos.data.local.prefs.AccountReadResult
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.local.prefs.PatLoadResult
import com.brycewg.rememos.data.local.prefs.PatVault
import com.brycewg.rememos.data.local.prefs.SecureVault
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.MemoSortField
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AccountRepositoryTest {
    private val account = AccountInfo(
        serverUrl = "https://memos.example.com",
        username = "alice",
        displayName = "Alice",
        name = "users/1",
    )

    private class FakeDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow<Preferences>(emptyPreferences())
        var readError: IOException? = null
        var updateError: IOException? = null
        var beforeUpdate: (suspend () -> Unit)? = null
        var successfulUpdates = 0
            private set

        override val data: Flow<Preferences> = flow {
            readError?.let { throw it }
            emit(state.value)
        }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            beforeUpdate?.invoke()
            updateError?.let { throw it }
            val updated = transform(state.value)
            state.value = updated
            successfulUpdates++
            return updated
        }

        fun snapshot(): Preferences = state.value
    }

    private class FakePatVault : PatVault {
        var nextEncrypted: String? = "encrypted-pat"
        var loadResult: PatLoadResult = PatLoadResult.Missing
        var encryptCalls = 0
        var loadCalls = 0
        var lastEncryptedToken: String? = null

        override suspend fun encryptPat(token: String): String? {
            encryptCalls++
            lastEncryptedToken = token
            return nextEncrypted
        }

        override suspend fun loadPat(): PatLoadResult {
            loadCalls++
            return loadResult
        }
    }

    private fun authMeJson(
        name: String = "users/1",
        username: String = "alice",
        displayName: String = "Alice",
    ): String = """
        {"user":{"name":"$name","username":"$username","displayName":"$displayName","role":"USER"}}
    """.trimIndent()

    private fun jsonResponse(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ): MockRequestHandleScope.() -> HttpResponseData = {
        respond(
            content = body,
            status = status,
            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        )
    }

    private fun repository(
        preferences: AppPreferences,
        vault: PatVault,
        clients: MutableList<MemosApiClient> = mutableListOf(),
        sessionData: SessionDataCleaner = SessionDataCleaner { true },
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): AccountRepository {
        val factory: (String, String) -> MemosApiClient = { serverUrl, token ->
            val engine = MockEngine { request -> handler(request) }
            val httpClient = HttpClient(engine) {
                expectSuccess = false
                followRedirects = false
            }
            MemosApiClient(serverUrl, token, httpClient).also { clients += it }
        }
        return AccountRepository(preferences, vault, factory, sessionData)
    }

    @Test
    fun loginPersistsAccountNameAndEncryptedPatInSingleAtomicUpdate() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        val vault = FakePatVault().apply { nextEncrypted = "enc-pat-1" }
        val repository = repository(
            preferences,
            vault,
            handler = { jsonResponse(authMeJson())() },
        )

        val result = repository.login("https://memos.example.com/api", "token-123")

        assertTrue(result is LoginResult.Success)
        assertEquals(account, (result as LoginResult.Success).account)
        assertEquals(AuthState.LoggedIn(account), repository.authState.value)
        assertEquals("token-123", vault.lastEncryptedToken)
        assertEquals(1, vault.encryptCalls)
        assertEquals(1, dataStore.successfulUpdates)

        val stored = dataStore.snapshot()
        assertEquals(account.serverUrl, stored[AppPreferences.KEY_SERVER_URL])
        assertEquals(account.username, stored[AppPreferences.KEY_USERNAME])
        assertEquals(account.displayName, stored[AppPreferences.KEY_DISPLAY_NAME])
        assertEquals(account.name, stored[AppPreferences.KEY_USER_NAME])
        assertEquals("enc-pat-1", stored[SecureVault.PAT_CIPHERTEXT_KEY])
        assertNotNull(repository.currentClient())
    }

    @Test
    fun restoreLoadsPersistedAccountIncludingNameAndRunsOncePerProcess() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        preferences.saveSession(account, "enc-pat")
        val vault = FakePatVault().apply { loadResult = PatLoadResult.Available("token-123") }
        val repository = repository(
            preferences,
            vault,
            handler = { error("restore must not make network calls") },
        )

        repository.restore()

        assertEquals(AuthState.LoggedIn(account), repository.authState.value)
        assertEquals(1, vault.loadCalls)
        assertNotNull(repository.currentClient())

        repository.restore()
        assertEquals(1, vault.loadCalls)
        assertEquals(AuthState.LoggedIn(account), repository.authState.value)
    }

    @Test
    fun transientAccountReadFailureKeepsStoredSessionAndAllowsRetry() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        preferences.saveSession(account, "enc-pat")
        val updatesBeforeRestore = dataStore.successfulUpdates
        val vault = FakePatVault().apply { loadResult = PatLoadResult.Available("token-123") }
        dataStore.readError = IOException("disk temporarily unavailable")
        val repository = repository(
            preferences,
            vault,
            handler = { error("restore must not make network calls") },
        )

        repository.restore()

        assertEquals(AuthState.LoggedOut, repository.authState.value)
        val stored = dataStore.snapshot()
        assertEquals(account.serverUrl, stored[AppPreferences.KEY_SERVER_URL])
        assertEquals(account.name, stored[AppPreferences.KEY_USER_NAME])
        assertEquals("enc-pat", stored[SecureVault.PAT_CIPHERTEXT_KEY])
        assertEquals(updatesBeforeRestore, dataStore.successfulUpdates)

        dataStore.readError = null
        repository.restore()
        assertEquals(AuthState.LoggedIn(account), repository.authState.value)
    }

    @Test
    fun transientPatLoadFailureKeepsStoredSessionAndAllowsRetry() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        preferences.saveSession(account, "enc-pat")
        val vault = FakePatVault().apply {
            loadResult = PatLoadResult.Unavailable(IOException("keystore busy"))
        }
        val repository = repository(
            preferences,
            vault,
            handler = { error("restore must not make network calls") },
        )

        repository.restore()

        assertEquals(AuthState.LoggedOut, repository.authState.value)
        assertEquals("enc-pat", dataStore.snapshot()[SecureVault.PAT_CIPHERTEXT_KEY])
        assertEquals(account.serverUrl, dataStore.snapshot()[AppPreferences.KEY_SERVER_URL])
        assertEquals(1, vault.loadCalls)

        vault.loadResult = PatLoadResult.Available("token-123")
        repository.restore()
        assertEquals(AuthState.LoggedIn(account), repository.authState.value)
        assertEquals(2, vault.loadCalls)
    }

    @Test
    fun corruptCiphertextClearsSessionMetadataAndPatAtomically() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        preferences.saveSession(account, "enc-pat")
        val updatesBeforeRestore = dataStore.successfulUpdates
        val vault = FakePatVault().apply { loadResult = PatLoadResult.Corrupt }
        val repository = repository(
            preferences,
            vault,
            handler = { error("restore must not make network calls") },
        )

        repository.restore()

        assertEquals(AuthState.LoggedOut, repository.authState.value)
        assertEquals(updatesBeforeRestore + 1, dataStore.successfulUpdates)
        assertTrue(dataStore.snapshot().asMap().isEmpty())
        assertEquals(1, vault.loadCalls)
    }

    @Test
    fun logoutClearFailureKeepsSessionAndReportsStorageError() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        preferences.saveSession(account, "enc-pat")
        val vault = FakePatVault().apply { loadResult = PatLoadResult.Available("token-123") }
        val repository = repository(
            preferences,
            vault,
            handler = { error("restore must not make network calls") },
        )
        repository.restore()
        assertEquals(AuthState.LoggedIn(account), repository.authState.value)
        assertNotNull(repository.currentClient())

        dataStore.updateError = IOException("disk full")
        val failed = repository.logout()

        assertEquals(LogoutResult.StorageError, failed)
        assertEquals(AuthState.LoggedIn(account), repository.authState.value)
        assertNotNull(repository.currentClient())
        assertEquals("enc-pat", dataStore.snapshot()[SecureVault.PAT_CIPHERTEXT_KEY])
        assertEquals(account.serverUrl, dataStore.snapshot()[AppPreferences.KEY_SERVER_URL])

        dataStore.updateError = null
        val succeeded = repository.logout()
        assertEquals(LogoutResult.Success, succeeded)
        assertEquals(AuthState.LoggedOut, repository.authState.value)
        assertNull(repository.currentClient())
        assertTrue(dataStore.snapshot().asMap().isEmpty())
    }

    @Test
    fun loginCancellationDuringCommitCompletesAtomicallyAndKeepsClientConsistent() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        val vault = FakePatVault().apply { nextEncrypted = "enc-commit" }
        val clients = mutableListOf<MemosApiClient>()
        val repository = repository(
            preferences,
            vault,
            clients = clients,
            handler = { jsonResponse(authMeJson())() },
        )
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        dataStore.beforeUpdate = {
            started.complete(Unit)
            release.await()
        }

        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            repository.login("https://memos.example.com", "token-123")
        }
        withTimeout(2_000) { started.await() }
        job.cancel()
        release.complete(Unit)
        withTimeout(2_000) { job.join() }

        assertEquals(1, dataStore.successfulUpdates)
        val stored = dataStore.snapshot()
        assertEquals(account.serverUrl, stored[AppPreferences.KEY_SERVER_URL])
        assertEquals(account.username, stored[AppPreferences.KEY_USERNAME])
        assertEquals(account.name, stored[AppPreferences.KEY_USER_NAME])
        assertEquals("enc-commit", stored[SecureVault.PAT_CIPHERTEXT_KEY])
        assertEquals(AuthState.LoggedIn(account), repository.authState.value)
        val activeClient = repository.currentClient()
        assertNotNull(activeClient)
        // The committed client must remain usable (not closed by the cancellation cleanup).
        val followUp = activeClient!!.getCurrentUser()
        assertTrue(followUp is MemosResult.Success)
    }

    @Test
    fun loginStorageFailureClosesClientAndLeavesNoCredentials() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        val vault = FakePatVault().apply { nextEncrypted = "enc-pat" }
        val clients = mutableListOf<MemosApiClient>()
        val repository = repository(
            preferences,
            vault,
            clients = clients,
            handler = { jsonResponse(authMeJson())() },
        )
        dataStore.updateError = IOException("disk full")

        val result = repository.login("https://memos.example.com", "token-123")

        assertTrue(result is LoginResult.Failure)
        assertEquals(LoginFailureKind.StorageError, (result as LoginResult.Failure).kind)
        assertEquals(0, dataStore.successfulUpdates)
        assertTrue(dataStore.snapshot().asMap().isEmpty())
        assertNull(repository.currentClient())
        assertEquals(1, clients.size)
        // The failed login client was closed; a closed Ktor client can no longer be used.
        val closedFailure = try {
            clients.single().getCurrentUser()
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            e
        } catch (e: Exception) {
            e
        }
        assertNotNull(closedFailure)
    }

    @Test
    fun loginMapsCrossOriginHttpToHttpsRedirectToActionableFailure() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        val vault = FakePatVault()
        val repository = repository(
            preferences,
            vault,
            handler = {
                respond(
                    content = "",
                    status = HttpStatusCode.Found,
                    headers = headersOf(
                        HttpHeaders.Location,
                        "https://memos.example.com/api/auth/me",
                    ),
                )
            },
        )

        val result = repository.login("http://memos.example.com", "token-123")

        assertTrue(result is LoginResult.Failure)
        result as LoginResult.Failure
        assertEquals(LoginFailureKind.CrossOriginRedirect, result.kind)
        assertEquals("https://memos.example.com", result.redirectTarget)
        assertEquals(0, vault.encryptCalls)
        assertEquals(0, dataStore.successfulUpdates)
        assertNull(repository.currentClient())
    }

    @Test
    fun loginWithInvalidUrlDoesNotCreateClient() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        val vault = FakePatVault()
        val repository = repository(
            preferences,
            vault,
            handler = { error("invalid url must not reach network") },
        )

        val result = repository.login("https://user:pass@memos.example.com", "token-123")

        assertTrue(result is LoginResult.Failure)
        assertEquals(LoginFailureKind.InvalidServerUrl, (result as LoginResult.Failure).kind)
        assertEquals(0, dataStore.successfulUpdates)
    }

    @Test
    fun preferencesFlowMapsAccountNameAndReadAccountDistinguishesMissing() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        assertEquals(AccountReadResult.Missing, preferences.readAccount())

        preferences.saveSession(account, "enc-pat")
        val read = preferences.readAccount()
        assertTrue(read is AccountReadResult.Found)
        assertEquals(account, (read as AccountReadResult.Found).account)
    }

    @Test
    fun loginClearsOldLocalDataBeforeCommittingAndRemovesCleanupMarker() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        preferences.setLocalDataCleanupPending(true)
        val vault = FakePatVault().apply { nextEncrypted = "enc-pat" }
        var clearCalls = 0
        val repository = repository(
            preferences,
            vault,
            sessionData = SessionDataCleaner {
                clearCalls++
                true
            },
            handler = { jsonResponse(authMeJson())() },
        )

        val result = repository.login("https://memos.example.com", "token-123")

        assertTrue(result is LoginResult.Success)
        assertEquals(1, clearCalls)
        assertEquals(AuthState.LoggedIn(account), repository.authState.value)
        assertEquals(false, preferences.isLocalDataCleanupPending())
        assertNotNull(dataStore.snapshot()[SecureVault.PAT_CIPHERTEXT_KEY])
    }

    @Test
    fun loginFailsWhenOldLocalDataCleanupCannotComplete() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        preferences.setLocalDataCleanupPending(true)
        val updatesBefore = dataStore.successfulUpdates
        val vault = FakePatVault()
        val clients = mutableListOf<MemosApiClient>()
        val repository = repository(
            preferences,
            vault,
            clients = clients,
            sessionData = SessionDataCleaner { false },
            handler = { jsonResponse(authMeJson())() },
        )

        val result = repository.login("https://memos.example.com", "token-123")

        assertTrue(result is LoginResult.Failure)
        assertEquals(LoginFailureKind.StorageError, (result as LoginResult.Failure).kind)
        assertEquals(updatesBefore, dataStore.successfulUpdates)
        assertEquals(true, preferences.isLocalDataCleanupPending())
        assertEquals(0, vault.encryptCalls)
        assertNull(repository.currentClient())
        assertEquals(1, clients.size)
    }

    @Test
    fun logoutDataCleanupFailureMarksPendingAndNextLoginRetriesCleanup() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        preferences.saveSession(account, "enc-pat")
        val vault = FakePatVault().apply { loadResult = PatLoadResult.Available("token-123") }
        var clearCalls = 0
        var cleanupSucceeds = false
        val repository = repository(
            preferences,
            vault,
            sessionData = SessionDataCleaner {
                clearCalls++
                cleanupSucceeds
            },
            handler = { jsonResponse(authMeJson())() },
        )
        repository.restore()
        assertEquals(AuthState.LoggedIn(account), repository.authState.value)

        val logout = repository.logout()
        assertEquals(LogoutResult.Success, logout)
        assertEquals(1, clearCalls)
        assertEquals(AuthState.LoggedOut, repository.authState.value)
        assertNull(repository.currentClient())
        assertEquals(true, preferences.isLocalDataCleanupPending())
        assertEquals(AccountReadResult.Missing, preferences.readAccount())

        cleanupSucceeds = true
        val login = repository.login("https://memos.example.com", "token-123")
        assertTrue(login is LoginResult.Success)
        assertEquals(2, clearCalls)
        assertEquals(false, preferences.isLocalDataCleanupPending())
    }

    @Test
    fun restoreMissingSessionRetriesPendingLocalDataCleanup() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        preferences.setLocalDataCleanupPending(true)
        val vault = FakePatVault()
        var clearCalls = 0
        var cleanupSucceeds = false
        val repository = repository(
            preferences,
            vault,
            sessionData = SessionDataCleaner {
                clearCalls++
                cleanupSucceeds
            },
            handler = { error("restore must not make network calls") },
        )

        repository.restore()
        assertEquals(AuthState.LoggedOut, repository.authState.value)
        assertEquals(1, clearCalls)
        assertEquals(true, preferences.isLocalDataCleanupPending())

        cleanupSucceeds = true
        val second = repository(
            preferences,
            vault,
            sessionData = SessionDataCleaner {
                clearCalls++
                cleanupSucceeds
            },
            handler = { error("restore must not make network calls") },
        )
        second.restore()
        assertEquals(2, clearCalls)
        assertEquals(false, preferences.isLocalDataCleanupPending())
    }

    @Test
    fun memoSortPreferencePersistsAndReadsBack() = runBlocking {
        val dataStore = FakeDataStore()
        val preferences = AppPreferences(dataStore)
        preferences.setMemoSort(MemoSortField.UPDATE_TIME, descending = false)
        val loaded = preferences.preferences.first()
        assertEquals(MemoSortField.UPDATE_TIME, loaded.memoSortField)
        assertEquals(false, loaded.memoSortDescending)
        assertEquals("update_time", dataStore.snapshot()[AppPreferences.KEY_MEMO_SORT_FIELD])
        assertEquals(false, dataStore.snapshot()[AppPreferences.KEY_MEMO_SORT_DESCENDING])
    }
}
