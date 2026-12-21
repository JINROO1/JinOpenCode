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
    val supportsReasoningEffort: Boolean = false,
    val supportsVision: Boolean = false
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

data class CustomProviderSpec(
    val id: String,
    val name: String,
    val baseUrl: String,
    val protocol: ProviderProtocol = ProviderProtocol.OPENAI_COMPATIBLE,
    val defaultModelId: String,
    val requiresApiKey: Boolean = true,
    val supportsVision: Boolean = false,
    val supportsReasoningEffort: Boolean = false,
    val additionalModels: List<String> = emptyList()
) {
    val allModelIds: List<String>
        get() = (listOf(defaultModelId.trim().ifBlank { "default" }) + additionalModels.map { it.trim() })
            .filter { it.isNotBlank() }
            .distinct()

    fun toOpenCodeProvider(): OpenCodeProvider {
        val cleanProtocol = when (protocol) {
            ProviderProtocol.ANTHROPIC -> ProviderProtocol.ANTHROPIC
            else -> ProviderProtocol.OPENAI_COMPATIBLE
        }
        val modelIds = allModelIds.ifEmpty { listOf("default") }
        return OpenCodeProvider(
            id = id,
            name = name.trim().ifBlank { id },
            subtitle = "Proveedor personalizado (${if (cleanProtocol == ProviderProtocol.ANTHROPIC) "Anthropic" else "OpenAI Compatible"}) · ${modelIds.size} modelo(s)",
            defaultBaseUrl = baseUrl.trim().trimEnd('/'),
            protocol = cleanProtocol,
            requiresApiKey = requiresApiKey,
            hasFreeModels = !requiresApiKey,
            modelsEndpointPath = "/models",
            models = modelIds.map { mId ->
                OpenCodeModel(
                    id = mId,
                    displayName = mId,
                    providerId = id,
                    isFree = !requiresApiKey,
                    contextTokens = ProviderCatalog.inferContextTokensByModelId(mId),
                    maxOutputTokens = 16_384,
                    badge = "CUSTOM",
                    supportsReasoningEffort = supportsReasoningEffort,
                    supportsVision = supportsVision
                )
            }
        )
    }

    companion object {
        fun encodeList(list: List<CustomProviderSpec>): String {
            val arr = org.json.JSONArray()
            list.forEach { spec ->
                arr.put(JSONObject().apply {
                    put("id", spec.id)
                    put("name", spec.name)
                    put("baseUrl", spec.baseUrl)
                    put("protocol", spec.protocol.name)
                    put("defaultModelId", spec.defaultModelId)
                    put("requiresApiKey", spec.requiresApiKey)
                    put("supportsVision", spec.supportsVision)
                    put("supportsReasoningEffort", spec.supportsReasoningEffort)
                    put("additionalModels", org.json.JSONArray(spec.additionalModels.map { it.trim() }.filter { it.isNotBlank() }.distinct()))
                })
            }
            return arr.toString()
        }

        fun decodeList(raw: String): List<CustomProviderSpec> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = org.json.JSONArray(raw)
                (0 until arr.length()).mapNotNull { idx ->
                    val o = arr.optJSONObject(idx) ?: return@mapNotNull null
                    val id = o.optString("id").trim()
                    val baseUrl = o.optString("baseUrl").trim()
                    if (id.isBlank() || id == "bansos" || baseUrl.isBlank()) return@mapNotNull null
                    val proto = runCatching {
                        ProviderProtocol.valueOf(o.optString("protocol", ProviderProtocol.OPENAI_COMPATIBLE.name))
                    }.getOrDefault(ProviderProtocol.OPENAI_COMPATIBLE)
                    CustomProviderSpec(
                        id = id,
                        name = o.optString("name", id).trim().ifBlank { id },
                        baseUrl = baseUrl,
                        protocol = if (proto == ProviderProtocol.ANTHROPIC) ProviderProtocol.ANTHROPIC else ProviderProtocol.OPENAI_COMPATIBLE,
                        defaultModelId = o.optString("defaultModelId", "default").trim().ifBlank { "default" },
                        requiresApiKey = o.optBoolean("requiresApiKey", true),
                        supportsVision = o.optBoolean("supportsVision", false),
                        supportsReasoningEffort = o.optBoolean("supportsReasoningEffort", false),
                        additionalModels = o.optJSONArray("additionalModels")?.let { ma ->
                            (0 until ma.length()).mapNotNull { i -> ma.optString(i).trim().takeIf { it.isNotBlank() } }.distinct()
                        } ?: emptyList()
                    )
                }
            }.getOrDefault(emptyList())
        }

        fun slugifyId(name: String): String {
            val base = name.lowercase(Locale.ROOT)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .ifBlank { "provider" }
            return "custom_$base"
        }

        fun slugifyUniqueId(name: String, existingIds: Set<String>): String {
            val root = slugifyId(name)
            if (root !in existingIds) return root
            var idx = 2
            while ("${root}_$idx" in existingIds) idx++
            return "${root}_$idx"
        }
    }
}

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

    @Volatile
    var customProviders: List<OpenCodeProvider> = emptyList()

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
                // 11 Modelos OpenCode Zen (wire v3 / responses)
                OpenCodeModel(
                    id = "deepseek-v4.1-flash-free",
                    displayName = "DeepSeek Flash Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 200_000,
                    maxOutputTokens = 32_000,
                    supportsVision = true
                ),
                OpenCodeModel(
                    id = "big-pickle",
                    displayName = "Big Pickle Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 200_000,
                    maxOutputTokens = 32_000,
                    supportsReasoningEffort = true
                ),
                OpenCodeModel(
                    id = "mimo-v2.6-flash-free",
                    displayName = "MiMo Flash Free",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 200_000,
                    maxOutputTokens = 32_000,
                    supportsVision = true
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
                    maxOutputTokens = 270_000,
                    usesResponsesApi = true,
                    apiBaseUrl = "https://opencode.ai/inference/openai/v1",
                    supportsVision = true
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
                    maxOutputTokens = 131_072,
                    supportsVision = true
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
                    maxOutputTokens = 4_194_304,
                    usesResponsesApi = true,
                    apiBaseUrl = "https://opencode.ai/inference/openai/v1",
                    supportsVision = true
                ),
                // Modelos KiloCode Gateway (keyless free lane)
                OpenCodeModel(
                    id = "subquadratic/subq-savant-1.4",
                    displayName = "SubQ Savant 1.4 (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 4_194_304,
                    maxOutputTokens = 131_072,
                    supportsVision = true
                ),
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
                    maxOutputTokens = 65_536,
                    supportsReasoningEffort = true,
                    supportsVision = true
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
                    maxOutputTokens = 131_072,
                    supportsVision = true
                ),
                OpenCodeModel(
                    id = "openrouter/free",
                    displayName = "OpenRouter Free Auto (Kilo)",
                    providerId = "bansos",
                    isFree = true,
                    contextTokens = 200_000,
                    maxOutputTokens = 65_536,
                    supportsVision = true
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
        )
    )

    fun allProviders(custom: List<OpenCodeProvider> = customProviders): List<OpenCodeProvider> =
        defaultProviders + custom

    fun findProvider(providerId: String, custom: List<OpenCodeProvider> = customProviders): OpenCodeProvider {
        val cleanId = when (providerId) {
            "opencode-free", "opencode_free", "opencode_zen" -> "bansos"
            else -> providerId
        }
        return allProviders(custom).firstOrNull { it.id == cleanId } ?: defaultProviders.first()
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

        val ov = limitOverrides["$providerId/$modelId"] ?: limitOverrides["${provider.id}/$modelId"] ?: limitOverrides[modelId]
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
            val isBansos = provider.id == "bansos"
            val url = if (isBansos && customBaseUrl.isNullOrBlank()) {
                "https://opencode.ai/inference/v1/models"
            } else {
                "$baseUrl${provider.modelsEndpointPath}"
            }

            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", if (isBansos) BansosClient.getOpenCodeUA() else "JinCoder-Android/1.0")
                .get()
            if (isBansos) {
                reqBuilder.header("x-opencode-client", BansosClient.OPENCODE_CLIENT)
            }
            if (!apiKey.isNullOrBlank()) {
                reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
            } else if (isBansos) {
                reqBuilder.header("Authorization", BansosClient.AUTH_HEADER)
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
                    if (apiObj != null && chatObj == null && responsesObj == null && isBansos) {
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
                            supportsReasoningEffort = supportsReasoningEffort || builtIn?.supportsReasoningEffort == true,
                            supportsVision = (builtIn?.supportsVision == true) ||
                                obj.optJSONObject("modalities")?.optJSONArray("input")?.toString()?.contains("image", ignoreCase = true) == true ||
                                obj.optJSONObject("architecture")?.optJSONArray("input_modalities")?.toString()?.contains("image", ignoreCase = true) == true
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
            "bansos", "opencode_zen" -> "opencode"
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

    internal fun inferContextTokensByModelId(modelId: String): Int {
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
