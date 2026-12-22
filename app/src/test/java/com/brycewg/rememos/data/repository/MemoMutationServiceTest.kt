package com.brycewg.rememos.data.repository

import com.brycewg.rememos.data.local.DraftDao
import com.brycewg.rememos.data.local.DraftEntity
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.local.MemoLocalStore
import com.brycewg.rememos.data.local.planFullSync
import com.brycewg.rememos.data.mapper.parseRfc3339ToEpochMs
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.remote.memos.MemosVisibility
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class FakeDraftDao : DraftDao {
    private val drafts = LinkedHashMap<String, DraftEntity>()
    private val version = MutableStateFlow(0)
    private fun key(accountKey: String, draftKey: String) = "$accountKey\u0000$draftKey"

    override suspend fun get(accountKey: String, draftKey: String): DraftEntity? =
        drafts[key(accountKey, draftKey)]

    override fun observe(accountKey: String, draftKey: String): Flow<DraftEntity?> =
        version.map { drafts[key(accountKey, draftKey)] }

    override suspend fun getAllForAccount(accountKey: String): List<DraftEntity> =
        drafts.values.filter { it.accountKey == accountKey }

    override suspend fun count(accountKey: String): Int =
        drafts.values.count { it.accountKey == accountKey }

    override fun observeCount(accountKey: String): Flow<Int> =
        version.map { drafts.values.count { it.accountKey == accountKey } }

    override suspend fun upsert(draft: DraftEntity) {
        drafts[key(draft.accountKey, draft.draftKey)] = draft
        version.value++
    }

    override suspend fun delete(accountKey: String, draftKey: String): Int {
        val removed = drafts.remove(key(accountKey, draftKey))
        if (removed != null) version.value++
        return if (removed != null) 1 else 0
    }

    override suspend fun deleteIfMatches(
        accountKey: String,
        draftKey: String,
        content: String,
        visibility: String,
        attachmentsJson: String,
    ): Int {
        val k = key(accountKey, draftKey)
        val current = drafts[k] ?: return 0
        if (
            current.content == content &&
            current.visibility == visibility &&
            current.attachmentsJson == attachmentsJson
        ) {
            drafts.remove(k)
            version.value++
            return 1
        }
        return 0
    }

    override suspend fun deleteAllForAccount(accountKey: String) {
        val keys = drafts.values.filter { it.accountKey == accountKey }.map { key(it.accountKey, it.draftKey) }
        keys.forEach { drafts.remove(it) }
        if (keys.isNotEmpty()) version.value++
    }

    override suspend fun deleteAll() {
        drafts.clear()
        version.value++
    }
}

private class MutationTestStore(initial: List<MemoEntity> = emptyList()) : MemoLocalStore {
    val memos = LinkedHashMap<String, MemoEntity>()
    val pending = mutableMapOf<String, MutableSet<String>>()
    private val version = MutableStateFlow(0)

    init {
        initial.forEach { memos[key(it.accountKey, it.name)] = it }
    }

    private fun key(accountKey: String, name: String) = "$accountKey\u0000$name"

    override fun observeTimeline(accountKey: String, limit: Int): Flow<List<MemoEntity>> =
        version.map { memos.values.filter { it.accountKey == accountKey && it.state != "ARCHIVED" }.take(limit) }

    override fun observeArchived(accountKey: String): Flow<List<MemoEntity>> =
        version.map { memos.values.filter { it.accountKey == accountKey && it.state == "ARCHIVED" } }

    override fun observeMemo(accountKey: String, name: String): Flow<MemoEntity?> =
        version.map { memos[key(accountKey, name)] }

    override fun observeLastSyncedAt(accountKey: String): Flow<Long?> = version.map { null }

    override suspend fun getMemo(accountKey: String, name: String): MemoEntity? =
        memos[key(accountKey, name)]

    override suspend fun getAllForAccount(accountKey: String): List<MemoEntity> =
        memos.values.filter { it.accountKey == accountKey }

    override suspend fun setOptimisticContent(
        accountKey: String,
        name: String,
        content: String,
        changedAtMs: Long,
    ): MemoEntity? {
        val current = memos[key(accountKey, name)] ?: return null
        return setOptimisticMutation(
            accountKey,
            name,
            current.copy(content = content, updateTimeEpochMs = changedAtMs),
            "UPDATE_CONTENT",
        )
    }

    override suspend fun setOptimisticMutation(
        accountKey: String,
        name: String,
        entity: MemoEntity,
        opType: String,
    ): MemoEntity? {
        val updated = entity.copy(accountKey = accountKey, syncStatus = "PENDING")
        memos[key(accountKey, name)] = updated
        pending.getOrPut(accountKey) { mutableSetOf() }.add(name)
        version.value++
        return updated
    }

    override suspend fun deleteMemoOptimistic(accountKey: String, name: String, changedAtMs: Long) {
        memos.remove(key(accountKey, name))
        pending.getOrPut(accountKey) { mutableSetOf() }.add(name)
        version.value++
    }

    override suspend fun finalizeOptimisticContent(accountKey: String, name: String, entity: MemoEntity) =
        finalizeMutation(accountKey, name, entity)

    override suspend fun finalizeMutation(accountKey: String, name: String, entity: MemoEntity?) {
        if (entity != null) {
            memos[key(accountKey, name)] = entity.copy(accountKey = accountKey, syncStatus = "SYNCED")
        } else {
            memos.remove(key(accountKey, name))
        }
        pending[accountKey]?.remove(name)
        version.value++
    }

    override suspend fun clearStaleContentOps(accountKey: String, activeNames: () -> Set<String>) {
        val active = activeNames()
        pending[accountKey]?.removeAll { it !in active }
    }

    override suspend fun applyFullSync(
        accountKey: String,
        normal: List<MemoEntity>,
        archived: List<MemoEntity>,
        syncedAtEpochMs: Long,
        protectedNames: () -> Set<String>,
    ) {
        val existing = memos.values.filter { it.accountKey == accountKey }.map { it.name }.toSet()
        val plan = planFullSync(
            existingNames = existing,
            incoming = (normal + archived).map { it.copy(accountKey = accountKey, syncStatus = "SYNCED") },
            pendingNames = pending[accountKey].orEmpty() + protectedNames(),
        )
        for (memo in plan.upserts) memos[key(accountKey, memo.name)] = memo
        for (name in plan.deleteNames) memos.remove(key(accountKey, name))
        version.value++
    }

    override suspend fun clearAllData() {
        memos.clear()
        pending.clear()
        version.value++
    }
}

class MemoMutationServiceTest {
    private val accountKey = "https://memos.example.com|users/1"
    private val name = "memos/abc"
    private val baseIso = "2026-12-22T10:00:00Z"
    private val baseMs = parseRfc3339ToEpochMs(baseIso)!!

    private fun memo(
        content: String = "base",
        updateTime: Long = baseMs,
        creator: String = "users/1",
        visibility: String = "PRIVATE",
        pinned: Boolean = false,
        state: String = "NORMAL",
        attachmentsJson: String = "[]",
    ) = MemoEntity(
        accountKey = accountKey,
        name = name,
        creator = creator,
        uid = "abc",
        state = state,
        content = content,
        visibility = visibility,
        pinned = pinned,
        tagsJson = "[]",
        attachmentsJson = attachmentsJson,
        createTimeEpochMs = baseMs,
        updateTimeEpochMs = updateTime,
        displayTimeEpochMs = baseMs,
        syncStatus = "SYNCED",
    )

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) = respond(
        content = body,
        status = status,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
    )

    private fun client(
        requests: MutableList<HttpRequestData> = mutableListOf(),
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData,
    ): MemosApiClient {
        val engine = MockEngine { request ->
            requests += request
            handler(request)
        }
        return MemosApiClient(
            serverUrl = "https://memos.example.com",
            token = "token",
            httpClient = HttpClient(engine) {
                expectSuccess = false
                followRedirects = false
                install(HttpTimeout) { requestTimeoutMillis = 5_000 }
            },
        )
    }

    private fun HttpRequestData.bodyText(): String = (body as? TextContent)?.text ?: ""

    private fun memoJson(
        content: String,
        updateTime: String = baseIso,
        visibility: String = "PRIVATE",
        pinned: Boolean = false,
        state: String = "NORMAL",
        creator: String = "users/1",
        name: String = this.name,
        attachments: String = "",
    ): String {
        val escaped = content
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        val attachmentField = if (attachments.isBlank()) "" else ""","attachments":[$attachments]"""
        return """{"name":"$name","creator":"$creator","content":"$escaped","createTime":"$baseIso","updateTime":"$updateTime","displayTime":"$baseIso","state":"$state","visibility":"$visibility","pinned":$pinned$attachmentField}"""
    }

    private suspend fun savedDraft(
        repo: EditorDraftRepository,
        content: String,
        visibility: String = "PRIVATE",
        draftKey: String = name,
        target: String? = if (draftKey == name) name else null,
        attachments: List<DraftAttachment> = emptyList(),
        baseUpdateTime: Long = baseMs,
    ): EditorDraft {
        repo.saveDraft(
            EditorDraft(
                accountKey = accountKey,
                draftKey = draftKey,
                targetMemoName = target,
                content = content,
                visibility = visibility,
                attachments = attachments,
                baseUpdateTimeEpochMs = baseUpdateTime,
                updatedAtMs = 1L,
            ),
        )
        return repo.getDraft(accountKey, draftKey)!!
    }

    @Test
    fun saveConflictUpdatesLocalLatestChoiceAndKeepsDraftUntilOverwrite() = runBlocking {
        val store = MutationTestStore(listOf(memo(content = "base")))
        val dao = FakeDraftDao()
        val drafts = EditorDraftRepository(dao)
        val submitted = savedDraft(drafts, content = "my edit")
        val requests = mutableListOf<HttpRequestData>()
        var patchCount = 0
        val client = client(requests) { request ->
            when (request.method) {
                HttpMethod.Get -> json(memoJson(content = "remote edit", updateTime = "2026-12-22T10:05:00Z"))
                HttpMethod.Patch -> {
                    patchCount++
                    assertEquals("content", request.url.parameters["updateMask"])
                    val body = Json.parseToJsonElement(request.bodyText()).jsonObject
                    assertEquals(setOf("content"), body.keys)
                    json(memoJson(content = "my edit", updateTime = "2026-12-22T10:06:00Z"))
                }
                else -> error("unexpected ${request.method}")
            }
        }
        val service = MemoMutationService(MemoWriteCoordinator(store), drafts)
        val conflict = service.saveEdit(
            accountKey = accountKey,
            name = name,
            currentUserResource = "users/1",
            content = "my edit",
            visibility = "PRIVATE",
            baseUpdateTimeEpochMs = baseMs,
            submittedDraft = submitted,
            client = client,
        )
        assertTrue(conflict is MemoMutationResult.Conflict)
        assertEquals("remote edit", (conflict as MemoMutationResult.Conflict).latest.content)
        assertEquals(listOf(HttpMethod.Get), requests.map { it.method })
        assertEquals("remote edit", store.getMemo(accountKey, name)?.content)
        assertNotNull(drafts.getDraft(accountKey, name))

        val overwritten = service.saveEdit(
            accountKey = accountKey,
            name = name,
            currentUserResource = "users/1",
            content = "my edit",
            visibility = "PRIVATE",
            baseUpdateTimeEpochMs = baseMs,
            forceOverwrite = true,
            submittedDraft = drafts.getDraft(accountKey, name),
            client = client,
        )
        assertTrue(overwritten is MemoMutationResult.Success)
        assertEquals(1, patchCount)
        assertEquals("my edit", store.getMemo(accountKey, name)?.content)
        assertNull(drafts.getDraft(accountKey, name))
    }

    @Test
    fun saveEditUsesUpdateMaskForOnlyChangedFieldsAndClearsDraftOnSuccess() = runBlocking {
        data class Case(
            val oldContent: String,
            val oldVisibility: String,
            val newContent: String,
            val newVisibility: String,
            val expectMask: String?,
        )
        val cases = listOf(
            Case("old", "PRIVATE", "new", "PRIVATE", "content"),
            Case("same", "PRIVATE", "same", "PUBLIC", "visibility"),
            Case("old", "PRIVATE", "new", "PUBLIC", "content,visibility"),
            Case("same", "PRIVATE", "same", "PRIVATE", null),
        )
        for (case in cases) {
            val store = MutationTestStore(
                listOf(memo(content = case.oldContent, visibility = case.oldVisibility)),
            )
            val drafts = EditorDraftRepository(FakeDraftDao())
            val submitted = savedDraft(
                drafts,
                content = case.newContent,
                visibility = case.newVisibility,
            )
            val requests = mutableListOf<HttpRequestData>()
            val client = client(requests) { request ->
                when (request.method) {
                    HttpMethod.Get -> json(
                        memoJson(content = case.oldContent, visibility = case.oldVisibility),
                    )
                    HttpMethod.Patch -> {
                        assertEquals(case.expectMask, request.url.parameters["updateMask"])
                        val body = Json.parseToJsonElement(request.bodyText()).jsonObject
                        val expectedKeys = case.expectMask?.split(",")?.toSet() ?: emptySet()
                        assertEquals(expectedKeys, body.keys)
                        json(
                            memoJson(
                                content = case.newContent,
                                visibility = case.newVisibility,
                                updateTime = "2026-12-22T10:01:00Z",
                            ),
                        )
                    }
                    else -> error("unexpected ${request.method}")
                }
            }
            val service = MemoMutationService(MemoWriteCoordinator(store), drafts)
            val result = service.saveEdit(
                accountKey = accountKey,
                name = name,
                currentUserResource = "users/1",
                content = case.newContent,
                visibility = case.newVisibility,
                baseUpdateTimeEpochMs = baseMs,
                submittedDraft = submitted,
                client = client,
            )
            assertTrue(result is MemoMutationResult.Success)
            assertNull(drafts.getDraft(accountKey, name))
            if (case.expectMask == null) {
                assertEquals(listOf(HttpMethod.Get), requests.map { it.method })
            } else {
                assertEquals(listOf(HttpMethod.Get, HttpMethod.Patch), requests.map { it.method })
            }
        }
    }

    @Test
    fun saveEditPreservesExistingAndNewlyUploadedAttachments() = runBlocking {
        val existingAttachment = """{"name":"attachments/old","filename":"old.png","type":"image/png","size":"10"}"""
        val existingJson = "[$existingAttachment]"
        val store = MutationTestStore(
            listOf(memo(content = "old", attachmentsJson = existingJson)),
        )
        val drafts = EditorDraftRepository(FakeDraftDao())
        val uploaded = DraftAttachment(
            id = "new-file",
            filename = "new.txt",
            mimeType = "text/plain",
            sizeBytes = 5,
            localPath = null,
            attachment = com.brycewg.rememos.data.remote.memos.AttachmentDto(
                name = "attachments/new",
                filename = "new.txt",
                type = "text/plain",
                size = "5",
            ),
            status = DraftAttachmentStatus.UPLOADED,
        )
        val submitted = savedDraft(
            drafts,
            content = "old",
            visibility = "PUBLIC",
            attachments = listOf(uploaded),
        )
        val client = client { request ->
            when (request.method) {
                HttpMethod.Get -> json(memoJson(content = "old", attachments = existingAttachment))
                HttpMethod.Patch -> json(memoJson(content = "old", visibility = "PUBLIC"))
                else -> error("unexpected ${request.method}")
            }
        }
        val service = MemoMutationService(MemoWriteCoordinator(store), drafts)
        val result = service.saveEdit(
            accountKey = accountKey,
            name = name,
            currentUserResource = "users/1",
            content = "old",
            visibility = "PUBLIC",
            baseUpdateTimeEpochMs = baseMs,
            submittedDraft = submitted,
            client = client,
        )
        assertTrue(result is MemoMutationResult.Success)
        val saved = store.getMemo(accountKey, name)!!
        val names = decodeAttachments(saved.attachmentsJson).map { it.name }.toSet()
        assertEquals(setOf("attachments/old", "attachments/new"), names)
    }

    @Test
    fun saveEditRejectsNonOwnerWithoutNetworkCall() = runBlocking {
        val store = MutationTestStore(listOf(memo(creator = "users/2")))
        val requests = mutableListOf<HttpRequestData>()
        val service = MemoMutationService(MemoWriteCoordinator(store))
        val result = service.saveEdit(
            accountKey = accountKey,
            name = name,
            currentUserResource = "users/1",
            content = "edited",
            visibility = "PRIVATE",
            baseUpdateTimeEpochMs = baseMs,
            client = client(requests) { error("no request expected") },
        )
        assertTrue(result is MemoMutationResult.Failure)
        assertEquals("没有权限修改这条笔记", (result as MemoMutationResult.Failure).message)
        assertTrue(requests.isEmpty())
        assertEquals("base", store.getMemo(accountKey, name)?.content)
    }

    @Test
    fun createTimeoutKeepsDraftAndDoesNotRetryPost() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val submitted = savedDraft(
            drafts,
            content = "new note",
            draftKey = NEW_DRAFT_KEY,
            target = null,
        )
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { request ->
            assertEquals(HttpMethod.Post, request.method)
            throw IOException("connection reset")
        }
        val service = MemoMutationService(MemoWriteCoordinator(store), drafts)
        val result = service.create(
            accountKey = accountKey,
            content = "new note",
            visibility = "PRIVATE",
            attachments = emptyList(),
            submittedDraft = submitted,
            client = client,
        )
        assertTrue(result is MemoMutationResult.Unknown)
        assertEquals("结果未知，请先刷新确认，避免重复新建", (result as MemoMutationResult.Unknown).message)
        assertEquals(listOf(HttpMethod.Post), requests.map { it.method })
        assertTrue(store.memos.isEmpty())
        assertNotNull(drafts.getDraft(accountKey, NEW_DRAFT_KEY))
    }

    @Test
    fun createSuccessInsertsMemoAndClearsDraft() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val submitted = savedDraft(
            drafts,
            content = "new note",
            draftKey = NEW_DRAFT_KEY,
            target = null,
        )
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { request ->
            when (request.method) {
                HttpMethod.Post -> {
                    val body = Json.parseToJsonElement(request.bodyText()).jsonObject
                    assertEquals("new note", body["content"]?.jsonPrimitive?.content)
                    assertEquals("PRIVATE", body["visibility"]?.jsonPrimitive?.content)
                    json(
                        memoJson(
                            content = "new note",
                            name = "memos/created",
                            updateTime = "2026-12-22T10:01:00Z",
                        ),
                    )
                }
                else -> error("unexpected ${request.method}")
            }
        }
        val service = MemoMutationService(MemoWriteCoordinator(store), drafts)
        val result = service.create(
            accountKey = accountKey,
            content = "new note",
            visibility = "PRIVATE",
            attachments = emptyList(),
            submittedDraft = submitted,
            client = client,
        )
        assertTrue(result is MemoMutationResult.Success)
        assertTrue((result as MemoMutationResult.Success).created)
        assertEquals("new note", store.getMemo(accountKey, "memos/created")?.content)
        assertEquals("SYNCED", store.getMemo(accountKey, "memos/created")?.syncStatus)
        assertNull(drafts.getDraft(accountKey, NEW_DRAFT_KEY))
    }

    @Test
    fun metadataOperationsRejectNonOwnerAndRollbackOnFailure() = runBlocking {
        val nonOwnerStore = MutationTestStore(listOf(memo(creator = "users/2")))
        val noRequests = mutableListOf<HttpRequestData>()
        val service = MemoMutationService(MemoWriteCoordinator(nonOwnerStore))
        val forbidden = service.setPinned(
            accountKey = accountKey,
            name = name,
            pinned = true,
            currentUserResource = "users/1",
            client = client(noRequests) { error("no request expected") },
        )
        assertTrue(forbidden is MemoMutationResult.Failure)
        assertTrue(noRequests.isEmpty())
        assertFalse(nonOwnerStore.getMemo(accountKey, name)!!.pinned)

        val store = MutationTestStore(listOf(memo()))
        val requests = mutableListOf<HttpRequestData>()
        val failing = client(requests) { request ->
            when (request.method) {
                HttpMethod.Patch -> json("""{"message":"boom"}""", HttpStatusCode.InternalServerError)
                else -> error("unexpected ${request.method}")
            }
        }
        val failed = MemoMutationService(MemoWriteCoordinator(store)).setPinned(
            accountKey = accountKey,
            name = name,
            pinned = true,
            currentUserResource = "users/1",
            client = failing,
        )
        assertTrue(failed is MemoMutationResult.Failure)
        assertEquals(listOf(HttpMethod.Patch), requests.map { it.method })
        assertEquals("pinned", requests.single().url.parameters["updateMask"])
        assertFalse(store.getMemo(accountKey, name)!!.pinned)
        assertEquals("SYNCED", store.getMemo(accountKey, name)!!.syncStatus)
        assertTrue(store.pending[accountKey].orEmpty().isEmpty())
    }

    @Test
    fun pinVisibilityArchiveAndDeleteUpdateMaskAndLocalRow() = runBlocking {
        val requests = mutableListOf<HttpRequestData>()
        val store = MutationTestStore(listOf(memo()))
        var serverMemo = memo()
        val client = client(requests) { request ->
            when (request.method) {
                HttpMethod.Patch -> {
                    val body = Json.parseToJsonElement(request.bodyText()).jsonObject
                    when (request.url.parameters["updateMask"]) {
                        "pinned" -> serverMemo = serverMemo.copy(pinned = true)
                        "visibility" -> serverMemo = serverMemo.copy(visibility = "PUBLIC")
                        "state" -> serverMemo = serverMemo.copy(state = "ARCHIVED")
                        else -> error("unexpected mask")
                    }
                    json(
                        memoJson(
                            content = serverMemo.content,
                            visibility = serverMemo.visibility,
                            pinned = serverMemo.pinned,
                            state = serverMemo.state,
                            updateTime = "2026-12-22T10:01:00Z",
                        ),
                    )
                }
                HttpMethod.Delete -> respond("{}", HttpStatusCode.OK)
                else -> error("unexpected ${request.method}")
            }
        }
        val service = MemoMutationService(MemoWriteCoordinator(store))
        assertTrue(service.setPinned(accountKey, name, true, "users/1", client) is MemoMutationResult.Success)
        assertTrue(store.getMemo(accountKey, name)!!.pinned)
        assertTrue(service.setVisibility(accountKey, name, "PUBLIC", "users/1", client) is MemoMutationResult.Success)
        assertEquals("PUBLIC", store.getMemo(accountKey, name)!!.visibility)
        assertTrue(service.setArchived(accountKey, name, true, "users/1", client) is MemoMutationResult.Success)
        assertEquals("ARCHIVED", store.getMemo(accountKey, name)!!.state)
        assertEquals(
            listOf("pinned", "visibility", "state"),
            requests.filter { it.method == HttpMethod.Patch }.map { it.url.parameters["updateMask"] },
        )
        assertTrue(service.deleteMemo(accountKey, name, "users/1", client) is MemoMutationResult.Success)
        assertNull(store.getMemo(accountKey, name))
        assertTrue(store.pending[accountKey].orEmpty().isEmpty())
    }

    @Test
    fun deleteTimeoutConfirmsWithGetWithoutRetryingDelete() = runBlocking {
        for (stillExists in listOf(true, false)) {
            val store = MutationTestStore(listOf(memo()))
            val requests = mutableListOf<HttpRequestData>()
            val client = client(requests) { request ->
                when (request.method) {
                    HttpMethod.Delete -> throw IOException("connection reset")
                    HttpMethod.Get -> if (stillExists) {
                        json(memoJson(content = "base"))
                    } else {
                        json("""{"message":"not found"}""", HttpStatusCode.NotFound)
                    }
                    else -> error("unexpected ${request.method}")
                }
            }
            val service = MemoMutationService(MemoWriteCoordinator(store))
            val result = service.deleteMemo(accountKey, name, "users/1", client)
            if (stillExists) {
                assertTrue(result is MemoMutationResult.Failure)
                assertEquals("base", store.getMemo(accountKey, name)?.content)
            } else {
                assertTrue(result is MemoMutationResult.Success)
                assertNull(store.getMemo(accountKey, name))
            }
            assertEquals(listOf(HttpMethod.Delete, HttpMethod.Get), requests.map { it.method })
            assertTrue(store.pending[accountKey].orEmpty().isEmpty())
        }
    }

    @Test
    fun optimisticWriteIsProtectedFromStaleFullSyncWhilePatchIsInFlight() = runBlocking {
        val store = MutationTestStore(listOf(memo(content = "base")))
        val coordinator = MemoWriteCoordinator(store)
        val tracker = coordinator.mutationTracker
        val patchStarted = CompletableDeferred<Unit>()
        val releasePatch = CompletableDeferred<Unit>()
        val client = client { request ->
            when (request.method) {
                HttpMethod.Patch -> {
                    assertEquals("pinned", request.url.parameters["updateMask"])
                    patchStarted.complete(Unit)
                    releasePatch.await()
                    json(memoJson(content = "base", pinned = true, updateTime = "2026-12-22T10:01:00Z"))
                }
                else -> error("unexpected ${request.method}")
            }
        }
        val snapshot = tracker.snapshot()
        val service = MemoMutationService(coordinator)
        val pendingResult = async {
            service.setPinned(accountKey, name, true, "users/1", client)
        }
        withTimeout(2_000) { patchStarted.await() }
        // Full sync started before the write applies an old snapshot while the PATCH is in flight.
        store.applyFullSync(
            accountKey = accountKey,
            normal = listOf(memo(content = "base", pinned = false)),
            archived = emptyList(),
            syncedAtEpochMs = 99L,
            protectedNames = { tracker.changedSince(snapshot)[accountKey].orEmpty() },
        )
        assertTrue(store.getMemo(accountKey, name)!!.pinned)
        releasePatch.complete(Unit)
        val result = pendingResult.await()
        assertTrue(result is MemoMutationResult.Success)
        assertTrue(store.getMemo(accountKey, name)!!.pinned)
        assertTrue(store.pending[accountKey].orEmpty().isEmpty())
    }

    @Test
    fun draftsAreIsolatedPerAccountAndAttachmentsSurviveContentUpdates() = runBlocking {
        val dao = FakeDraftDao()
        val repo = EditorDraftRepository(dao)
        val accountA = "https://a.example.com|users/1"
        val accountB = "https://b.example.com|users/2"
        repo.saveDraft(
            EditorDraft(accountA, NEW_DRAFT_KEY, null, "draft A", MemosVisibility.PRIVATE),
        )
        repo.saveDraft(
            EditorDraft(accountB, NEW_DRAFT_KEY, null, "draft B", MemosVisibility.PROTECTED),
        )
        assertEquals("draft A", repo.getDraft(accountA, NEW_DRAFT_KEY)?.content)
        assertEquals("draft B", repo.getDraft(accountB, NEW_DRAFT_KEY)?.content)
        assertEquals(1, repo.count(accountA))
        assertEquals(1, repo.count(accountB))

        val attachment = DraftAttachment(
            id = "a1",
            filename = "a.png",
            mimeType = "image/png",
            sizeBytes = 3,
            localPath = "/tmp/private",
            status = DraftAttachmentStatus.UPLOADED,
            attachment = com.brycewg.rememos.data.remote.memos.AttachmentDto(name = "attachments/1"),
        )
        val withAttachment = repo.addAttachment(
            accountKey = accountA,
            draftKey = NEW_DRAFT_KEY,
            targetMemoName = null,
            fallback = null,
            attachment = attachment,
            updatedAtMs = 2L,
        )
        assertEquals(1, withAttachment.attachments.size)
        val updated = repo.updateContent(
            accountKey = accountA,
            draftKey = NEW_DRAFT_KEY,
            targetMemoName = null,
            fallback = null,
            content = "draft A2",
            visibility = MemosVisibility.PUBLIC,
            baseUpdateTimeEpochMs = 0L,
            updatedAtMs = 3L,
        )
        assertEquals("draft A2", updated.content)
        assertEquals(1, updated.attachments.size)
        assertEquals("attachments/1", updated.attachments.single().attachment?.name)

        repo.deleteAllForAccount(accountA)
        assertNull(repo.getDraft(accountA, NEW_DRAFT_KEY))
        assertEquals("draft B", repo.getDraft(accountB, NEW_DRAFT_KEY)?.content)
    }

    @Test
    fun submittedMetadataAndDeleteCompleteThroughCoordinatorWithoutRelocking() = runBlocking {
        val store = MutationTestStore(listOf(memo()))
        var serverMemo = memo()
        val client = client(mutableListOf()) { request ->
            when (request.method) {
                HttpMethod.Patch -> {
                    serverMemo = when (request.url.parameters["updateMask"]) {
                        "pinned" -> serverMemo.copy(pinned = true)
                        "visibility" -> serverMemo.copy(visibility = "PUBLIC")
                        "state" -> serverMemo.copy(state = "ARCHIVED")
                        else -> error("unexpected mask")
                    }
                    json(
                        memoJson(
                            content = serverMemo.content,
                            visibility = serverMemo.visibility,
                            pinned = serverMemo.pinned,
                            state = serverMemo.state,
                            updateTime = "2026-12-22T10:01:00Z",
                        ),
                    )
                }
                HttpMethod.Delete -> respond("{}", HttpStatusCode.OK)
                else -> error("unexpected ${request.method}")
            }
        }
        val service = MemoMutationService(MemoWriteCoordinator(store))
        suspend fun awaitSubmit(submit: ((MemoMutationResult) -> Unit) -> kotlinx.coroutines.Job?): MemoMutationResult {
            val done = CompletableDeferred<MemoMutationResult>()
            submit { done.complete(it) }
            return withTimeout(5_000) { done.await() }
        }
        assertTrue(awaitSubmit { service.submitSetPinned(accountKey, name, true, "users/1", client, it) } is MemoMutationResult.Success)
        assertTrue(awaitSubmit { service.submitSetVisibility(accountKey, name, "PUBLIC", "users/1", client, it) } is MemoMutationResult.Success)
        assertTrue(awaitSubmit { service.submitSetArchived(accountKey, name, true, "users/1", client, it) } is MemoMutationResult.Success)
        assertTrue(store.getMemo(accountKey, name)!!.state == "ARCHIVED")
        assertTrue(awaitSubmit { service.submitDelete(accountKey, name, "users/1", client, it) } is MemoMutationResult.Success)
        assertNull(store.getMemo(accountKey, name))
    }
}
