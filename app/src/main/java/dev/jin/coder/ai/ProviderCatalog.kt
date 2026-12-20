package dev.jin.coder.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class ProviderProtocol {
    OPENAI_COMPATIBLE,
    ANTHROPIC,
    GITHUB_COPILOT,
    FIREBASE_PLACEHOLDER,
    OPENCODE_FREE,
    BANSOS
}

data class ModelLimitOverride(
    val contextTokens: Int? = null,
    val maxOutputTokens: Int? = null
)

data class OpenCodeModel(
    val id: String,
    val displayName: String,
    val providerId: String,
    val isFree: Boolean,
    val supportsTools: Boolean = true,
    val contextTokens: Int = 128_000,
    val maxOutputTokens: Int = 16_384,
    val contextWindow: String = ProviderCatalog.formatContextWindow(contextTokens),
    val badge: String = if (isFree) "FREE" else "API",
    val usesResponsesApi: Boolean = false,
    val apiBaseUrl: String? = null,
    val supportsReasoningEffort: Boolean = false
)

object ModelReasoningEffort {
    const val AUTO = "auto"
    const val MINIMAL = "minimal"
    const val LOW = "low"
    const val MEDIUM = "medium"
    const val HIGH = "high"
    const val XHIGH = "xhigh"
    val options = listOf(AUTO, MINIMAL, LOW, MEDIUM, HIGH, XHIGH)

    fun normalize(value: String?): String = value?.trim()?.lowercase()
        ?.takeIf { it in options } ?: AUTO
}

data class OpenCodeProvider(
    val id: String,
    val name: String,
    val subtitle: String,
    val defaultBaseUrl: String,
    val protocol: ProviderProtocol,
    val requiresApiKey: Boolean,
    val hasFreeModels: Boolean,
    val modelsEndpointPath: String? = "/models",
    val models: List<OpenCodeModel>
)

private data class ModelsDevEntry(
    val contextTokens: Int,
    val maxOutputTokens: Int,
    val displayName: String?
)

object ProviderCatalog {

    private val modelsDevCache = ConcurrentHashMap<String, ModelsDevEntry>()
    @Volatile
    private var modelsDevFetched = false

    fun formatContextWindow(tokens: Int): String {
        return when {
            tokens <= 0 -> "128K"
            tokens >= 1_000_000 -> {
                if (tokens <= 1_055_000) "1M"
                else String.format(Locale.US, "%.1fM", tokens / 1_000_000.0).replace(".0M", "M")
            }
            tokens == 262_144 -> "256K"
            tokens == 131_072 -> "128K"
            tokens == 65_536 -> "64K"
            tokens == 32_768 -> "32K"
            tokens == 16_384 -> "16K"
            tokens >= 1_000 -> "${(tokens + 500) / 1_000}K"
            else -> "$tokens"
        }
    }

    val defaultProviders: List<OpenCodeProvider> = listOf(
        OpenCodeProvider(
            id = "bansos",
            name = "Bansos (pi-bansos)",
            subtitle = "Modelos gratuitos sin API key de OpenCode Zen + KiloCode Gateway con fallback automático",
            defaultBaseUrl = "https://opencode.ai/inference/v1",
            protocol = ProviderProtocol.BANSOS,
            requiresApiKey = false,
            hasFreeModels = true,
            modelsEndpointPath = "/models",
            models = listOf(
                // 11 Modelos OpenCode Zen (v3 wire)
                OpenCodeModel(
                    id = "deepseek-v4.1-flash-free",
                    displayName = "DeepSeek Flash Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 200_000,
                    maxOutputTokens = 32_000
                ),
                OpenCodeModel(
                    id = "big-pickle",
                    displayName = "Big Pickle Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 200_000,
                    maxOutputTokens = 32_000
                ),
                OpenCodeModel(
                    id = "mimo-v2.6-flash-free",
                    displayName = "MiMo Flash Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 200_000,
                    maxOutputTokens = 32_000
                ),
                OpenCodeModel(
                    id = "flint-v1.1-free",
                    displayName = "Flint 1.1 Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 262_144,
                    maxOutputTokens = 262_144
                ),
                OpenCodeModel(
                    id = "hy4-flash-free",
                    displayName = "Hy4 Flash Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 1_048_576,
                    maxOutputTokens = 65_536
                ),
                OpenCodeModel(
                    id = "iceman-free",
                    displayName = "Iceman Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 262_144,
                    maxOutputTokens = 131_072
                ),
                OpenCodeModel(
                    id = "muse-ember-1.1-free",
                    displayName = "Muse Ember 1.1 Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 1_048_576,
                    maxOutputTokens = 270_000
                ),
                OpenCodeModel(
                    id = "nemotron-3.5-lightning-free",
                    displayName = "Nemotron 3.5 Lightning Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 262_144,
                    maxOutputTokens = 262_144
                ),
                OpenCodeModel(
                    id = "nemotron-3.5-super-vl-free",
                    displayName = "Nemotron 3.5 Super VL Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 1_048_576,
                    maxOutputTokens = 131_072
                ),
                OpenCodeModel(
                    id = "seaglass-alpha-free",
                    displayName = "Seaglass Alpha Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 1_048_576,
                    maxOutputTokens = 131_072
                ),
                OpenCodeModel(
                    id = "subq-savant-1.4-free",
                    displayName = "SubQ Savant 1.4 Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 4_194_304,
                    maxOutputTokens = 4_194_304
                ),
                // 11 Modelos KiloCode Gateway (keyless free lane)
                OpenCodeModel(
                    id = "kilo-auto/free",
                    displayName = "Kilo Auto Free (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 256_000,
                    maxOutputTokens = 32_768
                ),
                OpenCodeModel(
                    id = "meta/muse-ember-1.1:free",
                    displayName = "Muse Ember 1.1 Free (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 1_048_576,
                    maxOutputTokens = 524_288
                ),
                OpenCodeModel(
                    id = "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
                    displayName = "Nemotron 3 Nano Omni Free (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 256_000,
                    maxOutputTokens = 65_536
                ),
                OpenCodeModel(
                    id = "nvidia/nemotron-3-ultra-550b-a55b:free",
                    displayName = "Nemotron 3 Ultra Free (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 1_048_576,
                    maxOutputTokens = 65_536
                ),
                OpenCodeModel(
                    id = "nvidia/nemotron-3.5-lightning:free",
                    displayName = "Nemotron 3.5 Lightning Free (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 1_048_576,
                    maxOutputTokens = 65_536
                ),
                OpenCodeModel(
                    id = "nvidia/nemotron-3.5-super-vl:free",
                    displayName = "Nemotron 3.5 Super VL Free (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 1_048_576,
                    maxOutputTokens = 131_072
                ),
                OpenCodeModel(
                    id = "openrouter/free",
                    displayName = "OpenRouter Free Auto (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 200_000,
                    maxOutputTokens = 65_536
                ),
                OpenCodeModel(
                    id = "recursive/flint-v1.1:free",
                    displayName = "Flint 1.1 Free (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 262_144,
                    maxOutputTokens = 235_000
                ),
                OpenCodeModel(
                    id = "reflection/beam-contributor",
                    displayName = "Beam 1.0 Contributor (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 1_048_576,
                    maxOutputTokens = 131_072
                ),
                OpenCodeModel(
                    id = "stealth/glyph-cluster",
                    displayName = "Glyph Cluster (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 256_000,
                    maxOutputTokens = 256_000
                ),
                OpenCodeModel(
                    id = "liquid/lfm-3-1.7b:free",
                    displayName = "LFM 3 1.7B Free (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 262_144,
                    maxOutputTokens = 8_192
                )
            )
        ),
        OpenCodeProvider(
            id = "opencode_zen",
            name = "OpenCode Zen",
            subtitle = "Gateway oficial de OpenCode con modelos gratuitos rotativos",
            defaultBaseUrl = "https://opencode.ai/zen/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            requiresApiKey = false,
            hasFreeModels = true,
            modelsEndpointPath = "/models",
            models = listOf(
                OpenCodeModel(
                    id = "deepseek-v4.1-flash-free",
                    displayName = "DeepSeek Flash Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 32_768,
                    apiBaseUrl = "https://opencode.ai/inference/openai/v1"
                ),
                OpenCodeModel(
                    id = "big-pickle",
                    displayName = "Big Pickle Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 200_000,
                    maxOutputTokens = 32_000,
                    apiBaseUrl = "https://opencode.ai/inference/openai/v1"
                ),
                OpenCodeModel(
                    id = "mimo-v2.6-flash-free",
                    displayName = "MiMo Flash Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 262_144,
                    maxOutputTokens = 32_768,
                    apiBaseUrl = "https://opencode.ai/inference/openai/v1"
                ),
                OpenCodeModel(
                    id = "flint-v1.1-free",
                    displayName = "Flint v1.1 Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 200_000,
                    maxOutputTokens = 32_768,
                    apiBaseUrl = "https://opencode.ai/inference/openai/v1"
                ),
                OpenCodeModel(
                    id = "nemotron-3.5-super-vl-free",
                    displayName = "Nemotron 3.5 Super VL Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 262_144,
                    maxOutputTokens = 32_768,
                    apiBaseUrl = "https://opencode.ai/inference/openai/v1"
                ),
                OpenCodeModel(
                    id = "nemotron-3.5-lightning-free",
                    displayName = "Nemotron 3.5 Lightning Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 262_144,
                    maxOutputTokens = 32_768,
                    apiBaseUrl = "https://opencode.ai/inference/openai/v1"
                ),
                OpenCodeModel(
                    id = "iceman-free",
                    displayName = "Iceman Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 200_000,
                    maxOutputTokens = 32_768,
                    apiBaseUrl = "https://opencode.ai/inference/openai/v1"
                ),
                OpenCodeModel(
                    id = "hy4-flash-free",
                    displayName = "HY4 Flash Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 200_000,
                    maxOutputTokens = 32_768,
                    apiBaseUrl = "https://opencode.ai/inference/openai/v1"
                ),
                OpenCodeModel(
                    id = "muse-ember-1.1-free",
                    displayName = "Muse Ember 1.1 Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 32_768,
                    usesResponsesApi = true,
                    apiBaseUrl = "https://opencode.ai/inference/openai/v1",
                    supportsReasoningEffort = true
                ),
                OpenCodeModel(
                    id = "subq-savant-1.4-free",
                    displayName = "SubQ Savant 1.4 Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 32_768,
                    usesResponsesApi = true,
                    apiBaseUrl = "https://opencode.ai/inference/openai/v1",
                    supportsReasoningEffort = true
                ),
                OpenCodeModel(
                    id = "nemotron-3-ultra-free",
                    displayName = "Nemotron 3 Ultra Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 1_048_576,
                    maxOutputTokens = 32_768
                ),
                OpenCodeModel(
                    id = "gpt-5-nano",
                    displayName = "GPT-5 Nano Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 400_000,
                    maxOutputTokens = 128_000,
                    supportsReasoningEffort = true
                ),
                OpenCodeModel(
                    id = "kimi-k2.5-free",
                    displayName = "Kimi K2.5 Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 262_144,
                    maxOutputTokens = 32_768
                ),
                OpenCodeModel(
                    id = "minimax-m2.5-free",
                    displayName = "MiniMax M2.5 Free",
                    providerId = "opencode_zen",
                    isFree = true,
                    contextTokens = 204_800,
                    maxOutputTokens = 32_768
                )
            )
        ),
        OpenCodeProvider(
            id = "openrouter",
            name = "OpenRouter",
            subtitle = "Modelos :free (Qwen3 Coder, DeepSeek, Llama) y catálogo completo",
            defaultBaseUrl = "https://openrouter.ai/api/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            requiresApiKey = true,
            hasFreeModels = true,
            modelsEndpointPath = "/models",
            models = listOf(
                OpenCodeModel(
                    id = "qwen/qwen3-coder:free",
                    displayName = "Qwen3 Coder (:free)",
                    providerId = "openrouter",
                    isFree = true,
                    contextTokens = 262_144,
                    maxOutputTokens = 32_768
                ),
                OpenCodeModel(
                    id = "deepseek/deepseek-r1:free",
                    displayName = "DeepSeek R1 (:free)",
                    providerId = "openrouter",
                    isFree = true,
                    contextTokens = 163_840,
                    maxOutputTokens = 16_384
                ),
                OpenCodeModel(
                    id = "deepseek/deepseek-chat-v3-0324:free",
                    displayName = "DeepSeek V3 0324 (:free)",
                    providerId = "openrouter",
                    isFree = true,
                    contextTokens = 163_840,
                    maxOutputTokens = 16_384
                ),
                OpenCodeModel(
                    id = "meta-llama/llama-3.3-70b-instruct:free",
                    displayName = "Llama 3.3 70B (:free)",
                    providerId = "openrouter",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 16_384
                ),
                OpenCodeModel(
                    id = "mistralai/devstral-small:free",
                    displayName = "Devstral Small (:free)",
                    providerId = "openrouter",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 32_768
                ),
                OpenCodeModel(
                    id = "qwen/qwen-2.5-coder-32b-instruct:free",
                    displayName = "Qwen 2.5 Coder 32B (:free)",
                    providerId = "openrouter",
                    isFree = true,
                    contextTokens = 32_768,
                    maxOutputTokens = 8_192
                )
            )
        ),
        OpenCodeProvider(
            id = "groq",
            name = "Groq",
            subtitle = "Inferencia ultrarrápida con tier gratuito",
            defaultBaseUrl = "https://api.groq.com/openai/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            requiresApiKey = true,
            hasFreeModels = true,
            modelsEndpointPath = "/models",
            models = listOf(
                OpenCodeModel(
                    id = "llama-3.3-70b-versatile",
                    displayName = "Llama 3.3 70B Versatile",
                    providerId = "groq",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 32_768
                ),
                OpenCodeModel(
                    id = "qwen-qwq-32b",
                    displayName = "Qwen QwQ 32B",
                    providerId = "groq",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 16_384
                ),
                OpenCodeModel(
                    id = "llama-3.1-8b-instant",
                    displayName = "Llama 3.1 8B Instant",
                    providerId = "groq",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 8_192
                )
            )
        ),
        OpenCodeProvider(
            id = "ollama",
            name = "Ollama / Local Server",
            subtitle = "Modelos locales 100% gratis con num_ctx ampliado",
            defaultBaseUrl = "http://127.0.0.1:11434/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            requiresApiKey = false,
            hasFreeModels = true,
            modelsEndpointPath = "/models",
            models = listOf(
                OpenCodeModel(
                    id = "qwen2.5-coder:7b",
                    displayName = "Qwen 2.5 Coder 7B (Local)",
                    providerId = "ollama",
                    isFree = true,
                    contextTokens = 32_768,
                    maxOutputTokens = 8_192,
                    badge = "LOCAL"
                ),
                OpenCodeModel(
                    id = "deepseek-coder-v2:latest",
                    displayName = "DeepSeek Coder V2 (Local)",
                    providerId = "ollama",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 16_384,
                    badge = "LOCAL"
                ),
                OpenCodeModel(
                    id = "llama3.2:latest",
                    displayName = "Llama 3.2 (Local)",
                    providerId = "ollama",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 8_192,
                    badge = "LOCAL"
                )
            )
        ),
        OpenCodeProvider(
            id = "deepseek",
            name = "DeepSeek",
            subtitle = "DeepSeek V3 Chat y R1 Reasoner (128K contexto)",
            defaultBaseUrl = "https://api.deepseek.com/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            requiresApiKey = true,
            hasFreeModels = false,
            modelsEndpointPath = "/models",
            models = listOf(
                OpenCodeModel(
                    id = "deepseek-chat",
                    displayName = "DeepSeek Chat (V3)",
                    providerId = "deepseek",
                    isFree = false,
                    contextTokens = 131_072,
                    maxOutputTokens = 8_192
                ),
                OpenCodeModel(
                    id = "deepseek-reasoner",
                    displayName = "DeepSeek Reasoner (R1)",
                    providerId = "deepseek",
                    isFree = false,
                    contextTokens = 131_072,
                    maxOutputTokens = 64_000
                )
            )
        ),
        OpenCodeProvider(
            id = "anthropic",
            name = "Anthropic",
            subtitle = "Claude Sonnet & Haiku con llamadas a herramientas nativas",
            defaultBaseUrl = "https://api.anthropic.com/v1",
            protocol = ProviderProtocol.ANTHROPIC,
            requiresApiKey = true,
            hasFreeModels = false,
            modelsEndpointPath = null,
            models = listOf(
                OpenCodeModel(
                    id = "claude-sonnet-4-20250514",
                    displayName = "Claude Sonnet 4",
                    providerId = "anthropic",
                    isFree = false,
                    contextTokens = 200_000,
                    maxOutputTokens = 64_000
                ),
                OpenCodeModel(
                    id = "claude-3-7-sonnet-latest",
                    displayName = "Claude 3.7 Sonnet",
                    providerId = "anthropic",
                    isFree = false,
                    contextTokens = 200_000,
                    maxOutputTokens = 64_000
                ),
                OpenCodeModel(
                    id = "claude-3-5-haiku-latest",
                    displayName = "Claude 3.5 Haiku",
                    providerId = "anthropic",
                    isFree = false,
                    contextTokens = 200_000,
                    maxOutputTokens = 8_192
                )
            )
        ),
        OpenCodeProvider(
            id = "openai",
            name = "OpenAI",
            subtitle = "GPT-5, GPT-4.1, o4-mini y GPT-4o-mini (BYOK)",
            defaultBaseUrl = "https://api.openai.com/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            requiresApiKey = true,
            hasFreeModels = false,
            modelsEndpointPath = "/models",
            models = listOf(
                OpenCodeModel(
                    id = "gpt-5",
                    displayName = "GPT-5",
                    providerId = "openai",
                    isFree = false,
                    contextTokens = 400_000,
                    maxOutputTokens = 128_000,
                    supportsReasoningEffort = true
                ),
                OpenCodeModel(
                    id = "gpt-4.1",
                    displayName = "GPT-4.1",
                    providerId = "openai",
                    isFree = false,
                    contextTokens = 1_047_576,
                    maxOutputTokens = 32_768
                ),
                OpenCodeModel(
                    id = "o4-mini",
                    displayName = "o4-mini",
                    providerId = "openai",
                    isFree = false,
                    contextTokens = 200_000,
                    maxOutputTokens = 100_000,
                    supportsReasoningEffort = true
                ),
                OpenCodeModel(
                    id = "gpt-4o-mini",
                    displayName = "GPT-4o mini",
                    providerId = "openai",
                    isFree = false,
                    contextTokens = 128_000,
                    maxOutputTokens = 16_384
                )
            )
        ),
        OpenCodeProvider(
            id = "github_copilot",
            name = "GitHub Copilot (OAuth)",
            subtitle = "Inicia sesión vía Device Flow OAuth con tu suscripción Copilot",
            defaultBaseUrl = "https://api.githubcopilot.com",
            protocol = ProviderProtocol.GITHUB_COPILOT,
            requiresApiKey = true,
            hasFreeModels = true,
            modelsEndpointPath = null,
            models = listOf(
                OpenCodeModel(
                    id = "gpt-4.1",
                    displayName = "GPT-4.1 (Copilot)",
                    providerId = "github_copilot",
                    isFree = true,
                    contextTokens = 128_000,
                    maxOutputTokens = 16_384,
                    badge = "COPILOT"
                ),
                OpenCodeModel(
                    id = "claude-sonnet-4",
                    displayName = "Claude Sonnet 4 (Copilot)",
                    providerId = "github_copilot",
                    isFree = false,
                    contextTokens = 200_000,
                    maxOutputTokens = 16_000,
                    badge = "COPILOT"
                ),
                OpenCodeModel(
                    id = "claude-3.5-sonnet",
                    displayName = "Claude 3.5 Sonnet (Copilot)",
                    providerId = "github_copilot",
                    isFree = false,
                    contextTokens = 200_000,
                    maxOutputTokens = 8_192,
                    badge = "COPILOT"
                ),
                OpenCodeModel(
                    id = "gpt-4o",
                    displayName = "GPT-4o (Copilot)",
                    providerId = "github_copilot",
                    isFree = true,
                    contextTokens = 128_000,
                    maxOutputTokens = 16_384,
                    badge = "COPILOT"
                )
            )
        ),
        OpenCodeProvider(
            id = "github_models",
            name = "GitHub Models",
            subtitle = "Modelos gratuitos con tu GitHub PAT (GPT-4.1, Llama, DeepSeek)",
            defaultBaseUrl = "https://models.inference.ai.azure.com",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            requiresApiKey = true,
            hasFreeModels = true,
            modelsEndpointPath = "/models",
            models = listOf(
                OpenCodeModel(
                    id = "gpt-4.1",
                    displayName = "GPT-4.1 (GitHub Free)",
                    providerId = "github_models",
                    isFree = true,
                    contextTokens = 1_047_576,
                    maxOutputTokens = 32_768,
                    badge = "FREE"
                ),
                OpenCodeModel(
                    id = "DeepSeek-R1",
                    displayName = "DeepSeek R1 (GitHub Free)",
                    providerId = "github_models",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 16_384,
                    badge = "FREE"
                ),
                OpenCodeModel(
                    id = "Llama-3.3-70B-Instruct",
                    displayName = "Llama 3.3 70B (GitHub Free)",
                    providerId = "github_models",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 16_384,
                    badge = "FREE"
                )
            )
        ),
        OpenCodeProvider(
            id = "mistral",
            name = "Mistral / Codestral",
            subtitle = "Codestral & Mistral Large (API oficial)",
            defaultBaseUrl = "https://api.mistral.ai/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            requiresApiKey = true,
            hasFreeModels = true,
            modelsEndpointPath = "/models",
            models = listOf(
                OpenCodeModel(
                    id = "codestral-latest",
                    displayName = "Codestral Latest",
                    providerId = "mistral",
                    isFree = true,
                    contextTokens = 256_000,
                    maxOutputTokens = 32_768,
                    badge = "FREE"
                ),
                OpenCodeModel(
                    id = "mistral-large-latest",
                    displayName = "Mistral Large",
                    providerId = "mistral",
                    isFree = false,
                    contextTokens = 131_072,
                    maxOutputTokens = 16_384
                )
            )
        ),
        OpenCodeProvider(
            id = "together",
            name = "Together AI",
            subtitle = "Qwen Coder, Llama 3.3 y modelos open-weights",
            defaultBaseUrl = "https://api.together.xyz/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            requiresApiKey = true,
            hasFreeModels = true,
            modelsEndpointPath = "/models",
            models = listOf(
                OpenCodeModel(
                    id = "Qwen/Qwen2.5-Coder-32B-Instruct",
                    displayName = "Qwen 2.5 Coder 32B",
                    providerId = "together",
                    isFree = false,
                    contextTokens = 32_768,
                    maxOutputTokens = 8_192
                ),
                OpenCodeModel(
                    id = "meta-llama/Llama-3.3-70B-Instruct-Turbo-Free",
                    displayName = "Llama 3.3 70B Turbo Free",
                    providerId = "together",
                    isFree = true,
                    contextTokens = 131_072,
                    maxOutputTokens = 16_384
                )
            )
        ),
        OpenCodeProvider(
            id = "xai",
            name = "xAI Grok",
            subtitle = "Grok 4, Grok Code Fast y Grok 3 (API compatible OpenAI)",
            defaultBaseUrl = "https://api.x.ai/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            requiresApiKey = true,
            hasFreeModels = false,
            modelsEndpointPath = "/models",
            models = listOf(
                OpenCodeModel(
                    id = "grok-code-fast-1",
                    displayName = "Grok Code Fast 1",
                    providerId = "xai",
                    isFree = false,
                    contextTokens = 256_000,
                    maxOutputTokens = 32_768
                ),
                OpenCodeModel(
                    id = "grok-3-mini",
                    displayName = "Grok 3 Mini",
                    providerId = "xai",
                    isFree = false,
                    contextTokens = 131_072,
                    maxOutputTokens = 32_768
                ),
                OpenCodeModel(
                    id = "grok-3",
                    displayName = "Grok 3",
                    providerId = "xai",
                    isFree = false,
                    contextTokens = 131_072,
                    maxOutputTokens = 32_768
                )
            )
        ),
        OpenCodeProvider(
            id = "custom_openai",
            name = "Custom OpenAI-Compatible",
            subtitle = "Cualquier gateway vLLM, LM Studio, LiteLLM o proxy propio",
            defaultBaseUrl = "http://127.0.0.1:8000/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            requiresApiKey = false,
            hasFreeModels = true,
            modelsEndpointPath = "/models",
            models = listOf(
                OpenCodeModel(
                    id = "default-model",
                    displayName = "Custom Endpoint Model",
                    providerId = "custom_openai",
                    isFree = true,
                    contextTokens = 128_000,
                    maxOutputTokens = 16_384,
                    badge = "CUSTOM"
                )
            )
        ),
        OpenCodeProvider(
            id = "gemini_firebase",
            name = "Gemini (Firebase AI)",
            subtitle = "Requiere habilitar Firebase AI Logic en AI Studio",
            defaultBaseUrl = "firebase://ai-logic",
            protocol = ProviderProtocol.FIREBASE_PLACEHOLDER,
            requiresApiKey = false,
            hasFreeModels = true,
            modelsEndpointPath = null,
            models = listOf(
                OpenCodeModel(
                    id = "gemini-4-hydrogen",
                    displayName = "Gemini 4 Hydrogen (Requiere Firebase)",
                    providerId = "gemini_firebase",
                    isFree = true,
                    contextTokens = 1_048_576,
                    maxOutputTokens = 65_536,
                    badge = "FIREBASE"
                ),
                OpenCodeModel(
                    id = "gemini-3.5-flash-lite",
                    displayName = "Gemini 3.5 Flash-Lite (Requiere Firebase)",
                    providerId = "gemini_firebase",
                    isFree = true,
                    contextTokens = 1_048_576,
                    maxOutputTokens = 65_536,
                    badge = "FIREBASE"
                )
            )
        )
    )

    fun findProvider(providerId: String): OpenCodeProvider {
        val cleanId = if (providerId == "opencode-free" || providerId == "opencode_free") "bansos" else providerId
        return defaultProviders.firstOrNull { it.id == cleanId } ?: defaultProviders.first()
    }

    fun findModel(providerId: String, modelId: String): OpenCodeModel {
        return resolveModel(providerId, modelId)
    }

    fun resolveModel(
        providerId: String,
        modelId: String,
        liveModelsByProvider: Map<String, List<OpenCodeModel>> = emptyMap(),
        limitOverrides: Map<String, ModelLimitOverride> = emptyMap()
    ): OpenCodeModel {
        val provider = findProvider(providerId)
        val liveMatch = liveModelsByProvider[providerId]?.firstOrNull { it.id == modelId }
        val builtInMatch = provider.models.firstOrNull { it.id == modelId }
        val devMatch = lookupModelsDev(providerId, modelId)

        val base = liveMatch ?: builtInMatch ?: OpenCodeModel(
            id = modelId,
            displayName = devMatch?.displayName ?: modelId,
            providerId = providerId,
            isFree = modelId.contains("free", ignoreCase = true),
            contextTokens = devMatch?.contextTokens ?: inferContextTokensByModelId(modelId),
            maxOutputTokens = devMatch?.maxOutputTokens ?: 16_384
        )

        val ov = limitOverrides["$providerId/$modelId"] ?: limitOverrides[modelId]
        val finalCtx = ov?.contextTokens ?: base.contextTokens
        val finalOut = ov?.maxOutputTokens ?: base.maxOutputTokens
        return if (finalCtx != base.contextTokens || finalOut != base.maxOutputTokens) {
            base.copy(
                contextTokens = finalCtx,
                maxOutputTokens = finalOut,
                contextWindow = formatContextWindow(finalCtx)
            )
        } else {
            base
        }
    }

    suspend fun fetchLiveModels(
        provider: OpenCodeProvider,
        apiKey: String?,
        customBaseUrl: String?
    ): Result<List<OpenCodeModel>> = withContext(Dispatchers.IO) {
        if (provider.protocol == ProviderProtocol.FIREBASE_PLACEHOLDER || provider.modelsEndpointPath == null) {
            return@withContext Result.success(provider.models)
        }
        runCatching {
            val client = dev.jin.coder.egress.ProxyRouterHolder.buildDynamicClient(
                connectTimeoutSec = 12L,
                readTimeoutSec = 15L
            )

            ensureModelsDevLoaded(client)

            val baseUrl = (customBaseUrl?.takeIf { it.isNotBlank() } ?: provider.defaultBaseUrl).trimEnd('/')
            val url = if (provider.id == "opencode_zen" && customBaseUrl.isNullOrBlank()) {
                "https://opencode.ai/zen/v1/models"
            } else {
                "$baseUrl${provider.modelsEndpointPath}"
            }

            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", if (provider.id == "opencode_zen") "opencode/2.6.3" else "OpenCode-Android/1.0")
                .get()
            if (provider.id == "opencode_zen") {
                reqBuilder.header("x-opencode-client", "cli")
            }
            if (!apiKey.isNullOrBlank()) {
                reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
            } else if (provider.id == "opencode_zen") {
                reqBuilder.header("Authorization", "Bearer public")
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code} al consultar modelos de ${provider.name}")
                }
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val data = json.optJSONArray("data") ?: return@use provider.models
                val fetched = mutableListOf<OpenCodeModel>()
                val builtInById = provider.models.associateBy { it.id }

                for (i in 0 until data.length()) {
                    val obj = data.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    if (id.isBlank()) continue
                    val apiObj = obj.optJSONObject("api")
                    val chatObj = apiObj?.optJSONObject("chat-completions")
                    val responsesObj = apiObj?.optJSONObject("responses")
                    if (apiObj != null && chatObj == null && responsesObj == null && provider.id == "opencode_zen") {
                        // Skip non-OpenAI-compatible protocols like `systemone` on OpenCode Zen
                        continue
                    }
                    val usesResponses = chatObj == null && responsesObj != null
                    val apiBase = (chatObj ?: responsesObj)?.optString("base_url")?.takeIf { it.isNotBlank() }
                    val supportsReasoningEffort = supportsReasoningEffortParameter(obj) ||
                        supportsReasoningEffortParameter(apiObj ?: JSONObject()) ||
                        supportsReasoningEffortParameter(chatObj ?: JSONObject()) ||
                        supportsReasoningEffortParameter(responsesObj ?: JSONObject())

                    val costInputPrice = obj.optJSONObject("cost")
                        ?.optJSONObject("text")
                        ?.optJSONObject("input")
                        ?.optDouble("price", Double.NaN)
                    val isFree = id.endsWith(":free") ||
                        id.endsWith("-free") ||
                        id.contains("free", ignoreCase = true) ||
                        (costInputPrice != null && !costInputPrice.isNaN() && costInputPrice == 0.0)
                    val devEntry = lookupModelsDev(provider.id, id)
                    val builtIn = builtInById[id]
                    val parsedCtx = extractContextTokens(obj)
                        ?: devEntry?.contextTokens
                        ?: builtIn?.contextTokens
                        ?: inferContextTokensByModelId(id)
                    val parsedOut = extractOutputTokens(obj)
                        ?: devEntry?.maxOutputTokens
                        ?: builtIn?.maxOutputTokens
                        ?: 16_384
                    val displayName = obj.optString("name").ifBlank { devEntry?.displayName ?: builtIn?.displayName ?: id }
                    fetched.add(
                        OpenCodeModel(
                            id = id,
                            displayName = displayName,
                            providerId = provider.id,
                            isFree = isFree,
                            contextTokens = parsedCtx,
                            maxOutputTokens = parsedOut,
                            contextWindow = formatContextWindow(parsedCtx),
                            badge = if (isFree) "FREE" else if (provider.id == "ollama") "LOCAL" else "API",
                            usesResponsesApi = usesResponses || (builtIn?.usesResponsesApi == true),
                            apiBaseUrl = apiBase ?: builtIn?.apiBaseUrl,
                            supportsReasoningEffort = supportsReasoningEffort || builtIn?.supportsReasoningEffort == true
                        )
                    )
                }
                val sorted = fetched.sortedWith(compareByDescending<OpenCodeModel> { it.isFree }.thenBy { it.id })
                if (sorted.isEmpty()) provider.models else sorted.take(80)
            }
        }
    }

    private fun ensureModelsDevLoaded(client: OkHttpClient) {
        if (modelsDevFetched) return
        runCatching {
            val req = Request.Builder()
                .url("https://models.dev/api.json")
                .header("Accept", "application/json")
                .header("User-Agent", "OpenCode-Android/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val raw = resp.body?.string().orEmpty()
                if (raw.isBlank()) return@use
                val root = JSONObject(raw)
                val provKeys = root.keys()
                while (provKeys.hasNext()) {
                    val provKey = provKeys.next()
                    val modelsObj = root.optJSONObject(provKey)?.optJSONObject("models") ?: continue
                    val modelKeys = modelsObj.keys()
                    while (modelKeys.hasNext()) {
                        val mId = modelKeys.next()
                        val mObj = modelsObj.optJSONObject(mId) ?: continue
                        val limitObj = mObj.optJSONObject("limit") ?: continue
                        val ctx = limitObj.optInt("context", 0)
                        if (ctx <= 0) continue
                        val out = limitObj.optInt("output", 16_384).takeIf { it > 0 } ?: 16_384
                        val name = mObj.optString("name").takeIf { it.isNotBlank() }
                        val entry = ModelsDevEntry(ctx, out, name)
                        modelsDevCache["$provKey/$mId"] = entry
                        modelsDevCache.putIfAbsent("*/${mId.lowercase(Locale.US)}", entry)
                    }
                }
                modelsDevFetched = true
            }
        }
    }

    private fun lookupModelsDev(providerId: String, modelId: String): ModelsDevEntry? {
        val devProvider = when (providerId) {
            "opencode_zen" -> "opencode"
            "github_copilot" -> "github-copilot"
            "github_models" -> "github-models"
            "together" -> "togetherai"
            "gemini_firebase" -> "google"
            else -> providerId
        }
        return modelsDevCache["$devProvider/$modelId"]
            ?: modelsDevCache["opencode/$modelId"]
            ?: modelsDevCache["*/${modelId.lowercase(Locale.US)}"]
    }

    private fun supportsReasoningEffortParameter(obj: JSONObject): Boolean {
        val parameters = obj.optJSONArray("supported_parameters") ?: return false
        return (0 until parameters.length()).any { index ->
            parameters.optString(index).lowercase(Locale.US) in setOf("reasoning", "reasoning_effort")
        }
    }

    private fun extractContextTokens(obj: JSONObject): Int? {
        val candidates = listOf(
            obj.optJSONObject("limit")?.optInt("context", 0) ?: 0,
            obj.optInt("context_length", 0),
            obj.optInt("max_context_length", 0),
            obj.optInt("input_token_limit", 0),
            obj.optJSONObject("top_provider")?.optInt("context_length", 0) ?: 0,
            obj.optJSONObject("architecture")?.optInt("context_length", 0) ?: 0
        )
        return candidates.firstOrNull { it > 0 }
    }

    private fun extractOutputTokens(obj: JSONObject): Int? {
        val candidates = listOf(
            obj.optJSONObject("limit")?.optInt("output", 0) ?: 0,
            obj.optInt("max_output_tokens", 0),
            obj.optInt("max_completion_tokens", 0),
            obj.optInt("output_token_limit", 0),
            obj.optJSONObject("top_provider")?.optInt("max_completion_tokens", 0) ?: 0
        )
        return candidates.firstOrNull { it > 0 }
    }

    private fun inferContextTokensByModelId(modelId: String): Int {
        val low = modelId.lowercase(Locale.US)
        return when {
            "gemini-2" in low || "gemini-3" in low || "gemini-4" in low || "gpt-4.1" in low || "nemotron-3-ultra" in low -> 1_048_576
            "gpt-5" in low -> 400_000
            "qwen3-coder" in low || "kimi-k2" in low || "codestral" in low || "grok-4" in low || "grok-code" in low || "mimo-v2" in low -> 262_144
            "claude-" in low || "big-pickle" in low || "o3" in low || "o4-mini" in low || "minimax" in low -> 200_000
            "deepseek" in low -> 131_072
            else -> 128_000
        }
    }
}
