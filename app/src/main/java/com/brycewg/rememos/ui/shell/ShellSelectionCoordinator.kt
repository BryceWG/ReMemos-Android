package com.brycewg.rememos.ui.shell

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.utils.springAnimateToPage

@Stable
class ShellSelectionCoordinator(
    private val pagerState: PagerState,
    private val scope: CoroutineScope,
) {
    var selectedIndex by mutableIntStateOf(pagerState.currentPage)
        private set
    var isNavigating by mutableStateOf(false)
        private set

    private var generation = 0
    private var activeJob: Job? = null

    fun select(target: Int) {
        if (target !in 0 until pagerState.pageCount) return
        val token = ++generation
        activeJob?.cancel()
        selectedIndex = target
        isNavigating = true
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (pagerState.pageCount == 2) {
                    pagerState.springAnimateToPage(target)
                } else {
                    pagerState.scrollToPage(target)
                }
            } finally {
                if (token == generation) {
                    isNavigating = false
                    selectedIndex = pagerState.currentPage
                    activeJob = null
                }
            }
        }
        activeJob = job
        job.start()
    }

    fun onUserSwipeTakeover() {
        generation++
        activeJob?.cancel()
        activeJob = null
        isNavigating = false
        selectedIndex = pagerState.currentPage
    }

    fun syncFromCurrentPage(currentPage: Int) {
        if (!isNavigating) selectedIndex = currentPage
    }
}

@Composable
fun rememberShellSelection(pagerState: PagerState): ShellSelectionCoordinator {
    val scope = rememberCoroutineScope()
    val coordinator = remember(pagerState, scope) { ShellSelectionCoordinator(pagerState, scope) }
    LaunchedEffect(pagerState, coordinator) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { coordinator.syncFromCurrentPage(it) }
    }
    LaunchedEffect(pagerState, coordinator) {
        snapshotFlow { pagerState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling ->
                if (scrolling && coordinator.isNavigating && pagerState.currentPage != coordinator.selectedIndex) {
                    coordinator.onUserSwipeTakeover()
                }
            }
    }
    return coordinator
}
