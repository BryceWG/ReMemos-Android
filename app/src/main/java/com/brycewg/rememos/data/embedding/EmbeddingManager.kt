package com.brycewg.rememos.data.embedding

import com.brycewg.rememos.data.ai.AiClient
import com.brycewg.rememos.data.ai.AiConfigRepository
import com.brycewg.rememos.data.ai.AiException
import com.brycewg.rememos.data.local.MemoEmbeddingEntity
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.prefs.AppPreferences
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosResult
import com.brycewg.rememos.data.remote.memos.attachmentUrl
import com.brycewg.rememos.data.remote.memos.memosJson
import com.brycewg.rememos.data.repository.decodeAttachments
import com.brycewg.rememos.domain.model.AiConfig
import com.brycewg.rememos.domain.model.extractTags
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.util.Locale

data class EmbeddingUiState(
    val busy: Boolean = false,
    val progress: String = "",
    val stats: VectorStats = VectorStats(),
    val lastError: String? = null,
    val lastMessage: String? = null,
)

data class SemanticSearchHit(
    val memoName: String,
    val score: Double,
)

data class SemanticSearchResult(
    val hits: List<SemanticSearchHit> = emptyList(),
    val error: String? = null,
)

sealed interface EmbeddingStart {
    data object Started : EmbeddingStart
    data object NotConfigured : EmbeddingStart
    data object Busy : EmbeddingStart
    data object InactiveAccount : EmbeddingStart
}

/**
 * Application-level incremental embedding manager.
 *
 * Design choice: embedding work runs in an application-scoped coroutine (single in-flight job,
 * batches of 12) instead of WorkManager. This keeps AI credentials decrypted only in memory,
 * stops immediately on logout/account switch, and stops on 401/429 without retry loops. Changes
 * missed while the process was dead are picked up on the next launch/sync.
 */
class EmbeddingManager(
    private val localStore: MemoLocalStore,
    private val store: EmbeddingStore,
    private val preferences: AppPreferences,
    private val aiConfigRepository: AiConfigRepository,
    private val clientProvider: () -> MemosApiClient?,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val aiClientFactory: (String, String) -> AiClient = { baseUrl, key ->
        AiClient(baseUrl, key)
    },
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val lock = Any()
    private var job: Job? = null
    private var generation = 0L
    private var activeAccountKey: String? = null
    private val pendingAutoKeys = LinkedHashSet<String>()

    private val _state = MutableStateFlow(EmbeddingUiState())
    val state: StateFlow<EmbeddingUiState> = _state.asStateFlow()

    fun attachAccount(accountKey: String) {
        synchronized(lock) {
            activeAccountKey = accountKey
            pendingAutoKeys.clear()
        }
        _state.value = EmbeddingUiState()
        scope.launch {
            val stats = runCatching { statsFor(accountKey) }.getOrDefault(VectorStats())
            if (isActiveAccount(accountKey)) {
                _state.update { it.copy(stats = stats) }
            }
        }
    }

    suspend fun cancelAndJoin() {
        val target: Job?
        synchronized(lock) {
            generation++
            pendingAutoKeys.clear()
            activeAccountKey = null
            target = job
            job = null
        }
        target?.cancel()
        target?.join()
        _state.value = EmbeddingUiState()
    }

    fun cancelCurrent() {
        val target: Job?
        synchronized(lock) {
            generation++
            pendingAutoKeys.clear()
            target = job
            job = null
        }
        target?.cancel()
        _state.update { it.copy(busy = false, progress = "已取消") }
    }

    suspend fun countEmbeddable(accountKey: String): Int =
        localStore.getAllForAccount(accountKey)
            .count { !it.state.equals("ARCHIVED", ignoreCase = true) }

    suspend fun refreshStats(accountKey: String) {
        val stats = runCatching { statsFor(accountKey) }.getOrDefault(VectorStats())
        if (isActiveAccount(accountKey)) _state.update { it.copy(stats = stats) }
    }

    fun scheduleAuto(accountKey: String) {
        if (!aiConfigRepository.current().embedConfigured) return
        val shouldStart = synchronized(lock) {
            if (activeAccountKey != accountKey) return
            if (job?.isActive == true) {
                pendingAutoKeys += accountKey
                false
            } else {
                true
            }
        }
        if (shouldStart) {
            startEmbedding(accountKey, forceAll = false, auto = true)
        }
    }

    fun startIncremental(accountKey: String, forceAll: Boolean = false, auto: Boolean = false): EmbeddingStart {
        val config = aiConfigRepository.current()
        if (!config.embedConfigured) {
            if (!auto) {
                _state.update {
                    it.copy(lastError = "请先在「AI 助手」配置 Embedding 模型")
                }
            }
            return EmbeddingStart.NotConfigured
        }
        return startEmbedding(accountKey, forceAll, auto)
    }

    fun clear(accountKey: String): Boolean {
        val myJob: Job
        val myGen: Long
        synchronized(lock) {
            if (activeAccountKey != accountKey) return false
            if (job?.isActive == true) return false
            myGen = ++generation
            pendingAutoKeys.clear()
            _state.update {
                it.copy(busy = true, progress = "正在清空向量库...", lastError = null, lastMessage = null)
            }
            myJob = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    store.deleteAllForAccount(accountKey)
                    if (isCurrent(accountKey, myGen)) {
                        _state.update {
                            it.copy(
                                busy = false,
                                progress = "向量库已清空",
                                stats = VectorStats(),
                                lastMessage = "已清除本地向量库",
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (isCurrent(accountKey, myGen)) {
                        _state.update {
                            it.copy(busy = false, lastError = "清除向量库失败")
                        }
                    }
                } finally {
                    finishJob(currentCoroutineContext()[Job], accountKey = accountKey)
                }
            }
            job = myJob
        }
        myJob.start()
        return true
    }

    private fun startEmbedding(accountKey: String, forceAll: Boolean, auto: Boolean): EmbeddingStart {
        val myJob: Job
        val myGen: Long
        synchronized(lock) {
            if (activeAccountKey != accountKey) return EmbeddingStart.InactiveAccount
            if (job?.isActive == true) {
                if (auto) pendingAutoKeys += accountKey
                return EmbeddingStart.Busy
            }
            myGen = ++generation
            _state.update {
                it.copy(
                    busy = true,
                    progress = if (forceAll) "准备重新嵌入全部笔记..." else "准备整理待嵌入笔记...",
                    lastError = null,
                    lastMessage = null,
                )
            }
            myJob = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    runEmbedding(accountKey, forceAll, auto, myGen)
                } catch (e: CancellationException) {
                    if (isCurrent(accountKey, myGen)) {
                        _state.update { it.copy(busy = false, progress = "已取消") }
                    }
                    throw e
                } catch (_: Exception) {
                    if (isCurrent(accountKey, myGen)) {
                        _state.update { it.copy(busy = false, lastError = "嵌入失败，请重试") }
                    }
                } finally {
                    finishJob(currentCoroutineContext()[Job], accountKey = accountKey)
                }
            }
            job = myJob
        }
        myJob.start()
        return EmbeddingStart.Started
    }

    private fun finishJob(finished: Job?, @Suppress("UNUSED_PARAMETER") accountKey: String) {
        var nextKey: String? = null
        synchronized(lock) {
            if (job === finished) job = null
            if (job == null && pendingAutoKeys.isNotEmpty()) {
                nextKey = pendingAutoKeys.first()
                pendingAutoKeys.remove(nextKey)
            }
        }
        val pendingKey = nextKey ?: return
        if (isActiveAccount(pendingKey) && aiConfigRepository.current().embedConfigured) {
            startEmbedding(pendingKey, forceAll = false, auto = true)
        }
    }

    private suspend fun runEmbedding(
        accountKey: String,
        forceAll: Boolean,
        auto: Boolean,
        myGen: Long,
    ) {
        val config = aiConfigRepository.current()
        val embeddingModel = config.effectiveEmbeddingModel()
        if (!config.embedConfigured) return
        val allMemos = localStore.getAllForAccount(accountKey)
            .filterNot { it.state.equals("ARCHIVED", ignoreCase = true) }
        if (allMemos.isEmpty()) {
            if (!auto) {
                _state.update {
                    it.copy(
                        busy = false,
                        progress = "",
                        lastMessage = "当前没有可嵌入的本地笔记",
                        stats = statsFor(accountKey),
                    )
                }
            }
            return
        }
        try {
            store.deleteOrphans(accountKey)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }

        val visionClient: AiClient? = if (config.embedImages && config.chatConfigured) {
            createClient(config.chat.baseUrl, config.chat.apiKey)
        } else {
            null
        }
        val embedClient: AiClient? = createClient(config.effectiveEmbedBaseUrl, config.effectiveEmbedApiKey)
        if (embedClient == null) {
            visionClient?.close()
            if (isCurrent(accountKey, myGen)) {
                _state.update { it.copy(busy = false, lastError = "Embedding 服务地址无效") }
            }
            return
        }
        try {
            data class PendingItem(val memoName: String, val text: String, val hash: String)
            val pending = mutableListOf<PendingItem>()
            for ((index, memo) in allMemos.withIndex()) {
                if (!isCurrent(accountKey, myGen)) return
                if (index % 10 == 0) {
                    _state.update {
                        it.copy(progress = "正在整理文本 ${index + 1} / ${allMemos.size}...")
                    }
                }
                val text = buildMemoEmbeddingText(
                    accountKey = accountKey,
                    memo = memo,
                    config = config,
                    visionClient = visionClient,
                )
                if (text.isEmpty()) continue
                val hash = hashText(text)
                if (!forceAll) {
                    val existing = store.get(accountKey, memo.name)
                    if (existing != null &&
                        existing.contentHash == hash &&
                        existing.model == embeddingModel &&
                        existing.embedImages == config.embedImages &&
                        existing.vector.isNotEmpty()
                    ) {
                        continue
                    }
                }
                pending += PendingItem(memo.name, text, hash)
            }
            if (pending.isEmpty()) {
                val stats = statsFor(accountKey)
                if (isCurrent(accountKey, myGen)) {
                    _state.update {
                        it.copy(
                            busy = false,
                            progress = "所有笔记已是最新向量索引",
                            stats = stats,
                            lastMessage = if (auto) null else "向量库已是最新，无需重复嵌入",
                        )
                    }
                }
                return
            }

            var embeddedCount = 0
            for (start in pending.indices step BATCH_SIZE) {
                if (!isCurrent(accountKey, myGen)) return
                val end = minOf(start + BATCH_SIZE, pending.size)
                val batch = pending.subList(start, end)
                _state.update {
                    it.copy(progress = "正在请求 Embedding (${start + 1}-$end / ${pending.size})...")
                }
                val vectors = try {
                    embedClient.embed(embeddingModel, batch.map { it.text })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AiException) {
                    val message = embeddingErrorMessage(e)
                    if (isCurrent(accountKey, myGen)) {
                        _state.update {
                            it.copy(
                                busy = false,
                                progress = "嵌入已停止",
                                lastError = message,
                                stats = runCatching { statsFor(accountKey) }.getOrDefault(it.stats),
                            )
                        }
                    }
                    return
                } catch (_: Exception) {
                    if (isCurrent(accountKey, myGen)) {
                        _state.update {
                            it.copy(
                                busy = false,
                                progress = "嵌入已停止",
                                lastError = "向量嵌入失败，已停止",
                            )
                        }
                    }
                    return
                }
                if (vectors.size != batch.size) {
                    if (isCurrent(accountKey, myGen)) {
                        _state.update { it.copy(busy = false, lastError = "Embedding 返回数量不匹配") }
                    }
                    return
                }
                val dimension = vectors.firstOrNull()?.size ?: 0
                if (dimension <= 0 || vectors.any { it.size != dimension }) {
                    if (isCurrent(accountKey, myGen)) {
                        _state.update { it.copy(busy = false, lastError = "Embedding 返回向量维度不一致") }
                    }
                    return
                }
                val now = nowMs()
                for (i in batch.indices) {
                    if (!isCurrent(accountKey, myGen)) return
                    val item = batch[i]
                    store.upsert(
                        MemoEmbeddingEntity(
                            accountKey = accountKey,
                            memoName = item.memoName,
                            contentHash = item.hash,
                            model = embeddingModel,
                            dimension = dimension,
                            embedImages = config.embedImages,
                            vector = encodeVector(vectors[i].toFloatArray()),
                            updatedAtMs = now,
                        ),
                    )
                    embeddedCount++
                }
            }
            store.deleteOrphans(accountKey)
            val stats = statsFor(accountKey)
            if (isCurrent(accountKey, myGen)) {
                _state.update {
                    it.copy(
                        busy = false,
                        progress = "嵌入完成 · 共 ${stats.count} 条（${stats.dimension} 维）",
                        stats = stats,
                        lastMessage = if (auto) {
                            if (embeddedCount > 0) "已自动嵌入 $embeddedCount 条新增/更新笔记" else null
                        } else {
                            "已完成 $embeddedCount 条笔记向量嵌入（${stats.dimension} 维）"
                        },
                    )
                }
            }
        } finally {
            visionClient?.close()
            embedClient.close()
        }
    }

    private fun embeddingErrorMessage(error: AiException): String = when (error.statusCode) {
        401 -> "Embedding 服务鉴权失败（401），已停止"
        429 -> "Embedding 请求过于频繁（429），已停止"
        else -> "向量嵌入失败: ${error.message.orEmpty()}"
    }

    private fun createClient(baseUrl: String, apiKey: String): AiClient? {
        val base = baseUrl.trim().trimEnd('/')
        if (base.isEmpty()) return null
        return try {
            aiClientFactory(base, apiKey.trim())
        } catch (_: Exception) {
            null
        }
    }

    internal suspend fun buildMemoEmbeddingText(
        @Suppress("UNUSED_PARAMETER") accountKey: String,
        memo: MemoEntity,
        config: AiConfig,
        visionClient: AiClient?,
    ): String {
        val sb = StringBuilder()
        sb.append(memo.content.trim())
        val explicitTags = try {
            memosJson.decodeFromString(ListSerializer(String.serializer()), memo.tagsJson)
        } catch (_: Exception) {
            emptyList()
        }
        val tags = extractTags(explicitTags, memo.content)
        if (tags.isNotEmpty()) {
            sb.append("\nTags: ")
            sb.append(tags.joinToString(", "))
        }
        if (config.embedImages) {
            val attachments = decodeAttachments(memo.attachmentsJson).filter { it.isImage }
            if (attachments.isNotEmpty()) {
                val notes = mutableListOf<String>()
                val memosClient = clientProvider()
                for (attachment in attachments) {
                    var description = ""
                    if (config.chatConfigured && memosClient != null && visionClient != null) {
                        val url = memosClient.attachmentUrl(attachment)
                        if (url.isNotBlank()) {
                            val bytes = try {
                                when (val downloaded = memosClient.downloadBytes(url)) {
                                    is MemosResult.Success -> downloaded.value
                                    else -> null
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                            if (bytes != null && bytes.isNotEmpty() && bytes.size <= MAX_IMAGE_CAPTION_BYTES) {
                                try {
                                    val caption = visionClient.describeImageForEmbedding(
                                        config.chat.model,
                                        attachment.type,
                                        bytes,
                                    ).trim()
                                    if (caption.isNotEmpty()) description = caption
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    // Fall back to filename metadata.
                                }
                            }
                        }
                    }
                    if (description.isNotEmpty()) {
                        notes += "[图片 ${attachment.filename}: $description]"
                    } else if (attachment.filename.isNotBlank()) {
                        notes += "[图片: ${attachment.filename}]"
                    }
                }
                if (notes.isNotEmpty()) {
                    sb.append("\n")
                    sb.append(notes.joinToString("\n"))
                }
            }
        }
        return sb.toString().trim()
    }

    private suspend fun statsFor(accountKey: String): VectorStats {
        val all = store.getAllForAccount(accountKey)
        if (all.isEmpty()) return VectorStats()
        val latest = all.maxByOrNull { it.updatedAtMs } ?: all.first()
        return VectorStats(count = all.size, dimension = latest.dimension, model = latest.model)
    }

    suspend fun search(accountKey: String, rawQuery: String): SemanticSearchResult {
        val query = rawQuery.trim()
        if (query.isEmpty()) return SemanticSearchResult()
        val config = aiConfigRepository.current()
        if (!config.embedConfigured) {
            return SemanticSearchResult(error = "请先在「设置 → AI 助手」配置 Embedding 模型")
        }
        val count = try {
            store.countForAccount(accountKey)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            0
        }
        if (count <= 0) {
            return SemanticSearchResult(error = "本地向量库为空，请先在设置中执行「增量嵌入」生成向量索引")
        }
        val model = config.effectiveEmbeddingModel()
        val client = createClient(config.effectiveEmbedBaseUrl, config.effectiveEmbedApiKey)
            ?: return SemanticSearchResult(error = "Embedding 服务地址无效")
        val vector = try {
            val vectors = client.embed(model, listOf(query))
            vectors.firstOrNull()?.toFloatArray()
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiException) {
            return SemanticSearchResult(error = "语义搜索失败: ${e.message.orEmpty()}")
        } catch (_: Exception) {
            return SemanticSearchResult(error = "语义搜索失败")
        } finally {
            client.close()
        }
        if (vector == null) return SemanticSearchResult(error = "语义搜索失败：未返回有效向量")
        val entries = try {
            store.getForAccountModelDimension(accountKey, model, vector.size)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        if (entries.isEmpty()) {
            return SemanticSearchResult(
                error = "未找到同维度匹配结果（如刚切换了 Embedding 模型，请重新嵌入全部笔记）",
            )
        }
        val hits = withContext(Dispatchers.Default) {
            rankVectors(entries, vector, TOP_K)
        }
        val existing = mutableListOf<SemanticSearchHit>()
        for (hit in hits) {
            val memo = localStore.getMemo(accountKey, hit.memoName) ?: continue
            if (memo.state.equals("ARCHIVED", ignoreCase = true)) continue
            existing += SemanticSearchHit(hit.memoName, hit.score)
            if (existing.size >= TOP_K) break
        }
        if (existing.isEmpty()) {
            return SemanticSearchResult(
                error = "未找到同维度匹配结果（如刚切换了 Embedding 模型，请重新嵌入全部笔记）",
            )
        }
        return SemanticSearchResult(hits = existing)
    }

    private fun isCurrent(accountKey: String, myGen: Long): Boolean =
        synchronized(lock) { generation == myGen && activeAccountKey == accountKey }

    private fun isActiveAccount(accountKey: String): Boolean =
        synchronized(lock) { activeAccountKey == accountKey }

    companion object {
        const val BATCH_SIZE = 12
        const val TOP_K = 15
        private const val MAX_IMAGE_CAPTION_BYTES = 6 * 1024 * 1024
    }
}
