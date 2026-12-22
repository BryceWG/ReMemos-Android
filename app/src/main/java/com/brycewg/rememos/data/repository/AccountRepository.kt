package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.local.prefs.SecureVault
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.data.remote.memos.normalizeServerUrl
import com.brycewg.rememos.domain.model.AccountInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface AuthState {
    data object Loading : AuthState
    data object LoggedOut : AuthState
    data class LoggedIn(val account: AccountInfo) : AuthState
}

sealed interface LoginResult {
    data class Success(val account: AccountInfo) : LoginResult
    data class Failure(val kind: LoginFailureKind, val statusCode: Int? = null) : LoginResult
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
}

class AccountRepository(
    private val preferences: AppPreferences,
    private val secureVault: SecureVault,
    private val clientFactory: (serverUrl: String, token: String) -> MemosApiClient =
        { serverUrl, token -> MemosApiClient(serverUrl, token) },
) {
    private val _authState = MutableStateFlow<AuthState>(AuthState.Loading)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val mutex = Mutex()
    private var apiClient: MemosApiClient? = null

    /** Restores the persisted session. An unreadable or undecryptable PAT logs the user out. */
    suspend fun restore() = mutex.withLock {
        _authState.value = AuthState.Loading
        val account = try {
            preferences.readAccount()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (account == null || account.serverUrl.isBlank() || account.username.isBlank()) {
            clearStoredSessionLocked(clearAccountMeta = account != null)
            _authState.value = AuthState.LoggedOut
            return@withLock
        }
        val pat = secureVault.loadPat()
        if (pat.isNullOrBlank()) {
            clearStoredSessionLocked(clearAccountMeta = true)
            _authState.value = AuthState.LoggedOut
            return@withLock
        }
        closeClientLocked()
        apiClient = clientFactory(account.serverUrl, pat)
        _authState.value = AuthState.LoggedIn(account)
    }

    /**
     * Validates the PAT with `GET /api/auth/me`. The token is only persisted after the server
     * confirms the identity; failed attempts never touch DataStore or the vault.
     */
    suspend fun login(rawServerUrl: String, rawToken: String): LoginResult {
        val token = rawToken.trim()
        if (rawServerUrl.isBlank() || token.isBlank()) {
            return LoginResult.Failure(LoginFailureKind.InvalidInput)
        }
        val normalized = normalizeServerUrl(rawServerUrl)
            ?: return LoginResult.Failure(LoginFailureKind.InvalidServerUrl)

        val client = clientFactory(normalized, token)
        val result = try {
            client.getCurrentUser()
        } catch (e: CancellationException) {
            client.close()
            throw e
        } catch (_: Exception) {
            client.close()
            return LoginResult.Failure(LoginFailureKind.NetworkUnavailable)
        }
        if (result !is MemosResult.Success) {
            client.close()
            return LoginResult.Failure(result.toFailureKind(), result.statusCodeOrNull())
        }

        val user = result.value
        val username = user.username.ifBlank { user.name }
        val account = AccountInfo(
            serverUrl = normalized,
            username = username,
            displayName = user.displayName,
        )
        return mutex.withLock {
            val savedToken = secureVault.savePat(token)
            if (!savedToken) {
                client.close()
                return@withLock LoginResult.Failure(LoginFailureKind.StorageError)
            }
            val savedAccount = try {
                preferences.saveAccount(account)
                true
            } catch (e: CancellationException) {
                secureVault.clearPat()
                client.close()
                throw e
            } catch (_: Exception) {
                false
            }
            if (!savedAccount) {
                secureVault.clearPat()
                client.close()
                return@withLock LoginResult.Failure(LoginFailureKind.StorageError)
            }
            closeClientLocked()
            apiClient = client
            _authState.value = AuthState.LoggedIn(account)
            LoginResult.Success(account)
        }
    }

    suspend fun logout() = mutex.withLock {
        closeClientLocked()
        clearStoredSessionLocked(clearAccountMeta = true)
        _authState.value = AuthState.LoggedOut
    }

    fun currentClient(): MemosApiClient? = apiClient

    private suspend fun clearStoredSessionLocked(clearAccountMeta: Boolean) {
        try {
            secureVault.clearPat()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Ignore storage errors during logout; in-memory state still logs the user out.
        }
        if (clearAccountMeta) {
            try {
                preferences.clearAccount()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Ignore; next restore validates the missing/invalid token anyway.
            }
        }
    }

    private fun closeClientLocked() {
        apiClient?.close()
        apiClient = null
    }

    private fun MemosResult<*>.statusCodeOrNull(): Int? = when (this) {
        is MemosResult.Unauthorized -> statusCode
        is MemosResult.ServerError -> statusCode
        else -> null
    }

    private fun MemosResult<*>.toFailureKind(): LoginFailureKind = when (this) {
        is MemosResult.Unauthorized -> LoginFailureKind.Unauthorized
        is MemosResult.NetworkUnavailable -> LoginFailureKind.NetworkUnavailable
        is MemosResult.Timeout -> LoginFailureKind.Timeout
        is MemosResult.ServerError -> LoginFailureKind.ServerError
        is MemosResult.InvalidResponse -> LoginFailureKind.InvalidResponse
        is MemosResult.InvalidServerUrl -> LoginFailureKind.InvalidServerUrl
        is MemosResult.InvalidRequest -> LoginFailureKind.InvalidInput
        is MemosResult.Success -> LoginFailureKind.InvalidResponse
    }
}
