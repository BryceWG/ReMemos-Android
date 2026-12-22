package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.images.ImageCacheCleaner
import com.brycewg.rememos.ui.markdown.MarkdownParseCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Clears local memo data, image caches and parsed Markdown state when the session changes. */
class AppSessionDataCleaner(
    private val syncManager: MemoSyncManager,
    private val taskToggleService: MemoTaskToggleService,
    private val imageCacheManager: ImageCacheCleaner,
) : SessionDataCleaner {
    override suspend fun cancelSyncAndClearAll(): Boolean {
        // Block new writes and wait for in-flight mutations to finish their rollback before the
        // database is wiped, so a late finalize cannot upsert the old account's content.
        taskToggleService.disableWritesAndCancelAndJoin()
        val cleared = syncManager.cancelSyncAndClearAll()
        try {
            withContext(Dispatchers.IO) { imageCacheManager.clear() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Cache cleanup is best effort; credentials/local data cleanup result is authoritative.
        }
        MarkdownParseCache.shared.clear()
        return cleared
    }

    override fun beginSessionWrites() {
        taskToggleService.enableWrites()
    }
}
