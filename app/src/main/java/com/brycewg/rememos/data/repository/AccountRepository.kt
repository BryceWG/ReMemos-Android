package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.images.ImageAuthStore
import com.brycewg.rememos.data.local.prefs.AccountReadResult
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.local.prefs.PatLoadResult
import com.brycewg.rememos.data.local.prefs.PatVault
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.data.remote.memos.normalizeServerUrl
import com.brycewg.rememos.domain.model.AccountInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface AuthState {
    data object Loading : AuthState
    data object LoggedOut : AuthState
    data class LoggedIn(val account: AccountInfo) : AuthState
}

sealed interface LoginResult {
    data class Success(val account: AccountInfo) : LoginResult
    data class Failure(
        val kind: LoginFailureKind,
        val statusCode: Int? = null,
        val redirectTarget: String? = null,
    ) : LoginResult
}

enum class LoginFailureKind {
    InvalidInput,
    InvalidServerUrl,
    Unauthorized,
    NetworkUnavailable,
    Timeout,
    ServerError,
    InvalidResponse,
    StorageError,
    CrossOriginRedirect,
}

sealed interface LogoutResult {
    data object Success : LogoutResult
    data object StorageError : LogoutResult
}

class AccountRepository(
    private val preferences: AppPreferences,
    private val secureVault: PatVault,
    private val clientFactory: (serverUrl: String, token: String) -> MemosApiClient =
        { serverUrl, token -> MemosApiClient(serverUrl, token) },
    private val sessionData: SessionDataCleaner = SessionDataCleaner { true },
    private val imageAuth: ImageAuthStore = ImageAuthStore(),
) {
    private val _authState = MutableStateFlow<AuthState>(AuthState.Loading)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val mutex = Mutex()
    private var apiClient: MemosApiClient? = null
    private var restoreCompleted = false

    /**
     * Restores the persisted session once per process. Activity recreation reuses the already
     * restored in-memory state. Missing or definitely-corrupt credentials are cleared, while
     * transient storage/Keystore failures keep the stored data untouched so a later call can retry.
     */
    suspend fun restore() = mutex.withLock {
        if (restoreCompleted) return@withLock
        _authState.value = AuthState.Loading

        val account = when (val accountResult = preferences.readAccount()) {
            is AccountReadResult.Unavailable -> {
                // Temporary read failure: never delete credentials; leave restoreCompleted false.
                _authState.value = AuthState.LoggedOut
                return@withLock
            }
            AccountReadResult.Missing -> {
                clearStoredSessionLocked()
                closeClientLocked()
                completePendingLocalDataCleanupIfNeeded()
                restoreCompleted = true
                _authState.value = AuthState.LoggedOut
                return@withLock
            }
            is AccountReadResult.Found -> accountResult.account
        }
        if (account.serverUrl.isBlank() || account.username.isBlank()) {
            clearStoredSessionLocked()
            closeClientLocked()
            completePendingLocalDataCleanupIfNeeded()
            restoreCompleted = true
            _authState.value = AuthState.LoggedOut
            return@withLock
        }

        when (val pat = secureVault.loadPat()) {
            is PatLoadResult.Available -> {
                val token = pat.token.trim()
                if (token.isBlank()) {
                    clearStoredSessionLocked()
                    closeClientLocked()
                    completePendingLocalDataCleanupIfNeeded()
                    restoreCompleted = true
                    _authState.value = AuthState.LoggedOut
                    return@withLock
                }
                closeClientLocked()
                apiClient = clientFactory(account.serverUrl, token)
                imageAuth.update(account.serverUrl, token)
                sessionData.beginSessionWrites()
                restoreCompleted = true
                _authState.value = AuthState.LoggedIn(account)
            }
            PatLoadResult.Missing, PatLoadResult.Corrupt -> {
                clearStoredSessionLocked()
                closeClientLocked()
                completePendingLocalDataCleanupIfNeeded()
                restoreCompleted = true
                _authState.value = AuthState.LoggedOut
            }
            is PatLoadResult.Unavailable -> {
                // Temporary Keystore/DataStore failure: keep stored session intact for retry.
                closeClientLocked()
                _authState.value = AuthState.LoggedOut
            }
        }
    }

    /**
     * Validates the PAT with `GET /api/auth/me`. The token and account metadata are committed in
     * one atomic DataStore edit only after the server confirms the identity. Once the commit
     * starts it runs under [NonCancellable] so cancellation cannot leave partial credentials.
     */
    suspend fun login(rawServerUrl: String, rawToken: String): LoginResult {
        val token = rawToken.trim()
        if (rawServerUrl.isBlank() || token.isBlank()) {
            return LoginResult.Failure(LoginFailureKind.InvalidInput)
        }
        val normalized = normalizeServerUrl(rawServerUrl)
            ?: return LoginResult.Failure(LoginFailureKind.InvalidServerUrl)

        val client = clientFactory(normalized, token)
        var handedOff = false
        try {
            val result = try {
                client.getCurrentUser()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return LoginResult.Failure(LoginFailureKind.NetworkUnavailable)
            }
            if (result !is MemosResult.Success) {
                return result.toLoginFailure()
            }

            val user = result.value
            val username = user.username.ifBlank { user.name }
            if (username.isBlank()) {
                return LoginResult.Failure(LoginFailureKind.InvalidResponse)
            }
            val account = AccountInfo(
                serverUrl = normalized,
                username = username,
                displayName = user.displayName,
                name = user.name,
            )
            // Clear any previous account's local notes (and retry a failed logout cleanup)
            // before the new session becomes visible. Queries are also account-scoped.
            val localCleanupOk = try {
                sessionData.cancelSyncAndClearAll()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!localCleanupOk) {
                return LoginResult.Failure(LoginFailureKind.StorageError)
            }
            val encryptedPat = secureVault.encryptPat(token)
                ?: return LoginResult.Failure(LoginFailureKind.StorageError)

            return mutex.withLock {
                currentCoroutineContext().ensureActive()
                try {
                    withContext(NonCancellable) {
                        preferences.saveSession(account, encryptedPat)
                        closeClientLocked()
                        apiClient = client
                        imageAuth.update(account.serverUrl, token)
                        sessionData.beginSessionWrites()
                        restoreCompleted = true
                        _authState.value = AuthState.LoggedIn(account)
                        handedOff = true
                    }
                    LoginResult.Success(account)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    LoginResult.Failure(LoginFailureKind.StorageError)
                }
            }
        } finally {
            if (!handedOff) client.close()
        }
    }

    suspend fun logout(): LogoutResult = mutex.withLock {
        try {
            withContext(NonCancellable) {
                val dataCleared = try {
                    sessionData.cancelSyncAndClearAll()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                preferences.clearSession(dataCleanupPending = !dataCleared)
                closeClientLocked()
                restoreCompleted = true
                _authState.value = AuthState.LoggedOut
            }
            LogoutResult.Success
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Clearing credentials failed: keep the in-memory session and client so the user can retry.
            sessionData.beginSessionWrites()
            LogoutResult.StorageError
        }
    }

    fun currentClient(): MemosApiClient? = apiClient

    private suspend fun clearStoredSessionLocked() {
        try {
            withContext(NonCancellable) { preferences.clearSession(dataCleanupPending = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Invalid session remains unusable; the next restore retries cleanup.
        }
    }

    private suspend fun completePendingLocalDataCleanupIfNeeded() {
        if (!preferences.isLocalDataCleanupPending()) return
        val cleared = try {
            sessionData.cancelSyncAndClearAll()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (!cleared) return
        try {
            preferences.setLocalDataCleanupPending(false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Marker stays set; the next login will attempt cleanup again before signing in.
        }
    }

    private fun closeClientLocked() {
        apiClient?.close()
        apiClient = null
        imageAuth.clear()
    }

    private fun MemosResult<*>.toLoginFailure(): LoginResult.Failure = when (this) {
        is MemosResult.Unauthorized -> LoginResult.Failure(
            kind = LoginFailureKind.Unauthorized,
            statusCode = statusCode,
        )
        is MemosResult.NetworkUnavailable -> LoginResult.Failure(LoginFailureKind.NetworkUnavailable)
        is MemosResult.Timeout -> LoginResult.Failure(LoginFailureKind.Timeout)
        is MemosResult.ServerError -> LoginResult.Failure(
            kind = LoginFailureKind.ServerError,
            statusCode = statusCode,
        )
        is MemosResult.InvalidResponse -> LoginResult.Failure(LoginFailureKind.InvalidResponse)
        is MemosResult.InvalidServerUrl -> LoginResult.Failure(LoginFailureKind.InvalidServerUrl)
        is MemosResult.InvalidRequest -> LoginResult.Failure(LoginFailureKind.InvalidInput)
        is MemosResult.CrossOriginRedirect -> LoginResult.Failure(
            kind = LoginFailureKind.CrossOriginRedirect,
            redirectTarget = targetOrigin,
        )
        is MemosResult.PayloadTooLarge -> LoginResult.Failure(LoginFailureKind.InvalidResponse)
        is MemosResult.Success -> LoginResult.Failure(LoginFailureKind.InvalidResponse)
    }
}
