package com.brycewg.rememos.ui.settings

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brycewg.rememos.R
import com.brycewg.rememos.data.ai.sanitizeError
import com.brycewg.rememos.domain.model.AI_PROVIDER_PRESETS
import com.brycewg.rememos.domain.model.AccountInfo
import com.brycewg.rememos.domain.model.AiConfig
import com.brycewg.rememos.domain.model.AiProviderConfig
import com.brycewg.rememos.domain.model.PolishPreset
import com.brycewg.rememos.domain.model.accountKey
import com.brycewg.rememos.domain.model.aiPresetBaseUrl
import com.brycewg.rememos.domain.model.defaultPolishPresets
import com.brycewg.rememos.ui.components.ReMemosIconButton
import com.brycewg.rememos.ui.components.ReMemosTextField
import com.brycewg.rememos.ui.services.LocalReMemosServices
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.net.URI
import java.util.Locale
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Reset
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiSettingsPage(
    account: AccountInfo,
    onBack: () -> Unit,
) {
    val services = LocalReMemosServices.current
    val config by services.aiConfigRepository.config.collectAsStateWithLifecycle()
    val keyStatus by services.aiConfigRepository.keyStatus.collectAsStateWithLifecycle()
    val embedState by services.embeddingManager.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val accountKey = remember(account) { account.accountKey() }
    val view = LocalView.current
    var showChatKey by remember { mutableStateOf(false) }
    var showEmbedKey by remember { mutableStateOf(false) }
    var chatFetching by remember { mutableStateOf(false) }
    var chatFetchMessage by remember { mutableStateOf("") }
    var chatModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var embedFetching by remember { mutableStateOf(false) }
    var embedFetchMessage by remember { mutableStateOf("") }
    var embedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingRebuildCount by remember { mutableStateOf<Int?>(null) }
    var pendingClearCount by remember { mutableStateOf<Int?>(null) }
    var editingPresetId by remember { mutableStateOf("") }
    var presetNameInput by remember { mutableStateOf("") }
    var presetPromptInput by remember { mutableStateOf("") }

    // Form state is local to this screen and deliberately not keyed on config: saving presets
    // or other settings must not reset unsaved URL/key edits. Plaintext keys are never SavedState.
    var chatProvider by remember { mutableStateOf(config.chat.provider) }
    var chatBaseUrl by remember { mutableStateOf(config.chat.baseUrl) }
    var chatApiKey by remember { mutableStateOf(config.chat.apiKey) }
    var chatModel by remember { mutableStateOf(config.chat.model) }
    var embedProvider by remember { mutableStateOf(config.embedding.provider) }
    var embedBaseUrl by remember { mutableStateOf(config.embedding.baseUrl) }
    var embedApiKey by remember { mutableStateOf(config.embedding.apiKey) }
    var embedModel by remember { mutableStateOf(config.embedding.model) }
    var embedReuse by remember { mutableStateOf(config.embedReuseChatKey) }
    var embedImages by remember { mutableStateOf(config.embedImages) }
    var chatOrigin by remember { mutableStateOf(originKey(config.chat.baseUrl)) }
    var embedOrigin by remember { mutableStateOf(originKey(config.embedding.baseUrl)) }
    var chatKeyHint by remember { mutableStateOf("") }
    var embedKeyHint by remember { mutableStateOf("") }

    fun updateChatBaseUrl(next: String) {
        val newOrigin = originKey(next)
        if (newOrigin != null && chatOrigin != null && newOrigin != chatOrigin && chatApiKey.isNotBlank()) {
            chatApiKey = ""
            chatKeyHint = "接口地址来源已变化，请重新填写该服务商的 API Key"
        }
        if (newOrigin != null) chatOrigin = newOrigin
        chatBaseUrl = next
    }

    fun updateEmbedBaseUrl(next: String) {
        val newOrigin = originKey(next)
        if (newOrigin != null && embedOrigin != null && newOrigin != embedOrigin && embedApiKey.isNotBlank()) {
            embedApiKey = ""
            embedKeyHint = "接口地址来源已变化，请重新填写该服务商的 API Key"
        }
        if (newOrigin != null) embedOrigin = newOrigin
        embedBaseUrl = next
    }

    fun selectChatProvider(providerId: String) {
        val base = aiPresetBaseUrl(providerId)
        chatProvider = providerId
        if (base.isNotEmpty()) {
            val newOrigin = originKey(base)
            if (newOrigin != chatOrigin && chatApiKey.isNotBlank()) {
                chatApiKey = ""
                chatKeyHint = "接口地址来源已变化，请重新填写该服务商的 API Key"
            }
            if (newOrigin != null) chatOrigin = newOrigin
            chatBaseUrl = base
        }
    }

    fun selectEmbedProvider(providerId: String) {
        val base = aiPresetBaseUrl(providerId)
        embedProvider = providerId
        if (base.isNotEmpty()) {
            val newOrigin = originKey(base)
            if (newOrigin != embedOrigin && embedApiKey.isNotBlank()) {
                embedApiKey = ""
                embedKeyHint = "接口地址来源已变化，请重新填写该服务商的 API Key"
            }
            if (newOrigin != null) embedOrigin = newOrigin
            embedBaseUrl = base
        }
    }

    fun fetchChatModels() {
        chatFetching = true
        chatFetchMessage = "正在拉取模型列表..."
        chatModels = emptyList()
        scope.launch {
            val result = services.aiConfigRepository.fetchModels(
                chatBaseUrl.trim().trimEnd('/'),
                chatApiKey,
            )
            chatFetching = false
            result.onSuccess { models ->
                chatModels = models
                chatFetchMessage = "已获取 ${models.size} 个模型，点击下方选择："
            }.onFailure { error ->
                chatFetchMessage = "拉取失败: ${sanitizeError(error.message, chatApiKey)}"
            }
        }
    }

    fun fetchEmbedModels() {
        embedFetching = true
        embedFetchMessage = "正在拉取模型列表..."
        embedModels = emptyList()
        val base = if (embedReuse) chatBaseUrl else embedBaseUrl
        val key = if (embedReuse) chatApiKey else embedApiKey
        scope.launch {
            val result = services.aiConfigRepository.fetchModels(base, key)
            embedFetching = false
            result.onSuccess { models ->
                embedModels = models
                embedFetchMessage = "已获取 ${models.size} 个模型，点击下方选择："
            }.onFailure { error ->
                embedFetchMessage = "拉取失败: ${sanitizeError(error.message, key)}"
            }
        }
    }

    DisposableEffect(Unit) {
        val window = (view.context as? Activity)?.window
        val hadSecure = window?.attributes?.flags
            ?.and(WindowManager.LayoutParams.FLAG_SECURE) != 0
        if (window != null && !hadSecure) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (window != null && !hadSecure) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    LaunchedEffect(accountKey) {
        services.embeddingManager.refreshStats(accountKey)
    }

    suspend fun buildAndSave(showMessage: Boolean = true): Boolean {
        val next = AiConfig(
            chat = AiProviderConfig(
                provider = chatProvider.trim(),
                baseUrl = chatBaseUrl.trim().trimEnd('/'),
                apiKey = chatApiKey.trim(),
                model = chatModel.trim(),
            ),
            embedding = AiProviderConfig(
                provider = embedProvider.trim(),
                baseUrl = embedBaseUrl.trim().trimEnd('/'),
                apiKey = embedApiKey.trim(),
                model = embedModel.trim(),
            ),
            embedReuseChatKey = embedReuse,
            embedImages = embedImages,
            polishPresets = config.effectivePolishPresets(),
        )
        val ok = services.aiConfigRepository.save(next)
        if (showMessage) {
            snackbarHostState.showSnackbar(if (ok) "AI 配置已保存" else "保存 AI 配置失败，请重试")
        }
        return ok
    }

    SettingsSubpageScaffold(
        title = "AI 助手",
        onBack = onBack,
        snackbarHostState = snackbarHostState,
    ) { innerPadding, scrollConnection ->
        SettingsLazyColumn(innerPadding, scrollConnection = scrollConnection) {
            item(key = "ai-chat") {
                SettingsSectionTitle("对话模型（OpenAI 兼容接口）")
                SettingsPreferenceCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SettingsHint("用于 AI 标签建议、Markdown 排版、多风格润色与图片描述；笔记内容会发送给所填服务商。API Key 加密存储，本页已禁用截屏。")
                        if (keyStatus.chatKeyDecryptFailed) {
                            Text(
                                text = "已保存的 API Key 无法解密（系统密钥库可能已重置），请重新填写；未填写时保存会保留原密文。",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                    }
                    OverlayDropdownPreference(
                        items = AI_PROVIDER_PRESETS.map { it.name },
                        selectedIndex = AI_PROVIDER_PRESETS.indexOfFirst { it.id == chatProvider }.coerceAtLeast(0),
                        onSelectedIndexChange = { index ->
                            AI_PROVIDER_PRESETS.getOrNull(index)?.let { selectChatProvider(it.id) }
                        },
                        title = "服务商",
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SettingsTextField(
                            value = chatBaseUrl,
                            onValueChange = { updateChatBaseUrl(it) },
                            placeholder = "API Base URL",
                        )
                        SettingsSecretField(
                            value = chatApiKey,
                            onValueChange = {
                                chatApiKey = it
                                if (it.isNotBlank()) chatKeyHint = ""
                            },
                            placeholder = "API Key",
                            visible = showChatKey,
                            trailingIcon = {
                                ReMemosIconButton(
                                    symbol = if (showChatKey) MiuixIcons.Symbol.Hide else MiuixIcons.Symbol.Show,
                                    contentDescription = stringResource(
                                        if (showChatKey) R.string.ai_hide_chat_key else R.string.ai_show_chat_key,
                                    ),
                                    iconSize = 20.dp,
                                    onClick = { showChatKey = !showChatKey },
                                )
                            },
                        )
                        if (chatKeyHint.isNotBlank()) {
                            Text(
                                text = chatKeyHint,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                        SettingsTextField(
                            value = chatModel,
                            onValueChange = { chatModel = it },
                            placeholder = "默认对话模型",
                            trailingIcon = {
                                if (chatFetching) {
                                    Box(
                                        modifier = Modifier.size(40.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    ReMemosIconButton(
                                        symbol = MiuixIcons.Symbol.Refresh,
                                        contentDescription = stringResource(R.string.ai_fetch_models),
                                        iconSize = 20.dp,
                                        onClick = { fetchChatModels() },
                                    )
                                }
                            },
                        )
                        if (chatFetchMessage.isNotBlank()) {
                            SettingsHint(chatFetchMessage)
                        }
                        if (chatModels.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                for (model in chatModels) {
                                    SettingsActionPill(
                                        label = model,
                                        selected = chatModel == model,
                                        onClick = { chatModel = model },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "ai-embedding") {
                SettingsSectionTitle("Embedding 向量模型与语义搜索")
                SettingsPreferenceCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SettingsHint("使用 OpenAI /embeddings 接口自动适配返回维度；配置后会自动发送新增和修改的笔记内容。")
                        if (keyStatus.embeddingKeyDecryptFailed) {
                            Text(
                                text = "已保存的 Embedding API Key 无法解密（系统密钥库可能已重置），请重新填写；未填写时保存会保留原密文。",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                    }
                    SwitchPreference(
                        title = "复用对话模型的接口地址与 API Key",
                        summary = "关闭后可为 Embedding 单独指定供应商与密钥",
                        checked = embedReuse,
                        onCheckedChange = { embedReuse = it },
                    )
                    OverlayDropdownPreference(
                        items = AI_PROVIDER_PRESETS.map { it.name },
                        selectedIndex = AI_PROVIDER_PRESETS.indexOfFirst { it.id == embedProvider }.coerceAtLeast(0),
                        onSelectedIndexChange = { index ->
                            AI_PROVIDER_PRESETS.getOrNull(index)?.let { selectEmbedProvider(it.id) }
                        },
                        title = "服务商",
                        enabled = !embedReuse,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SettingsTextField(
                            value = embedBaseUrl,
                            onValueChange = { updateEmbedBaseUrl(it) },
                            placeholder = "Embedding Base URL",
                            enabled = !embedReuse,
                        )
                        SettingsSecretField(
                            value = embedApiKey,
                            onValueChange = {
                                embedApiKey = it
                                if (it.isNotBlank()) embedKeyHint = ""
                            },
                            placeholder = "Embedding API Key",
                            visible = showEmbedKey,
                            enabled = !embedReuse,
                            trailingIcon = {
                                ReMemosIconButton(
                                    symbol = if (showEmbedKey) MiuixIcons.Symbol.Hide else MiuixIcons.Symbol.Show,
                                    contentDescription = stringResource(
                                        if (showEmbedKey) R.string.ai_hide_embed_key else R.string.ai_show_embed_key,
                                    ),
                                    iconSize = 20.dp,
                                    enabled = !embedReuse,
                                    onClick = { showEmbedKey = !showEmbedKey },
                                )
                            },
                        )
                        if (embedKeyHint.isNotBlank()) {
                            Text(
                                text = embedKeyHint,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                        SettingsTextField(
                            value = embedModel,
                            onValueChange = { embedModel = it },
                            placeholder = "Embedding 模型",
                            trailingIcon = {
                                if (embedFetching) {
                                    Box(
                                        modifier = Modifier.size(40.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    ReMemosIconButton(
                                        symbol = MiuixIcons.Symbol.Refresh,
                                        contentDescription = stringResource(R.string.ai_fetch_models),
                                        iconSize = 20.dp,
                                        onClick = { fetchEmbedModels() },
                                    )
                                }
                            },
                        )
                        if (embedFetchMessage.isNotBlank()) {
                            SettingsHint(embedFetchMessage)
                        }
                        if (embedModels.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                for (model in embedModels) {
                                    SettingsActionPill(
                                        label = model,
                                        selected = embedModel == model,
                                        onClick = { embedModel = model },
                                    )
                                }
                            }
                        }
                    }
                    SwitchPreference(
                        title = "嵌入附件图片内容（可选）",
                        summary = "开启后会下载图片并发送给支持视觉的对话模型生成描述；不支持时回退为文件名",
                        checked = embedImages,
                        onCheckedChange = { embedImages = it },
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            text = "保存 AI 配置",
                            onClick = {
                                scope.launch {
                                    if (buildAndSave(showMessage = true)) {
                                        services.embeddingManager.refreshStats(accountKey)
                                        services.embeddingManager.scheduleAuto(accountKey)
                                    }
                                }
                            },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            item(key = "ai-vector-store") {
                SettingsSectionTitle("本地向量库")
                SettingsPreferenceCard {
                    val stats = embedState.stats
                    val statsLine = if (stats.count > 0) {
                        "已索引 ${stats.count} 条笔记 · 向量维度 ${stats.dimension} · 模型 ${stats.model}"
                    } else {
                        "当前向量库为空"
                    }
                    BasicComponent(
                        title = "向量库状态",
                        summary = statsLine,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (embedState.progress.isNotBlank()) {
                            SettingsHint(embedState.progress)
                        }
                        embedState.lastError?.let { error ->
                            Text(
                                text = error,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                        embedState.lastMessage?.let { message ->
                            SettingsHint(message)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TextButton(
                                text = if (embedState.busy) "嵌入中..." else "增量嵌入新笔记",
                                enabled = !embedState.busy,
                                onClick = {
                                    scope.launch {
                                        if (buildAndSave(showMessage = false)) {
                                            val result = services.embeddingManager.startIncremental(
                                                accountKey = accountKey,
                                                forceAll = false,
                                                auto = false,
                                            )
                                            if (result is com.brycewg.rememos.data.embedding.EmbeddingStart.NotConfigured) {
                                                snackbarHostState.showSnackbar("请先配置 Embedding 模型与地址")
                                            }
                                        } else {
                                            snackbarHostState.showSnackbar("保存 AI 配置失败，请重试")
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                text = "重新嵌入全部",
                                enabled = !embedState.busy,
                                onClick = {
                                    scope.launch {
                                        if (buildAndSave(showMessage = false)) {
                                            pendingRebuildCount = services.embeddingManager.countEmbeddable(accountKey)
                                        } else {
                                            snackbarHostState.showSnackbar("保存 AI 配置失败，请重试")
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(
                                text = "清除向量库",
                                enabled = !embedState.busy,
                                onClick = {
                                    scope.launch {
                                        services.embeddingManager.refreshStats(accountKey)
                                        pendingClearCount = services.embeddingManager.state.value.stats.count
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            if (embedState.busy) {
                                TextButton(
                                    text = "取消",
                                    onClick = { services.embeddingManager.cancelCurrent() },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "ai-presets") {
                SettingsSectionTitle("AI 润色预设（Prompt 模板）")
                SettingsCard {
                    SettingsHint("在编辑器点击「AI 润色」即可一键触发对应风格，自动保留 #标签、链接与代码块。")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "共 ${config.effectivePolishPresets().size} 套预设",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        ReMemosIconButton(
                            symbol = MiuixIcons.Symbol.Reset,
                            contentDescription = stringResource(R.string.ai_restore_presets),
                            onClick = {
                                scope.launch {
                                    val ok = services.aiConfigRepository.savePolishPresets(defaultPolishPresets())
                                    snackbarHostState.showSnackbar(
                                        if (ok) "已恢复默认润色预设" else "保存润色预设失败",
                                    )
                                }
                            },
                        )
                    }
                    val presets = config.effectivePolishPresets()
                    for (preset in presets) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = preset.name,
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    ReMemosIconButton(
                                        symbol = MiuixIcons.Symbol.Edit,
                                        contentDescription = stringResource(R.string.ai_edit_preset),
                                        iconSize = 20.dp,
                                        onClick = {
                                            editingPresetId = preset.id
                                            presetNameInput = preset.name
                                            presetPromptInput = preset.prompt
                                        },
                                    )
                                    if (presets.size > 1) {
                                        ReMemosIconButton(
                                            symbol = MiuixIcons.Symbol.Delete,
                                            contentDescription = stringResource(R.string.ai_delete_preset),
                                            iconSize = 20.dp,
                                            tint = MiuixTheme.colorScheme.error,
                                            onClick = {
                                                scope.launch {
                                                    val next = presets.filterNot { it.id == preset.id }
                                                    val ok = services.aiConfigRepository.savePolishPresets(next)
                                                    if (!ok) {
                                                        snackbarHostState.showSnackbar("保存润色预设失败")
                                                    }
                                                    if (editingPresetId == preset.id) {
                                                        editingPresetId = ""
                                                        presetNameInput = ""
                                                        presetPromptInput = ""
                                                    }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                            SettingsHint(preset.prompt)
                        }
                    }
                    SettingsHint(if (editingPresetId.isBlank()) "新增润色预设" else "编辑润色预设")
                    SettingsTextField(
                        value = presetNameInput,
                        onValueChange = { presetNameInput = it },
                        placeholder = "预设名称",
                    )
                    SettingsTextField(
                        value = presetPromptInput,
                        onValueChange = { presetPromptInput = it },
                        placeholder = "润色要求（Prompt）",
                        multiline = true,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (editingPresetId.isNotBlank()) {
                            TextButton(
                                text = "取消编辑",
                                onClick = {
                                    editingPresetId = ""
                                    presetNameInput = ""
                                    presetPromptInput = ""
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        TextButton(
                            text = if (editingPresetId.isBlank()) "新增预设" else "保存修改",
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val name = presetNameInput.trim()
                                val prompt = presetPromptInput.trim()
                                if (name.isEmpty() || prompt.isEmpty()) {
                                    scope.launch { snackbarHostState.showSnackbar("请填写预设名称和润色 Prompt") }
                                    return@TextButton
                                }
                                scope.launch {
                                    val current = services.aiConfigRepository.current().effectivePolishPresets()
                                    val next = if (editingPresetId.isNotBlank()) {
                                        current.map { preset ->
                                            if (preset.id == editingPresetId) {
                                                preset.copy(name = name, prompt = prompt)
                                            } else {
                                                preset
                                            }
                                        }
                                    } else {
                                        current + PolishPreset(
                                            id = "custom-${System.currentTimeMillis()}",
                                            name = name,
                                            prompt = prompt,
                                        )
                                    }
                                    val ok = services.aiConfigRepository.savePolishPresets(next)
                                    if (ok) {
                                        editingPresetId = ""
                                        presetNameInput = ""
                                        presetPromptInput = ""
                                        snackbarHostState.showSnackbar("润色预设已保存")
                                    } else {
                                        snackbarHostState.showSnackbar("保存润色预设失败")
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    val rebuildCount = pendingRebuildCount
    OverlayDialog(
        show = rebuildCount != null,
        title = "重新嵌入全部笔记？",
        summary = "将重新为 $rebuildCount 条笔记生成向量索引，过程中可随时取消；完成后将替换原向量。",
        onDismissRequest = { pendingRebuildCount = null },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            TextButton(
                text = "取消",
                onClick = { pendingRebuildCount = null },
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "确认重新嵌入",
                onClick = {
                    pendingRebuildCount = null
                    scope.launch {
                        services.embeddingManager.startIncremental(accountKey, forceAll = true, auto = false)
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
    }

    val clearCount = pendingClearCount
    OverlayDialog(
        show = clearCount != null,
        title = "清除本地向量库？",
        summary = "将删除当前账号的 $clearCount 条向量索引，语义搜索需重新嵌入后才能使用。",
        onDismissRequest = { pendingClearCount = null },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            TextButton(
                text = "取消",
                onClick = { pendingClearCount = null },
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "确认清除",
                onClick = {
                    pendingClearCount = null
                    if (!services.embeddingManager.clear(accountKey)) {
                        scope.launch { snackbarHostState.showSnackbar("当前正在嵌入中，请稍后再清除") }
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SettingsTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    multiline: Boolean = false,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    val state = rememberTextFieldState(value)
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    LaunchedEffect(value) {
        if (state.text.toString() != value) {
            state.edit {
                replace(0, length, value)
                selection = TextRange(value.length)
            }
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collectLatest { text ->
            if (text != latestValue) latestOnValueChange(text)
        }
    }
    ReMemosTextField(
        state = state,
        placeholder = placeholder,
        modifier = modifier,
        enabled = enabled,
        singleLine = !multiline,
        minLines = if (multiline) 3 else 1,
        trailingIcon = trailingIcon,
    )
}

@Composable
private fun SettingsSecretField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    visible: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    val state = remember { TextFieldState(value) }
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    LaunchedEffect(value) {
        if (state.text.toString() != value) {
            state.edit {
                replace(0, length, value)
                selection = TextRange(value.length)
            }
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collectLatest { text ->
            if (text != latestValue) latestOnValueChange(text)
        }
    }
    val maskTransformation = remember(visible) {
        if (visible) {
            null
        } else {
            OutputTransformation {
                val currentLength = length
                if (currentLength > 0) {
                    replace(0, currentLength, "•".repeat(currentLength))
                }
            }
        }
    }
    ReMemosTextField(
        state = state,
        placeholder = placeholder,
        modifier = modifier,
        enabled = enabled,
        outputTransformation = maskTransformation,
        trailingIcon = trailingIcon,
    )
}

private fun originKey(raw: String): String? {
    val uri = try {
        URI(raw.trim())
    } catch (_: Exception) {
        return null
    }
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    val port = when {
        uri.port != -1 -> uri.port
        scheme == "https" -> 443
        else -> 80
    }
    return "$scheme://$host:$port"
}
