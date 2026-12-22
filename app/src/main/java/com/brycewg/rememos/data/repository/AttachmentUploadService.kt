package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.attachments.DraftAttachmentFiles
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class AttachmentUploadProgress(
    val accountKey: String,
    val draftKey: String,
    val attachmentId: String,
    val sentBytes: Long,
    val totalBytes: Long,
)

data class AttachmentUploadEvent(
    val accountKey: String,
    val draftKey: String,
    val attachmentId: String,
    val success: Boolean,
    val draft: EditorDraft?,
    val error: String? = null,
)

/** Streams attachment uploads on the shared write coordinator and updates draft state in Room. */
class AttachmentUploadService(
    private val coordinator: MemoWriteCoordinator,
    private val drafts: EditorDraftRepository,
    private val fileStore: DraftAttachmentFiles,
) {
    private val _progress = MutableSharedFlow<AttachmentUploadProgress>(extraBufferCapacity = 64)
    val progress: SharedFlow<AttachmentUploadProgress> = _progress.asSharedFlow()
    private val _events = MutableSharedFlow<AttachmentUploadEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<AttachmentUploadEvent> = _events.asSharedFlow()

    private val stateLock = Any()
    private val activeKeys = mutableSetOf<String>()
    private val jobs = mutableMapOf<String, Job>()

    private fun key(accountKey: String, draftKey: String, attachmentId: String): String =
        "$accountKey\u0000$draftKey\u0000$attachmentId"

    fun isUploading(accountKey: String, draftKey: String, attachmentId: String): Boolean =
        synchronized(stateLock) { key(accountKey, draftKey, attachmentId) in activeKeys }

    fun cancelUpload(accountKey: String, draftKey: String, attachmentId: String) {
        val k = key(accountKey, draftKey, attachmentId)
        val job = synchronized(stateLock) { jobs.remove(k) }
        job?.cancel()
    }

    fun submitUpload(
        accountKey: String,
        draftKey: String,
        attachment: DraftAttachment,
        client: MemosApiClient,
        onEvent: ((AttachmentUploadEvent) -> Unit)? = null,
    ): Job? {
        val path = attachment.localPath
        if (path.isNullOrBlank()) return null
        val k = key(accountKey, draftKey, attachment.id)
        synchronized(stateLock) {
            if (k in activeKeys) return null
            activeKeys += k
            val uploadKey = "upload:$draftKey:${attachment.id}"
            val job = coordinator.submit(
                accountKey,
                uploadKey,
                onResult = { event ->
                    synchronized(stateLock) {
                        activeKeys -= k
                        jobs.remove(k)
                    }
                    _events.tryEmit(event)
                    onEvent?.invoke(event)
                },
                onFailure = { error ->
                    val msg = if (error is WritesDisabledException) {
                        "当前会话已结束，无法上传附件"
                    } else {
                        "上传失败，请重试"
                    }
                    val updated = runCatching {
                        drafts.updateAttachment(
                            accountKey,
                            draftKey,
                            attachment.id,
                            updatedAtMs = coordinator.now(),
                        ) { it.copy(status = DraftAttachmentStatus.FAILED, error = msg) }
                    }.getOrNull()
                    AttachmentUploadEvent(accountKey, draftKey, attachment.id, false, updated, msg)
                },
            ) {
                try {
                    runUpload(accountKey, draftKey, attachment, path, client)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    val msg = "上传失败，请重试"
                    val updated = runCatching {
                        drafts.updateAttachment(
                            accountKey,
                            draftKey,
                            attachment.id,
                            updatedAtMs = coordinator.now(),
                        ) { it.copy(status = DraftAttachmentStatus.FAILED, error = msg) }
                    }.getOrNull()
                    AttachmentUploadEvent(accountKey, draftKey, attachment.id, false, updated, msg)
                }
            }
            if (job == null) {
                activeKeys -= k
                val msg = "当前会话已结束，无法上传附件"
                val failed = AttachmentUploadEvent(
                    accountKey = accountKey,
                    draftKey = draftKey,
                    attachmentId = attachment.id,
                    success = false,
                    draft = null,
                    error = msg,
                )
                onEvent?.invoke(failed)
                return null
            }
            jobs[k] = job
            job.invokeOnCompletion {
                synchronized(stateLock) {
                    if (jobs[k] === job) {
                        jobs.remove(k)
                        activeKeys -= k
                    }
                }
            }
            return job
        }
    }

    private suspend fun MemoWriteHandle.runUpload(
        accountKey: String,
        draftKey: String,
        attachment: DraftAttachment,
        path: String,
        client: MemosApiClient,
    ): AttachmentUploadEvent {
        val file = File(path)
        if (!file.isFile || !file.canRead()) {
            val msg = "无法读取附件文件"
            val updated = drafts.updateAttachment(
                accountKey,
                draftKey,
                attachment.id,
                updatedAtMs = coordinator.now(),
            ) { it.copy(status = DraftAttachmentStatus.FAILED, error = msg) }
            return AttachmentUploadEvent(accountKey, draftKey, attachment.id, false, updated, msg)
        }
        val updatedDraftBefore = drafts.updateAttachment(
            accountKey,
            draftKey,
            attachment.id,
            updatedAtMs = coordinator.now(),
        ) { it.copy(status = DraftAttachmentStatus.UPLOADING, error = null) }
        if (updatedDraftBefore != null) {
            _progress.tryEmit(
                AttachmentUploadProgress(accountKey, draftKey, attachment.id, 0L, attachment.sizeBytes),
            )
        }
        var lastBucket = -1
        val result = try {
            client.uploadAttachmentFile(
                filename = attachment.filename,
                type = attachment.mimeType,
                file = file,
                sizeBytes = attachment.sizeBytes,
                memo = null,
                onProgress = { sent, total ->
                    val bucket = if (total <= 0L) 100 else ((sent * 100) / total).toInt() / 5
                    if (bucket != lastBucket) {
                        lastBucket = bucket
                        _progress.tryEmit(
                            AttachmentUploadProgress(accountKey, draftKey, attachment.id, sent, total),
                        )
                    }
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            MemosResult.NetworkUnavailable("无法连接到服务器")
        }
        return when (result) {
            is MemosResult.Success -> {
                val dto = result.value
                val updated = drafts.updateAttachment(
                    accountKey,
                    draftKey,
                    attachment.id,
                    updatedAtMs = coordinator.now(),
                ) {
                    it.copy(
                        status = DraftAttachmentStatus.UPLOADED,
                        attachment = dto,
                        localPath = null,
                        error = null,
                    )
                }
                fileStore.delete(path)
                _progress.tryEmit(
                    AttachmentUploadProgress(
                        accountKey,
                        draftKey,
                        attachment.id,
                        attachment.sizeBytes,
                        attachment.sizeBytes,
                    ),
                )
                AttachmentUploadEvent(accountKey, draftKey, attachment.id, true, updated)
            }
            else -> {
                val msg = uploadFailureMessage(result)
                val updated = drafts.updateAttachment(
                    accountKey,
                    draftKey,
                    attachment.id,
                    updatedAtMs = coordinator.now(),
                ) { it.copy(status = DraftAttachmentStatus.FAILED, error = msg) }
                AttachmentUploadEvent(accountKey, draftKey, attachment.id, false, updated, msg)
            }
        }
    }

    private fun uploadFailureMessage(result: MemosResult<*>): String = when (result) {
        is MemosResult.Unauthorized -> when (result.statusCode) {
            403 -> "没有权限上传附件"
            else -> "登录已失效，无法上传附件"
        }
        is MemosResult.PayloadTooLarge -> result.message
        is MemosResult.Timeout -> "上传超时，请重试"
        is MemosResult.NetworkUnavailable -> "网络不可用，上传失败"
        else -> "上传失败，请重试"
    }
}
