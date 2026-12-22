package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.attachments.AttachmentFileStore
import com.brycewg.rememos.data.images.ImageCacheCleaner
import com.brycewg.rememos.data.share.ShareExportCache
import com.brycewg.rememos.ui.markdown.MarkdownParseCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Clears local memo data, drafts, image caches and parsed Markdown state when the session changes. */
class AppSessionDataCleaner(
    private val writeCoordinator: MemoWriteCoordinator,
    private val syncManager: MemoSyncManager,
    private val imageCacheManager: ImageCacheCleaner,
    private val draftFiles: AttachmentFileStore? = null,
    private val embeddingManager: com.brycewg.rememos.data.embedding.EmbeddingManager? = null,
    private val shareExportCache: ShareExportCache? = null,
) : SessionDataCleaner {
    override suspend fun cancelSyncAndClearAll(): Boolean {
        // Block new writes and wait for in-flight mutations to finish their rollback before the
        // database is wiped, so a late finalize cannot upsert the old account's content.
        writeCoordinator.disableWritesAndCancelAndJoin()
        try {
            embeddingManager?.cancelAndJoin()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Embedding cancellation is best effort before clearing local data.
        }
        val cleared = syncManager.cancelSyncAndClearAll()
        try {
            withContext(Dispatchers.IO) { imageCacheManager.clear() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Cache cleanup is best effort; credentials/local data cleanup result is authoritative.
        }
        try {
            withContext(Dispatchers.IO) { draftFiles?.clear() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Draft file cleanup is best effort; Room draft rows were cleared with local data.
        }
        try {
            withContext(Dispatchers.IO) { shareExportCache?.clear() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Shared PNG cache cleanup is best effort; credentials/local data cleanup is authoritative.
        }
        MarkdownParseCache.shared.clear()
        return cleared
    }

    override fun beginSessionWrites() {
        writeCoordinator.enableWrites()
    }
}
