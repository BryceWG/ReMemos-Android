package com.brycewg.rememos.domain.model

import kotlinx.serialization.Serializable

/** One OpenAI-compatible provider preset, matching desktop `internal/ai.Presets`. */
data class AiProviderPreset(
    val id: String,
    val name: String,
    val baseUrl: String,
)

val AI_PROVIDER_PRESETS: List<AiProviderPreset> = listOf(
    AiProviderPreset("openai", "OpenAI", "https://api.openai.com/v1"),
    AiProviderPreset("deepseek", "DeepSeek", "https://api.deepseek.com/v1"),
    AiProviderPreset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1"),
    AiProviderPreset("siliconflow", "硅基流动", "https://api.siliconflow.cn/v1"),
    AiProviderPreset(
        "gemini",
        "Gemini (OpenAI)",
        "https://generativelanguage.googleapis.com/v1beta/openai",
    ),
    AiProviderPreset("ollama", "Ollama (本地)", "http://localhost:11434/v1"),
    AiProviderPreset("custom", "自定义", ""),
)

fun aiPresetBaseUrl(id: String): String =
    AI_PROVIDER_PRESETS.firstOrNull { it.id == id }?.baseUrl.orEmpty()

@Serializable
data class PolishPreset(
    val id: String,
    val name: String,
    val prompt: String,
)

fun defaultPolishPresets(): List<PolishPreset> = listOf(
    PolishPreset(
        id = "smooth",
        name = "流畅自然",
        prompt = "润色文字使表达更通顺自然、逻辑衔接更流畅，消除语病与重复啰嗦，保持原本的观点、语气和语言不变。",
    ),
    PolishPreset(
        id = "concise",
        name = "精炼简洁",
        prompt = "精简冗余词句，提炼核心信息，让表达更干练清晰、直击重点，不丢失关键事实与细节。",
    ),
    PolishPreset(
        id = "formal",
        name = "书面专业",
        prompt = "将口语化或零散的表达转化为得体、清晰、有条理的书面专业风格，适合文档沉淀、工作汇报或对外分享。",
    ),
    PolishPreset(
        id = "warm",
        name = "温柔叙事",
        prompt = "保留真诚克制的个人随笔质感，让句式更有节奏与画面感，避免过度浮夸或辞藻堆砌。",
    ),
    PolishPreset(
        id = "english",
        name = "地道英文",
        prompt = "将内容润色或改写为自然地道的现代英文表达，兼顾准确度、简洁度与可读性。",
    ),
)

data class AiProviderConfig(
    val provider: String = "openai",
    val baseUrl: String = "https://api.openai.com/v1",
    val apiKey: String = "",
    val model: String = "",
)

data class AiConfig(
    val chat: AiProviderConfig = AiProviderConfig(),
    val embedding: AiProviderConfig = AiProviderConfig(),
    val embedReuseChatKey: Boolean = true,
    val embedImages: Boolean = false,
    val polishPresets: List<PolishPreset> = defaultPolishPresets(),
) {
    val effectiveEmbedBaseUrl: String
        get() = normalizeAiBaseUrl(if (embedReuseChatKey) chat.baseUrl else embedding.baseUrl)

    val effectiveEmbedApiKey: String
        get() = (if (embedReuseChatKey) chat.apiKey else embedding.apiKey).trim()

    val chatConfigured: Boolean
        get() = normalizeAiBaseUrl(chat.baseUrl).isNotEmpty() && chat.model.trim().isNotEmpty()

    val embedConfigured: Boolean
        get() = effectiveEmbedBaseUrl.isNotEmpty() && embedding.model.trim().isNotEmpty()

    fun effectivePolishPresets(): List<PolishPreset> =
        normalizePolishPresets(polishPresets)

    fun effectiveEmbeddingModel(): String = embedding.model.trim()
}

/** Non-secret AI settings persisted in DataStore. API keys are kept encrypted separately. */
@Serializable
data class AiConfigPublic(
    val chatProvider: String = "openai",
    val chatBaseUrl: String = "https://api.openai.com/v1",
    val chatModel: String = "",
    val embeddingProvider: String = "openai",
    val embeddingBaseUrl: String = "https://api.openai.com/v1",
    val embeddingModel: String = "",
    val embedReuseChatKey: Boolean = true,
    val embedImages: Boolean = false,
    val polishPresets: List<PolishPreset> = defaultPolishPresets(),
) {
    fun toAiConfig(chatKey: String, embedKey: String): AiConfig = AiConfig(
        chat = AiProviderConfig(
            provider = chatProvider.ifBlank { "openai" },
            baseUrl = normalizeAiBaseUrl(chatBaseUrl),
            apiKey = chatKey.trim(),
            model = chatModel.trim(),
        ),
        embedding = AiProviderConfig(
            provider = embeddingProvider.ifBlank { "openai" },
            baseUrl = normalizeAiBaseUrl(embeddingBaseUrl),
            apiKey = embedKey.trim(),
            model = embeddingModel.trim(),
        ),
        embedReuseChatKey = embedReuseChatKey,
        embedImages = embedImages,
        polishPresets = normalizePolishPresets(polishPresets),
    )

    companion object {
        fun from(config: AiConfig): AiConfigPublic = AiConfigPublic(
            chatProvider = config.chat.provider.trim().ifBlank { "openai" },
            chatBaseUrl = normalizeAiBaseUrl(config.chat.baseUrl),
            chatModel = config.chat.model.trim(),
            embeddingProvider = config.embedding.provider.trim().ifBlank { "openai" },
            embeddingBaseUrl = normalizeAiBaseUrl(config.embedding.baseUrl),
            embeddingModel = config.embedding.model.trim(),
            embedReuseChatKey = config.embedReuseChatKey,
            embedImages = config.embedImages,
            polishPresets = normalizePolishPresets(config.polishPresets),
        )
    }
}

fun normalizeAiBaseUrl(raw: String): String = raw.trim().trimEnd('/')

fun normalizePolishPresets(raw: List<PolishPreset>): List<PolishPreset> {
    val out = mutableListOf<PolishPreset>()
    val seen = mutableSetOf<String>()
    raw.forEachIndexed { index, preset ->
        val name = preset.name.trim()
        val prompt = preset.prompt.trim()
        if (name.isEmpty() || prompt.isEmpty()) return@forEachIndexed
        var id = preset.id.trim()
        if (id.isEmpty() || !seen.add(id)) {
            id = "preset-${index + 1}"
            while (!seen.add(id)) id = "$id-${index + 1}"
        }
        out += PolishPreset(id = id, name = name, prompt = prompt)
    }
    return out.ifEmpty { defaultPolishPresets() }
}
