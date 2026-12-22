package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.images.ImageCacheManager
import com.brycewg.rememos.ui.markdown.MarkdownParseCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Clears local memo data, image caches and parsed Markdown state when the session changes. */
class AppSessionDataCleaner(
    private val syncManager: MemoSyncManager,
    private val imageCacheManager: ImageCacheManager,
) : SessionDataCleaner {
    override suspend fun cancelSyncAndClearAll(): Boolean {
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
}
