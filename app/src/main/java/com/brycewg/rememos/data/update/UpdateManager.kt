package com.brycewg.rememos.data.update

import com.brycewg.rememos.data.local.prefs.AppPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class UpdateUiState(
    val checking: Boolean = false,
    val available: ReleaseInfo? = null,
    val statusMessage: String = "",
    val lastError: String? = null,
    val dismissedVersion: String? = null,
)

class UpdateManager(
    private val preferences: AppPreferences,
    private val currentVersion: String,
    private val checker: UpdateChecker = UpdateChecker(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private val mutex = Mutex()
    private var autoChecked = false

    fun checkIfAutoOnce() {
        if (autoChecked) return
        autoChecked = true
        scope.launch {
            val prefs = runCatching { preferences.snapshot() }.getOrNull() ?: return@launch
            if (!prefs.autoCheckUpdate) return@launch
            checkInternal(manual = false, customUrl = prefs.updateCheckUrl)
        }
    }

    fun check(manual: Boolean) {
        scope.launch {
            val prefs = runCatching { preferences.snapshot() }.getOrNull()
            checkInternal(manual = manual, customUrl = prefs?.updateCheckUrl.orEmpty())
        }
    }

    /** Hides the timeline update banner for this session without changing update preferences. */
    fun dismissAvailableUpdate() {
        _state.update { state ->
            state.copy(dismissedVersion = state.available?.version)
        }
    }

    private suspend fun checkInternal(manual: Boolean, customUrl: String) {
        if (!mutex.tryLock()) {
            if (manual) {
                _state.update { it.copy(statusMessage = "正在检查更新...") }
            }
            return
        }
        try {
            if (_state.value.checking) return
            val url = effectiveUpdateUrl(customUrl)
            _state.update {
                it.copy(
                    checking = true,
                    statusMessage = if (manual) "正在检查更新..." else it.statusMessage,
                    lastError = null,
                )
            }
            try {
                val result = checker.check(url, currentVersion)
                if (result.hasUpdate) {
                    _state.update {
                        it.copy(
                            checking = false,
                            available = result.latest,
                            statusMessage = "发现新版本 v${normalizeVersion(result.latest.version)}（当前 v${result.currentVersion}）",
                            lastError = null,
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            checking = false,
                            available = null,
                            statusMessage = if (manual) {
                                "当前已是最新版本 v${result.currentVersion}"
                            } else {
                                ""
                            },
                            lastError = null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Automatic failures stay silent; manual checks surface a concise error.
                if (manual) {
                    val message = e.message?.takeIf { it.isNotBlank() } ?: "检查更新失败"
                    _state.update {
                        it.copy(
                            checking = false,
                            statusMessage = "检查更新失败: $message",
                            lastError = message,
                        )
                    }
                } else {
                    _state.update { it.copy(checking = false) }
                }
            }
        } finally {
            mutex.unlock()
        }
    }
}
