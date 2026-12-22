package com.brycewg.rememos.ui.editor

import android.net.Uri
import com.brycewg.rememos.data.ai.AiClient
import com.brycewg.rememos.data.attachments.DraftAttachmentFiles
import com.brycewg.rememos.data.attachments.DraftLocalFile
import com.brycewg.rememos.data.local.MemoEntity
import com.brycewg.rememos.data.mapper.parseRfc3339ToEpochMs
import com.brycewg.rememos.data.remote.memos.MemosApiClient
import com.brycewg.rememos.data.repository.AttachmentUploadService
import com.brycewg.rememos.data.repository.DraftAttachment
import com.brycewg.rememos.data.repository.DraftAttachmentStatus
import com.brycewg.rememos.data.repository.EditorDraft
import com.brycewg.rememos.data.repository.EditorDraftRepository
import com.brycewg.rememos.data.repository.FakeDraftDao
import com.brycewg.rememos.data.repository.MemoMutationService
import com.brycewg.rememos.data.repository.MemoWriteCoordinator
import com.brycewg.rememos.data.repository.MutationTestStore
import com.brycewg.rememos.data.repository.NEW_DRAFT_KEY
import com.brycewg.rememos.domain.model.AiConfig
import com.brycewg.rememos.domain.model.AiProviderConfig
import com.brycewg.rememos.domain.model.PolishPreset
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeAttachmentFiles : DraftAttachmentFiles {
    val deleted = mutableListOf<String?>()

    override suspend fun importUri(uri: Uri): Result<DraftLocalFile> =
        error("uri import should not be called in unit tests")

    override fun delete(path: String?) {
        deleted += path
    }

    override fun clear() {
        deleted += "<clear>"
    }
}

class EditorViewModelTest {
    private val accountKey = "https://memos.example.com|users/1"
    private val name = "memos/abc"
    private val baseIso = "2026-12-22T10:00:00Z"
    private val baseMs = parseRfc3339ToEpochMs(baseIso)!!

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun memo(
        content: String = "base",
        updateTime: Long = baseMs,
        attachmentsJson: String = "[]",
    ) = MemoEntity(
        accountKey = accountKey,
        name = name,
        creator = "users/1",
        uid = "abc",
        state = "NORMAL",
        content = content,
        visibility = "PRIVATE",
        pinned = false,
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
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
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

    private fun HttpRequestData.bodyText(): String =
        (body as? io.ktor.http.content.TextContent)?.text ?: ""

    private fun memoJson(
        content: String,
        updateTime: String = baseIso,
        visibility: String = "PRIVATE",
        name: String = "memos/abc",
        attachments: String = "",
    ): String {
        val escaped = content.replace("\\", "\\\\").replace("\"", "\\\"")
        val attachmentField = if (attachments.isBlank()) "" else ""","attachments":[$attachments]"""
        return """{"name":"$name","creator":"users/1","content":"$escaped","createTime":"$baseIso","updateTime":"$updateTime","displayTime":"$baseIso","state":"NORMAL","visibility":"$visibility","pinned":false$attachmentField}"""
    }

    private fun createViewModel(
        store: MutationTestStore,
        drafts: EditorDraftRepository,
        files: DraftAttachmentFiles,
        client: MemosApiClient,
        targetMemoName: String? = null,
        aiConfigProvider: () -> AiConfig = { AiConfig() },
        aiClientFactory: (String, String) -> AiClient = { _, _ ->
            error("AI client should not be created in this test")
        },
    ): EditorViewModel {
        val coordinator = MemoWriteCoordinator(store)
        val mutationService = MemoMutationService(coordinator, drafts, files)
        val uploadService = AttachmentUploadService(coordinator, drafts, files)
        return EditorViewModel(
            accountKey = accountKey,
            serverUrl = "https://memos.example.com",
            currentUserResource = "users/1",
            targetMemoName = targetMemoName,
            localStore = store,
            drafts = drafts,
            fileStore = files,
            mutationService = mutationService,
            uploadService = uploadService,
            clientProvider = { client },
            aiConfigProvider = aiConfigProvider,
            aiClientFactory = aiClientFactory,
        )
    }

    private fun testAiConfig(): AiConfig = AiConfig(
        chat = AiProviderConfig(
            provider = "custom",
            baseUrl = "https://ai.example.com/v1",
            apiKey = "sk-test-secret",
            model = "chat-model",
        ),
        embedding = AiProviderConfig(
            provider = "custom",
            baseUrl = "https://embed.example.com/v1",
            apiKey = "sk-embed-secret",
            model = "embed-model",
        ),
        embedReuseChatKey = false,
    )

    private fun aiClientFactory(
        aiRequests: MutableList<String>,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): (String, String) -> AiClient = { baseUrl, apiKey ->
        val engine = MockEngine { request ->
            aiRequests += request.url.toString()
            handler(request)
        }
        val http = HttpClient(engine) {
            expectSuccess = false
            followRedirects = false
            install(HttpTimeout) { requestTimeoutMillis = 5_000 }
        }
        AiClient(baseUrl, apiKey, http)
    }

    private fun chatResponse(content: String): String {
        val escaped = content
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        return """{"choices":[{"message":{"role":"assistant","content":"$escaped"}}]}"""
    }

    private suspend fun waitUntil(timeoutMs: Long = 3_000, condition: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("condition not met within ${timeoutMs}ms", condition())
    }

    @Test
    fun flushDuringSavingDoesNotResurrectClearedDraft() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val postStarted = CompletableDeferred<Unit>()
        val releasePost = CompletableDeferred<Unit>()
        val requests = mutableListOf<HttpRequestData>()
        val memoId = "11111111-1111-1111-1111-111111111111"
        val client = client(requests) { request ->
            when (request.method) {
                HttpMethod.Post -> {
                    postStarted.complete(Unit)
                    releasePost.await()
                    json(
                        memoJson(
                            content = "hello",
                            name = "memos/$memoId",
                            updateTime = "2026-12-22T10:01:00Z",
                        ),
                    )
                }
                else -> error("unexpected ${request.method}")
            }
        }
        val vm = createViewModel(store, drafts, files, client)
        waitUntil { !vm.state.value.loading }
        vm.onContentChanged("hello")
        vm.save()
        waitUntil { vm.state.value.isSaving }
        waitUntil { postStarted.isCompleted }
        assertNotNull(drafts.getDraft(accountKey, NEW_DRAFT_KEY))

        // Simulate the server success having cleared the draft before the UI callback arrives.
        drafts.deleteDraft(accountKey, NEW_DRAFT_KEY)
        vm.flushDraft()
        Thread.sleep(100)
        assertNull(drafts.getDraft(accountKey, NEW_DRAFT_KEY))

        releasePost.complete(Unit)
        waitUntil { vm.state.value.shouldExit }
        Thread.sleep(100)
        assertNull(drafts.getDraft(accountKey, NEW_DRAFT_KEY))
        assertEquals(1, requests.count { it.method == HttpMethod.Post })
    }

    @Test
    fun importingAttachmentBlocksSaveUntilImportFinishes() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { error("no request expected") }
        val vm = createViewModel(store, drafts, files, client)
        waitUntil { !vm.state.value.loading }

        val importGate = CompletableDeferred<Result<DraftLocalFile>>()
        vm.addAttachmentFrom { importGate.await() }
        waitUntil { vm.state.value.importingAttachments == 1 }

        vm.save()
        Thread.sleep(50)
        assertFalse(vm.state.value.isSaving)
        assertTrue(requests.isEmpty())
        assertNull(drafts.getDraft(accountKey, NEW_DRAFT_KEY))

        importGate.complete(
            Result.success(
                DraftLocalFile(
                    filename = "pic.png",
                    mimeType = "image/png",
                    sizeBytes = 3,
                    path = "/tmp/pic.png",
                ),
            ),
        )
        waitUntil {
            vm.state.value.importingAttachments == 0 &&
                vm.state.value.attachments.size == 1
        }
        assertEquals(1, vm.state.value.attachments.size)
        assertNotNull(drafts.getDraft(accountKey, NEW_DRAFT_KEY))
    }

    @Test
    fun importFinishingAfterDraftClosedDeletesTemporaryFileWithoutSavingDraft() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { error("no request expected") }
        val vm = createViewModel(store, drafts, files, client)
        waitUntil { !vm.state.value.loading }

        val importGate = CompletableDeferred<Result<DraftLocalFile>>()
        vm.addAttachmentFrom {
            withContext(NonCancellable) { importGate.await() }
        }
        waitUntil { vm.state.value.importingAttachments == 1 }

        vm.confirmDiscardAndExit()
        waitUntil { vm.state.value.shouldExit }
        importGate.complete(
            Result.success(
                DraftLocalFile(
                    filename = "pic.png",
                    mimeType = "image/png",
                    sizeBytes = 3,
                    path = "/tmp/late.png",
                ),
            ),
        )
        waitUntil { files.deleted.contains("/tmp/late.png") }
        assertNull(drafts.getDraft(accountKey, NEW_DRAFT_KEY))
        assertTrue(vm.state.value.attachments.isEmpty())
    }

    @Test
    fun overwriteConflictUsesConflictUpdateTimeAndRePromptsWhenServerChangesAgain() = runBlocking {
        val store = MutationTestStore(listOf(memo(content = "base")))
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val requests = mutableListOf<HttpRequestData>()
        var serverContent = "remote v2"
        var serverUpdate = "2026-12-22T10:05:00Z"
        var patchCount = 0
        val client = client(requests) { request ->
            when (request.method) {
                HttpMethod.Get -> json(memoJson(content = serverContent, updateTime = serverUpdate))
                HttpMethod.Patch -> {
                    patchCount++
                    serverContent = "my edit"
                    serverUpdate = "2026-12-22T10:09:00Z"
                    json(memoJson(content = serverContent, updateTime = serverUpdate))
                }
                else -> error("unexpected ${request.method}")
            }
        }
        val vm = createViewModel(store, drafts, files, client, targetMemoName = name)
        waitUntil { !vm.state.value.loading }
        vm.onContentChanged("my edit")
        vm.save()
        waitUntil { !vm.state.value.isSaving && vm.state.value.conflict != null }
        assertEquals("remote v2", vm.state.value.conflict?.content)
        assertEquals(0, patchCount)

        serverContent = "remote v3"
        serverUpdate = "2026-12-22T10:07:00Z"
        vm.overwriteConflict()
        waitUntil { !vm.state.value.isSaving && vm.state.value.conflict != null }
        assertEquals("remote v3", vm.state.value.conflict?.content)
        assertEquals(0, patchCount)
        val savedDraft = drafts.getDraft(accountKey, name)
        assertNotNull(savedDraft)
        assertEquals(parseRfc3339ToEpochMs("2026-12-22T10:05:00Z"), savedDraft?.baseUpdateTimeEpochMs)

        vm.overwriteConflict()
        waitUntil { vm.state.value.shouldExit }
        assertEquals(1, patchCount)
        assertEquals("my edit", store.getMemo(accountKey, name)?.content)
        assertNull(drafts.getDraft(accountKey, name))
    }

    @Test
    fun discardEditDraftCleansUploadedOrphansWithoutTouchingMemoAttachments() = runBlocking {
        val oldAttachment = """{"name":"attachments/old","filename":"old.png","type":"image/png","size":"10"}"""
        val store = MutationTestStore(listOf(memo(content = "base", attachmentsJson = "[$oldAttachment]")))
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val uploaded = DraftAttachment(
            id = "new-file",
            filename = "new.txt",
            mimeType = "text/plain",
            sizeBytes = 5,
            localPath = "/tmp/new.txt",
            attachment = com.brycewg.rememos.data.remote.memos.AttachmentDto(
                name = "attachments/uploaded-1",
                filename = "new.txt",
                type = "text/plain",
                size = "5",
            ),
            status = DraftAttachmentStatus.UPLOADED,
        )
        drafts.saveDraft(
            EditorDraft(
                accountKey = accountKey,
                draftKey = name,
                targetMemoName = name,
                content = "changed",
                visibility = "PRIVATE",
                attachments = listOf(uploaded),
                baseUpdateTimeEpochMs = baseMs,
                updatedAtMs = 1L,
            ),
        )
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { request ->
            assertEquals(HttpMethod.Delete, request.method)
            respond("{}", HttpStatusCode.OK)
        }
        val vm = createViewModel(store, drafts, files, client, targetMemoName = name)
        waitUntil { !vm.state.value.loading }
        assertTrue(vm.state.value.draftRestored)
        vm.confirmDiscardAndExit()
        waitUntil { vm.state.value.shouldExit }
        waitUntil { requests.any { it.method == HttpMethod.Delete } }
        assertEquals("/api/attachments/uploaded-1", requests.single().url.encodedPath)
        assertTrue(requests.none { it.method == HttpMethod.Patch })
        assertEquals("[$oldAttachment]", store.getMemo(accountKey, name)?.attachmentsJson)
        assertNull(drafts.getDraft(accountKey, name))
        assertTrue(files.deleted.contains("/tmp/new.txt"))
    }

    @Test
    fun discardUnknownDraftDoesNotDeleteUploadedServerAttachment() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val uploaded = DraftAttachment(
            id = "new-file",
            filename = "new.txt",
            mimeType = "text/plain",
            sizeBytes = 5,
            localPath = null,
            attachment = com.brycewg.rememos.data.remote.memos.AttachmentDto(
                name = "attachments/uploaded-1",
                filename = "new.txt",
                type = "text/plain",
                size = "5",
            ),
            status = DraftAttachmentStatus.UPLOADED,
        )
        drafts.saveDraft(
            EditorDraft(
                accountKey = accountKey,
                draftKey = NEW_DRAFT_KEY,
                targetMemoName = null,
                content = "new note",
                visibility = "PRIVATE",
                attachments = listOf(uploaded),
                updatedAtMs = 1L,
                outcomeUnknown = true,
            ),
        )
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { error("no request expected") }
        val vm = createViewModel(store, drafts, files, client)
        waitUntil { !vm.state.value.loading }
        vm.confirmDiscardAndExit()
        waitUntil { vm.state.value.shouldExit }
        Thread.sleep(100)
        assertTrue(requests.isEmpty())
        assertNull(drafts.getDraft(accountKey, NEW_DRAFT_KEY))
    }

    @Test
    fun removeUploadedDraftAttachmentOnExistingMemoDeletesOrphan() = runBlocking {
        val store = MutationTestStore(listOf(memo(content = "base")))
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val uploaded = DraftAttachment(
            id = "new-file",
            filename = "new.txt",
            mimeType = "text/plain",
            sizeBytes = 5,
            localPath = null,
            attachment = com.brycewg.rememos.data.remote.memos.AttachmentDto(
                name = "attachments/uploaded-1",
                filename = "new.txt",
                type = "text/plain",
                size = "5",
            ),
            status = DraftAttachmentStatus.UPLOADED,
        )
        drafts.saveDraft(
            EditorDraft(
                accountKey = accountKey,
                draftKey = name,
                targetMemoName = name,
                content = "changed",
                visibility = "PRIVATE",
                attachments = listOf(uploaded),
                baseUpdateTimeEpochMs = baseMs,
                updatedAtMs = 1L,
            ),
        )
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { request ->
            assertEquals(HttpMethod.Delete, request.method)
            respond("{}", HttpStatusCode.OK)
        }
        val vm = createViewModel(store, drafts, files, client, targetMemoName = name)
        waitUntil { !vm.state.value.loading }
        vm.removeAttachment("new-file")
        waitUntil { vm.state.value.attachments.isEmpty() }
        waitUntil { requests.any { it.method == HttpMethod.Delete } }
        assertEquals("/api/attachments/uploaded-1", requests.single().url.encodedPath)
        assertTrue(drafts.getDraft(accountKey, name)?.attachments?.isEmpty() ?: true)
    }

    @Test
    fun processKilledDuringCreateDiscardRestoresUnknownDraftAndDoesNotDeleteAttachment() = runBlocking {
        val store = MutationTestStore()
        val dao = FakeDraftDao()
        val drafts = EditorDraftRepository(dao)
        val files = FakeAttachmentFiles()
        val uploaded = DraftAttachment(
            id = "new-file",
            filename = "new.txt",
            mimeType = "text/plain",
            sizeBytes = 5,
            localPath = null,
            attachment = com.brycewg.rememos.data.remote.memos.AttachmentDto(
                name = "attachments/uploaded-1",
                filename = "new.txt",
                type = "text/plain",
                size = "5",
            ),
            status = DraftAttachmentStatus.UPLOADED,
        )
        drafts.saveDraft(
            EditorDraft(
                accountKey = accountKey,
                draftKey = NEW_DRAFT_KEY,
                targetMemoName = null,
                content = "new note",
                visibility = "PRIVATE",
                attachments = listOf(uploaded),
                updatedAtMs = 1L,
            ),
        )
        val postStarted = CompletableDeferred<Unit>()
        val releasePost = CompletableDeferred<Unit>()
        val createRequests = mutableListOf<HttpRequestData>()
        val createClient = client(createRequests) { request ->
            when (request.method) {
                HttpMethod.Post -> {
                    postStarted.complete(Unit)
                    releasePost.await()
                    json("""{"message":"bad request"}""", HttpStatusCode.BadRequest)
                }
                else -> error("unexpected ${request.method}")
            }
        }
        val firstVm = createViewModel(store, drafts, files, createClient)
        waitUntil { !firstVm.state.value.loading }
        assertTrue(firstVm.state.value.draftRestored)
        firstVm.save()
        waitUntil { postStarted.isCompleted }
        // The unknown marker must already be durable while the POST is still in flight.
        assertEquals(true, drafts.getDraft(accountKey, NEW_DRAFT_KEY)?.outcomeUnknown)

        // Simulate a fresh process restoring the draft, then the user discards it.
        val discardRequests = mutableListOf<HttpRequestData>()
        val discardClient = client(discardRequests) { request ->
            error("discard must not issue ${request.method} ${request.url.encodedPath}")
        }
        val restoredVm = createViewModel(store, drafts, files, discardClient)
        waitUntil { !restoredVm.state.value.loading }
        assertTrue(restoredVm.state.value.draftRestored)
        assertTrue(restoredVm.state.value.outcomeUnknown)
        restoredVm.confirmDiscardAndExit()
        waitUntil { restoredVm.state.value.shouldExit }
        Thread.sleep(100)
        assertTrue(discardRequests.isEmpty())
        assertNull(drafts.getDraft(accountKey, NEW_DRAFT_KEY))

        releasePost.complete(Unit)
        waitUntil { !firstVm.state.value.isSaving }
        assertTrue(createRequests.none { it.method == HttpMethod.Delete })
    }

    @Test
    fun unknownEditRetryWithFailedGetKeepsUnknownFlagAndRemoveAttachmentDoesNotDelete() = runBlocking {
        val oldAttachment = """{"name":"attachments/old","filename":"old.png","type":"image/png","size":"10"}"""
        val store = MutationTestStore(listOf(memo(content = "base", attachmentsJson = "[$oldAttachment]")))
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val uploaded = DraftAttachment(
            id = "new-file",
            filename = "new.txt",
            mimeType = "text/plain",
            sizeBytes = 5,
            localPath = null,
            attachment = com.brycewg.rememos.data.remote.memos.AttachmentDto(
                name = "attachments/uploaded-1",
                filename = "new.txt",
                type = "text/plain",
                size = "5",
            ),
            status = DraftAttachmentStatus.UPLOADED,
        )
        drafts.saveDraft(
            EditorDraft(
                accountKey = accountKey,
                draftKey = name,
                targetMemoName = name,
                content = "changed",
                visibility = "PRIVATE",
                attachments = listOf(uploaded),
                baseUpdateTimeEpochMs = baseMs,
                updatedAtMs = 1L,
            ),
        )
        val requests = mutableListOf<HttpRequestData>()
        var getCount = 0
        val client = client(requests) { request ->
            when (request.method) {
                HttpMethod.Get -> {
                    getCount++
                    if (getCount == 1) {
                        json(memoJson(content = "base", attachments = oldAttachment))
                    } else {
                        throw java.io.IOException("get failed")
                    }
                }
                HttpMethod.Patch -> throw java.io.IOException("patch timeout")
                else -> error("unexpected ${request.method}")
            }
        }
        val vm = createViewModel(store, drafts, files, client, targetMemoName = name)
        waitUntil { !vm.state.value.loading }
        assertTrue(vm.state.value.draftRestored)

        vm.save()
        waitUntil { !vm.state.value.isSaving && vm.state.value.outcomeUnknown }
        assertEquals(true, drafts.getDraft(accountKey, name)?.outcomeUnknown)

        // Retry save: GET fails before a PATCH is sent, so the stored draft stays outcomeUnknown.
        vm.save()
        // GETs retry once on transport failure: first save (GET + PATCH + 2 confirm GETs), retry save (2 GETs).
        waitUntil {
            !vm.state.value.isSaving &&
                requests.count { it.method == HttpMethod.Get } >= 5 &&
                requests.none { it.method == HttpMethod.Patch && requests.count { r -> r.method == HttpMethod.Patch } > 1 }
        }
        assertEquals(true, drafts.getDraft(accountKey, name)?.outcomeUnknown)
        assertTrue(vm.state.value.outcomeUnknown)
        assertTrue(requests.none { it.method == HttpMethod.Delete })

        vm.removeAttachment("new-file")
        waitUntil { vm.state.value.attachments.isEmpty() }
        Thread.sleep(100)
        assertTrue(requests.none { it.method == HttpMethod.Delete })
        assertTrue(vm.state.value.outcomeUnknown)
        assertTrue(drafts.getDraft(accountKey, name)?.attachments?.isEmpty() ?: false)
    }

    @Test
    fun revertingContentThenBackBeforeAutosaveClearsOldDraft() = runBlocking {
        val store = MutationTestStore(listOf(memo(content = "base")))
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { error("no request expected") }
        val vm = createViewModel(store, drafts, files, client, targetMemoName = name)
        waitUntil { !vm.state.value.loading }

        vm.onContentChanged("changed")
        waitUntil { drafts.getDraft(accountKey, name) != null }
        vm.onContentChanged("base")
        assertFalse(vm.state.value.isDirty)
        vm.onBackRequested()
        waitUntil { vm.state.value.shouldExit }
        assertNull(drafts.getDraft(accountKey, name))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun keepDraftAndExitStaysAndPromptsWhenDraftSaveFails() = runBlocking {
        val store = MutationTestStore(listOf(memo(content = "base")))
        val dao = FakeDraftDao()
        val drafts = EditorDraftRepository(dao)
        val files = FakeAttachmentFiles()
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { error("no request expected") }
        val vm = createViewModel(store, drafts, files, client, targetMemoName = name)
        waitUntil { !vm.state.value.loading }
        val messages = mutableListOf<String>()
        val collector = launch(Dispatchers.Unconfined) {
            vm.messages.collect { messages += it }
        }
        try {
            vm.onContentChanged("changed")
            waitUntil { drafts.getDraft(accountKey, name) != null }
            dao.failUpsert = true
            vm.onBackRequested()
            waitUntil { vm.state.value.showDiscardDialog }
            vm.keepDraftAndExit()
            waitUntil { messages.isNotEmpty() }
            assertFalse(vm.state.value.shouldExit)
            assertTrue(vm.state.value.showDiscardDialog)
            assertEquals("无法保存本地草稿，请重试", messages.last())
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun conflictAfterUnknownAttachmentPatchDiscardDeletesOnlyOrphansNotServerAttached() = runBlocking {
        val oldAttachment = """{"name":"attachments/old","filename":"old.png","type":"image/png","size":"10"}"""
        val uploadedServer = """{"name":"attachments/uploaded-b","filename":"b.txt","type":"text/plain","size":"5"}"""
        val store = MutationTestStore(listOf(memo(content = "base", attachmentsJson = "[$oldAttachment]")))
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val uploadedB = DraftAttachment(
            id = "new-file-b",
            filename = "b.txt",
            mimeType = "text/plain",
            sizeBytes = 5,
            localPath = "/tmp/b.txt",
            attachment = com.brycewg.rememos.data.remote.memos.AttachmentDto(
                name = "attachments/uploaded-b",
                filename = "b.txt",
                type = "text/plain",
                size = "5",
            ),
            status = DraftAttachmentStatus.UPLOADED,
        )
        val uploadedC = DraftAttachment(
            id = "new-file-c",
            filename = "c.txt",
            mimeType = "text/plain",
            sizeBytes = 5,
            localPath = "/tmp/c.txt",
            attachment = com.brycewg.rememos.data.remote.memos.AttachmentDto(
                name = "attachments/orphan-c",
                filename = "c.txt",
                type = "text/plain",
                size = "5",
            ),
            status = DraftAttachmentStatus.UPLOADED,
        )
        drafts.saveDraft(
            EditorDraft(
                accountKey = accountKey,
                draftKey = name,
                targetMemoName = name,
                content = "changed again",
                visibility = "PRIVATE",
                attachments = listOf(uploadedB, uploadedC),
                baseUpdateTimeEpochMs = baseMs,
                updatedAtMs = 1L,
            ),
        )
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { request ->
            when (request.method) {
                HttpMethod.Get -> json(
                    memoJson(
                        content = "remote latest",
                        updateTime = "2026-12-22T10:05:00Z",
                        attachments = "$oldAttachment,$uploadedServer",
                    ),
                )
                HttpMethod.Delete -> respond("{}", HttpStatusCode.OK)
                else -> error("unexpected ${request.method}")
            }
        }
        val vm = createViewModel(store, drafts, files, client, targetMemoName = name)
        waitUntil { !vm.state.value.loading }
        vm.onContentChanged("changed again")
        vm.save()
        waitUntil { !vm.state.value.isSaving && vm.state.value.conflict != null }
        assertEquals("remote latest", vm.state.value.conflict?.content)
        // The conflict GET returned the latest server memo (old + uploaded-b); outcomeUnknown was
        // cleared by the definite conflict, so cleanup must still exclude uploaded-b.
        assertEquals(false, drafts.getDraft(accountKey, name)?.outcomeUnknown)

        vm.discardAfterConflict()
        waitUntil { vm.state.value.shouldExit }
        waitUntil { requests.any { it.method == HttpMethod.Delete } }
        Thread.sleep(100)
        val deletes = requests.filter { it.method == HttpMethod.Delete }.map { it.url.encodedPath }
        assertEquals(listOf("/api/attachments/orphan-c"), deletes)
        assertNull(drafts.getDraft(accountKey, name))
        assertTrue(files.deleted.contains("/tmp/b.txt"))
        assertTrue(files.deleted.contains("/tmp/c.txt"))
    }

    @Test
    fun conflictAfterUnknownAttachmentPatchRemoveAttachmentDoesNotDeleteServerAttached() = runBlocking {
        val oldAttachment = """{"name":"attachments/old","filename":"old.png","type":"image/png","size":"10"}"""
        val uploadedServer = """{"name":"attachments/uploaded-b","filename":"b.txt","type":"text/plain","size":"5"}"""
        val store = MutationTestStore(listOf(memo(content = "base", attachmentsJson = "[$oldAttachment]")))
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val uploadedB = DraftAttachment(
            id = "new-file-b",
            filename = "b.txt",
            mimeType = "text/plain",
            sizeBytes = 5,
            localPath = null,
            attachment = com.brycewg.rememos.data.remote.memos.AttachmentDto(
                name = "attachments/uploaded-b",
                filename = "b.txt",
                type = "text/plain",
                size = "5",
            ),
            status = DraftAttachmentStatus.UPLOADED,
        )
        drafts.saveDraft(
            EditorDraft(
                accountKey = accountKey,
                draftKey = name,
                targetMemoName = name,
                content = "changed again",
                visibility = "PRIVATE",
                attachments = listOf(uploadedB),
                baseUpdateTimeEpochMs = baseMs,
                updatedAtMs = 1L,
            ),
        )
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { request ->
            when (request.method) {
                HttpMethod.Get -> json(
                    memoJson(
                        content = "remote latest",
                        updateTime = "2026-12-22T10:05:00Z",
                        attachments = "$oldAttachment,$uploadedServer",
                    ),
                )
                else -> error("unexpected ${request.method}")
            }
        }
        val vm = createViewModel(store, drafts, files, client, targetMemoName = name)
        waitUntil { !vm.state.value.loading }
        vm.onContentChanged("changed again")
        vm.save()
        waitUntil { !vm.state.value.isSaving && vm.state.value.conflict != null }
        assertEquals(false, drafts.getDraft(accountKey, name)?.outcomeUnknown)

        vm.removeAttachment("new-file-b")
        waitUntil { vm.state.value.attachments.isEmpty() }
        Thread.sleep(100)
        assertTrue(requests.none { it.method == HttpMethod.Delete })
        assertTrue(drafts.getDraft(accountKey, name)?.attachments?.isEmpty() ?: true)
    }

    @Test
    fun aiFormatOnlyUpdatesDraftAndSupportsUndo() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val memoRequests = mutableListOf<HttpRequestData>()
        val client = client(memoRequests) { error("editor must not submit AI output") }
        val aiRequests = mutableListOf<String>()
        val vm = createViewModel(
            store = store,
            drafts = drafts,
            files = files,
            client = client,
            aiConfigProvider = { testAiConfig() },
            aiClientFactory = aiClientFactory(aiRequests) {
                json(chatResponse("## 排版结果"))
            },
        )
        waitUntil { !vm.state.value.loading }
        vm.onContentChanged("原始内容")
        vm.requestAiOptimizeFormat()
        waitUntil { vm.state.value.content == "## 排版结果" }
        assertEquals(1, aiRequests.size)
        assertEquals("https://ai.example.com/v1/chat/completions", aiRequests.single())
        assertTrue(memoRequests.isEmpty())
        assertFalse(vm.state.value.aiBusy)
        assertEquals("排版", vm.state.value.aiUndo?.actionLabel)

        vm.undoAiFormat()
        assertEquals("原始内容", vm.state.value.content)
        assertNull(vm.state.value.aiUndo)
        assertTrue(memoRequests.isEmpty())
    }

    @Test
    fun aiTextChangedWhileWaitingRequiresDecisionAndUndoRestoresLatestDraft() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val memoRequests = mutableListOf<HttpRequestData>()
        val client = client(memoRequests) { error("no memo request expected") }
        val gate = CompletableDeferred<Unit>()
        val aiRequests = mutableListOf<String>()
        val vm = createViewModel(
            store = store,
            drafts = drafts,
            files = files,
            client = client,
            aiConfigProvider = { testAiConfig() },
            aiClientFactory = aiClientFactory(aiRequests) {
                gate.await()
                json(chatResponse("AI 结果"))
            },
        )
        waitUntil { !vm.state.value.loading }
        vm.onContentChanged("原文")
        vm.requestAiPolish(PolishPreset("p1", "简洁", "更简洁"))
        waitUntil { vm.state.value.aiBusy }
        vm.onContentChanged("用户等待时的新内容")
        gate.complete(Unit)
        waitUntil { vm.state.value.aiPendingDecision != null }
        assertEquals("用户等待时的新内容", vm.state.value.content)
        assertEquals("原文", vm.state.value.aiPendingDecision?.original)

        vm.resolveAiDecision(true)
        assertEquals("AI 结果", vm.state.value.content)
        assertNull(vm.state.value.aiPendingDecision)
        vm.undoAiFormat()
        assertEquals("用户等待时的新内容", vm.state.value.content)
        assertEquals(1, aiRequests.size)
        assertTrue(memoRequests.isEmpty())
    }

    @Test
    fun aiKeepCurrentDecisionPreservesContentWhenChangedWhileWaiting() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val memoRequests = mutableListOf<HttpRequestData>()
        val client = client(memoRequests) { error("no memo request expected") }
        val gate = CompletableDeferred<Unit>()
        val vm = createViewModel(
            store = store,
            drafts = drafts,
            files = files,
            client = client,
            aiConfigProvider = { testAiConfig() },
            aiClientFactory = aiClientFactory(mutableListOf()) {
                gate.await()
                json(chatResponse("AI 结果"))
            },
        )
        waitUntil { !vm.state.value.loading }
        vm.onContentChanged("原文")
        vm.requestAiOptimizeFormat()
        waitUntil { vm.state.value.aiBusy }
        vm.onContentChanged("保留我")
        gate.complete(Unit)
        waitUntil { vm.state.value.aiPendingDecision != null }
        vm.resolveAiDecision(false)
        assertEquals("保留我", vm.state.value.content)
        assertNull(vm.state.value.aiPendingDecision)
        assertNull(vm.state.value.aiUndo)
        assertTrue(memoRequests.isEmpty())
    }

    @Test
    fun aiCancelAndLeavingPageIgnoreLateResult() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val memoRequests = mutableListOf<HttpRequestData>()
        val client = client(memoRequests) { error("no memo request expected") }
        val cancelGate = CompletableDeferred<Unit>()
        val vm = createViewModel(
            store = store,
            drafts = drafts,
            files = files,
            client = client,
            aiConfigProvider = { testAiConfig() },
            aiClientFactory = aiClientFactory(mutableListOf()) {
                cancelGate.await()
                json(chatResponse("不应写回"))
            },
        )
        waitUntil { !vm.state.value.loading }
        vm.onContentChanged("原文")
        vm.requestAiOptimizeFormat()
        waitUntil { vm.state.value.aiBusy }
        vm.cancelAiRequest()
        assertFalse(vm.state.value.aiBusy)
        assertEquals("原文", vm.state.value.content)
        cancelGate.complete(Unit)
        Thread.sleep(80)
        assertEquals("原文", vm.state.value.content)
        assertNull(vm.state.value.aiPendingDecision)

        val store2 = MutationTestStore(listOf(memo(content = "base")))
        val leaveGate = CompletableDeferred<Unit>()
        val leaveVm = createViewModel(
            store = store2,
            drafts = drafts,
            files = files,
            client = client,
            targetMemoName = name,
            aiConfigProvider = { testAiConfig() },
            aiClientFactory = aiClientFactory(mutableListOf()) {
                leaveGate.await()
                json(chatResponse("离开后返回"))
            },
        )
        waitUntil { !leaveVm.state.value.loading }
        leaveVm.requestAiOptimizeFormat()
        waitUntil { leaveVm.state.value.aiBusy }
        leaveVm.onBackRequested()
        waitUntil { leaveVm.state.value.shouldExit }
        leaveGate.complete(Unit)
        Thread.sleep(80)
        assertEquals("base", leaveVm.state.value.content)
        assertFalse(leaveVm.state.value.aiBusy)
        assertNull(leaveVm.state.value.aiPendingDecision)
        assertTrue(memoRequests.isEmpty())
    }

    @Test
    fun aiEmptyResultKeepsOriginalAndUnconfiguredMakesNoRequest() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val memoRequests = mutableListOf<HttpRequestData>()
        val client = client(memoRequests) { error("no memo request expected") }
        val aiRequests = mutableListOf<String>()
        val vm = createViewModel(
            store = store,
            drafts = drafts,
            files = files,
            client = client,
            aiConfigProvider = { testAiConfig() },
            aiClientFactory = aiClientFactory(aiRequests) {
                json(chatResponse("   "))
            },
        )
        waitUntil { !vm.state.value.loading }
        val messages = mutableListOf<String>()
        val collector = launch(Dispatchers.Unconfined) { vm.messages.collect { messages += it } }
        val unconfiguredMessages = mutableListOf<String>()
        var unconfiguredCollector: kotlinx.coroutines.Job? = null
        try {
            vm.onContentChanged("原文")
            vm.requestAiOptimizeFormat()
            waitUntil { messages.any { it.contains("AI 排版失败") } }
            assertEquals("原文", vm.state.value.content)
            assertFalse(vm.state.value.aiBusy)
            assertEquals(1, aiRequests.size)

            val unconfiguredRequests = mutableListOf<String>()
            val unconfiguredVm = createViewModel(
                store = MutationTestStore(),
                drafts = EditorDraftRepository(FakeDraftDao()),
                files = FakeAttachmentFiles(),
                client = client,
                aiConfigProvider = { AiConfig() },
                aiClientFactory = aiClientFactory(unconfiguredRequests) {
                    error("unconfigured AI must not issue requests")
                },
            )
            unconfiguredCollector = launch(Dispatchers.Unconfined) {
                unconfiguredVm.messages.collect { unconfiguredMessages += it }
            }
            waitUntil { !unconfiguredVm.state.value.loading }
            unconfiguredVm.onContentChanged("内容")
            unconfiguredVm.requestAiOptimizeFormat()
            waitUntil { unconfiguredMessages.any { it.contains("配置对话模型") } }
            assertTrue(unconfiguredRequests.isEmpty())
            assertEquals("内容", unconfiguredVm.state.value.content)
        } finally {
            collector.cancel()
            unconfiguredCollector?.cancel()
        }
    }

    @Test
    fun aiTagSuggestionsLetUserChooseAndAppendWithoutDuplicateTags() = runBlocking {
        val existing = memo(content = "旧笔记 #工作", updateTime = baseMs)
            .copy(tagsJson = "[\"工作\"]")
        val store = MutationTestStore(listOf(existing))
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val memoRequests = mutableListOf<HttpRequestData>()
        val client = client(memoRequests) { error("no memo request expected") }
        val aiRequests = mutableListOf<String>()
        val vm = createViewModel(
            store = store,
            drafts = drafts,
            files = files,
            client = client,
            aiConfigProvider = { testAiConfig() },
            aiClientFactory = aiClientFactory(aiRequests) {
                json(chatResponse("""["#工作", "新标签"]"""))
            },
        )
        waitUntil { !vm.state.value.loading }
        vm.onContentChanged("今天学习新知识")
        vm.requestAiTagSuggestions()
        waitUntil { vm.state.value.aiTagSuggestions.size == 2 && !vm.state.value.aiTagLoading }
        assertTrue(vm.state.value.aiTagOpen)
        assertEquals(setOf("工作"), vm.state.value.aiTagSelected)
        vm.toggleAiTag("新标签")
        assertEquals(setOf("工作", "新标签"), vm.state.value.aiTagSelected)
        vm.applySelectedAiTags()
        assertFalse(vm.state.value.aiTagOpen)
        assertTrue(vm.state.value.content.startsWith("今天学习新知识"))
        assertTrue(vm.state.value.content.contains("#工作"))
        assertTrue(vm.state.value.content.contains("#新标签"))
        assertTrue(memoRequests.isEmpty())
        assertEquals(1, aiRequests.size)
    }

    @Test
    fun saveCancelsInFlightAiRequestAndDoesNotApplyItsResult() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val postStarted = CompletableDeferred<Unit>()
        val releasePost = CompletableDeferred<Unit>()
        val memoRequests = mutableListOf<HttpRequestData>()
        val client = client(memoRequests) { request ->
            when (request.method) {
                HttpMethod.Post -> {
                    postStarted.complete(Unit)
                    releasePost.await()
                    json(
                        memoJson(
                            content = "原文",
                            name = "memos/11111111-1111-1111-1111-111111111111",
                            updateTime = "2026-12-22T10:01:00Z",
                        ),
                    )
                }
                else -> error("unexpected ${request.method}")
            }
        }
        val aiStarted = CompletableDeferred<Unit>()
        val aiGate = CompletableDeferred<Unit>()
        val vm = createViewModel(
            store = store,
            drafts = drafts,
            files = files,
            client = client,
            aiConfigProvider = { testAiConfig() },
            aiClientFactory = aiClientFactory(mutableListOf()) {
                aiStarted.complete(Unit)
                aiGate.await()
                json(chatResponse("AI 覆盖"))
            },
        )
        waitUntil { !vm.state.value.loading }
        vm.onContentChanged("原文")
        vm.requestAiOptimizeFormat()
        waitUntil { aiStarted.isCompleted && vm.state.value.aiBusy }

        vm.save()
        waitUntil { vm.state.value.isSaving && postStarted.isCompleted }
        assertFalse(vm.state.value.aiBusy)
        aiGate.complete(Unit)
        Thread.sleep(100)
        assertEquals("原文", vm.state.value.content)

        releasePost.complete(Unit)
        waitUntil { vm.state.value.shouldExit }
        assertEquals("原文", vm.state.value.content)
    }

    @Test
    fun canceledAiCallbackDoesNotClearNewAiTaskState() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val client = client(mutableListOf()) { error("no memo request expected") }
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirstCancel = CompletableDeferred<Unit>()
        val secondGate = CompletableDeferred<Unit>()
        var calls = 0
        val vm = createViewModel(
            store = store,
            drafts = drafts,
            files = files,
            client = client,
            aiConfigProvider = { testAiConfig() },
            aiClientFactory = aiClientFactory(mutableListOf()) {
                calls++
                if (calls == 1) {
                    firstStarted.complete(Unit)
                    try {
                        CompletableDeferred<Unit>().await()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        withContext(NonCancellable) { releaseFirstCancel.await() }
                        throw e
                    }
                    error("unreachable")
                } else {
                    secondGate.await()
                    json(chatResponse("新结果"))
                }
            },
        )
        waitUntil { !vm.state.value.loading }
        vm.onContentChanged("原文")
        vm.requestAiOptimizeFormat()
        waitUntil { firstStarted.isCompleted && vm.state.value.aiBusy }
        vm.cancelAiRequest()
        assertFalse(vm.state.value.aiBusy)

        vm.requestAiOptimizeFormat()
        waitUntil { vm.state.value.aiBusy && vm.state.value.aiActionLabel == "排版" }
        releaseFirstCancel.complete(Unit)
        Thread.sleep(120)
        assertTrue(vm.state.value.aiBusy)
        assertEquals("排版", vm.state.value.aiActionLabel)
        assertEquals("原文", vm.state.value.content)

        secondGate.complete(Unit)
        waitUntil { vm.state.value.content == "新结果" }
        assertFalse(vm.state.value.aiBusy)
    }

    @Test
    fun canceledTagCallbackDoesNotClearNewTagTaskState() = runBlocking {
        val store = MutationTestStore()
        val drafts = EditorDraftRepository(FakeDraftDao())
        val files = FakeAttachmentFiles()
        val client = client(mutableListOf()) { error("no memo request expected") }
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirstCancel = CompletableDeferred<Unit>()
        val secondGate = CompletableDeferred<Unit>()
        var calls = 0
        val vm = createViewModel(
            store = store,
            drafts = drafts,
            files = files,
            client = client,
            aiConfigProvider = { testAiConfig() },
            aiClientFactory = aiClientFactory(mutableListOf()) {
                calls++
                if (calls == 1) {
                    firstStarted.complete(Unit)
                    try {
                        CompletableDeferred<Unit>().await()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        withContext(NonCancellable) { releaseFirstCancel.await() }
                        throw e
                    }
                    error("unreachable")
                } else {
                    secondGate.await()
                    json(chatResponse("""["#新标签"]"""))
                }
            },
        )
        waitUntil { !vm.state.value.loading }
        vm.onContentChanged("内容")
        vm.requestAiTagSuggestions()
        waitUntil { firstStarted.isCompleted && vm.state.value.aiTagLoading }
        vm.closeAiTagModal()
        assertFalse(vm.state.value.aiTagOpen)
        assertFalse(vm.state.value.aiTagLoading)

        vm.requestAiTagSuggestions()
        waitUntil { vm.state.value.aiTagOpen && vm.state.value.aiTagLoading }
        releaseFirstCancel.complete(Unit)
        Thread.sleep(120)
        assertTrue(vm.state.value.aiTagOpen)
        assertTrue(vm.state.value.aiTagLoading)
        assertTrue(vm.state.value.aiTagSuggestions.isEmpty())

        secondGate.complete(Unit)
        waitUntil { vm.state.value.aiTagSuggestions.isNotEmpty() && !vm.state.value.aiTagLoading }
        assertEquals("新标签", vm.state.value.aiTagSuggestions.single().tag)
    }
}
