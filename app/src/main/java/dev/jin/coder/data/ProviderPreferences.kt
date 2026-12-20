package dev.jin.coder.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.jin.coder.ai.McpClientManager
import dev.jin.coder.ai.McpServerConfig
import dev.jin.coder.ai.ModelReasoningEffort
import org.json.JSONObject
import dev.jin.coder.egress.EgressConfig
import dev.jin.coder.egress.EgressMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.openCodeDataStore by preferencesDataStore(name = "opencode_prefs")

data class SavedPromptTemplate(
    val id: String,
    val title: String,
    val prompt: String
) {
    companion object {
        fun encodeList(list: List<SavedPromptTemplate>): String {
            val arr = org.json.JSONArray()
            list.forEach { item ->
                arr.put(JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("prompt", item.prompt)
                })
            }
            return arr.toString()
        }

        fun decodeList(raw: String): List<SavedPromptTemplate> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = org.json.JSONArray(raw)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val title = o.optString("title").trim()
                    val prompt = o.optString("prompt").trim()
                    if (title.isEmpty() || prompt.isEmpty()) null
                    else SavedPromptTemplate(
                        id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                        title = title,
                        prompt = prompt
                    )
                }
            }.getOrDefault(emptyList())
        }
    }
}

data class CustomThemeSpec(
    val name: String = "Mi tema",
    val bgHex: String = "#0E1117",
    val surfaceHex: String = "#161B22",
    val surfaceElevatedHex: String = "#21262D",
    val borderHex: String = "#30363D",
    val primaryAccentHex: String = "#58A6FF",
    val secondaryAccentHex: String = "#3FB950"
) {
    fun toJson(): String = JSONObject().apply {
        put("name", name)
        put("bgHex", bgHex)
        put("surfaceHex", surfaceHex)
        put("surfaceElevatedHex", surfaceElevatedHex)
        put("borderHex", borderHex)
        put("primaryAccentHex", primaryAccentHex)
        put("secondaryAccentHex", secondaryAccentHex)
    }.toString()

    companion object {
        private val HEX_REGEX = Regex("^#[0-9A-Fa-f]{6}$")
        fun isValidHex(hex: String): Boolean = HEX_REGEX.matches(hex.trim())

        fun fromJson(raw: String): CustomThemeSpec? {
            if (raw.isBlank()) return null
            return runCatching {
                val o = JSONObject(raw)
                val d = CustomThemeSpec()
                CustomThemeSpec(
                    name = o.optString("name", d.name).trim().ifBlank { d.name }.take(32),
                    bgHex = o.optString("bgHex", d.bgHex).takeIf(::isValidHex) ?: d.bgHex,
                    surfaceHex = o.optString("surfaceHex", d.surfaceHex).takeIf(::isValidHex) ?: d.surfaceHex,
                    surfaceElevatedHex = o.optString("surfaceElevatedHex", d.surfaceElevatedHex).takeIf(::isValidHex) ?: d.surfaceElevatedHex,
                    borderHex = o.optString("borderHex", d.borderHex).takeIf(::isValidHex) ?: d.borderHex,
                    primaryAccentHex = o.optString("primaryAccentHex", d.primaryAccentHex).takeIf(::isValidHex) ?: d.primaryAccentHex,
                    secondaryAccentHex = o.optString("secondaryAccentHex", d.secondaryAccentHex).takeIf(::isValidHex) ?: d.secondaryAccentHex
                )
            }.getOrNull()
        }
    }
}

data class ProviderSettingsState(
    val activeProviderId: String = "bansos",
    val activeModelId: String = "deepseek-v4.1-flash-free",
    val apiKeys: Map<String, String> = emptyMap(),
    val customBaseUrls: Map<String, String> = emptyMap(),
    val autoApproveSafeTools: Boolean = true,
    val autoApproveBash: Boolean = false,
    val mcpServers: List<McpServerConfig> = emptyList(),
    val themePresetId: String = "OBSIDIAN",
    val amoledHighContrastText: Boolean = false,
    val terminalFollowsTheme: Boolean = false,
    val enabledToolsets: Set<String> = emptySet(),
    val autoInjectMemory: Boolean = true,
    val pinnedProjectPaths: Set<String> = emptySet(),
    val autoCompactEnabled: Boolean = true,
    val autoCompactThresholdPercent: Int = 80,
    val customSystemPrompt: String = "",
    val savedPrompts: List<SavedPromptTemplate> = emptyList(),
    val customThemeSpec: CustomThemeSpec? = null,
    val biometricLockEnabled: Boolean = false,
    val egressConfig: EgressConfig = EgressConfig(),
    val reasoningEffortsByModel: Map<String, String> = emptyMap()
) {
    fun reasoningEffortFor(providerId: String, modelId: String): String =
        ModelReasoningEffort.normalize(reasoningEffortsByModel["$providerId/$modelId"])
}

class ProviderPreferences(private val context: Context) {

    private val activeProviderKey = stringPreferencesKey("active_provider_id")
    private val activeModelKey = stringPreferencesKey("active_model_id")
    private val autoApproveSafeKey = booleanPreferencesKey("auto_approve_safe_tools")
    private val autoApproveBashKey = booleanPreferencesKey("auto_approve_bash")
    private val mcpServersKey = stringPreferencesKey("mcp_servers_json")
    private val themePresetKey = stringPreferencesKey("theme_preset_id")
    private val amoledHighContrastKey = booleanPreferencesKey("amoled_high_contrast_text")
    private val terminalFollowsThemeKey = booleanPreferencesKey("terminal_follows_theme")
    private val enabledToolsetsKey = stringPreferencesKey("enabled_toolsets_csv")
    private val autoInjectMemoryKey = booleanPreferencesKey("auto_inject_project_memory")
    private val pinnedProjectsKey = stringPreferencesKey("pinned_project_paths_csv")
    private val autoCompactEnabledKey = booleanPreferencesKey("auto_compact_enabled")
    private val autoCompactThresholdKey = intPreferencesKey("auto_compact_threshold_percent")
    private val customSystemPromptKey = stringPreferencesKey("custom_system_prompt")
    private val savedPromptsKey = stringPreferencesKey("saved_prompts_json")
    private val customThemeSpecKey = stringPreferencesKey("custom_theme_spec_json")
    private val biometricLockKey = booleanPreferencesKey("biometric_lock_enabled")
    private val reasoningEffortsKey = stringPreferencesKey("model_reasoning_efforts_json")

    private val egressModeKey = stringPreferencesKey("egress_mode")
    private val autoRotateOnLimitKey = booleanPreferencesKey("egress_auto_rotate_on_limit")
    private val warpProxyPortKey = intPreferencesKey("egress_warp_proxy_port")
    private val warpWaitSecKey = intPreferencesKey("egress_warp_wait_sec")
    private val rotateTriesMaxKey = intPreferencesKey("egress_rotate_tries_max")
    private val rotateCooldownSecKey = intPreferencesKey("egress_rotate_cooldown_sec")
    private val targetCountryKey = stringPreferencesKey("egress_target_country")
    private val targetPrefixKey = stringPreferencesKey("egress_target_prefix")
    private val probeEnabledKey = booleanPreferencesKey("egress_probe_enabled")
    private val probeModelKey = stringPreferencesKey("egress_probe_model")
    private val resumeMsgKey = stringPreferencesKey("egress_resume_msg")

    private fun apiKeyPref(providerId: String) = stringPreferencesKey("api_key_$providerId")
    private fun baseUrlPref(providerId: String) = stringPreferencesKey("base_url_$providerId")

    val settingsFlow: Flow<ProviderSettingsState> = context.openCodeDataStore.data.map { prefs ->
        val providerIds = dev.jin.coder.ai.ProviderCatalog.defaultProviders.map { it.id }
        val keys = mutableMapOf<String, String>()
        val urls = mutableMapOf<String, String>()
        providerIds.forEach { id ->
            prefs[apiKeyPref(id)]?.let { raw ->
                val decrypted = ApiKeyCipher.decrypt(raw)
                if (decrypted.isNotBlank()) keys[id] = decrypted
            }
            prefs[baseUrlPref(id)]?.let { if (it.isNotBlank()) urls[id] = it }
        }
        val defaults = EgressConfig()
        val reasoningEfforts = mutableMapOf<String, String>()
        runCatching { JSONObject(prefs[reasoningEffortsKey].orEmpty()) }.getOrNull()?.let { stored ->
            val keysIterator = stored.keys()
            while (keysIterator.hasNext()) {
                val key = keysIterator.next()
                val effort = ModelReasoningEffort.normalize(stored.optString(key))
                if (effort != ModelReasoningEffort.AUTO) reasoningEfforts[key] = effort
            }
        }
        val egressConfig = EgressConfig(
            mode = EgressMode.fromString(prefs[egressModeKey]),
            autoRotateOnLimit = prefs[autoRotateOnLimitKey] ?: defaults.autoRotateOnLimit,
            warpProxyPort = (prefs[warpProxyPortKey] ?: defaults.warpProxyPort).coerceIn(1024, 65535),
            warpWaitSec = (prefs[warpWaitSecKey] ?: defaults.warpWaitSec).coerceIn(3, 120),
            rotateTriesMax = (prefs[rotateTriesMaxKey] ?: defaults.rotateTriesMax).coerceIn(1, 20),
            rotateCooldownSec = (prefs[rotateCooldownSecKey] ?: defaults.rotateCooldownSec).coerceIn(0, 120),
            targetCountry = prefs[targetCountryKey].orEmpty(),
            targetPrefix = prefs[targetPrefixKey].orEmpty(),
            probeEnabled = prefs[probeEnabledKey] ?: defaults.probeEnabled,
            probeModel = prefs[probeModelKey].orEmpty(),
            resumeMsg = prefs[resumeMsgKey]?.takeIf { it.isNotBlank() } ?: defaults.resumeMsg
        )
        ProviderSettingsState(
            activeProviderId = prefs[activeProviderKey] ?: "bansos",
            activeModelId = prefs[activeModelKey] ?: "deepseek-v4.1-flash-free",
            apiKeys = keys,
            customBaseUrls = urls,
            autoApproveSafeTools = prefs[autoApproveSafeKey] ?: true,
            autoApproveBash = prefs[autoApproveBashKey] ?: false,
            mcpServers = McpClientManager.decodeList(
                ApiKeyCipher.decrypt(prefs[mcpServersKey].orEmpty())
            ),
            themePresetId = prefs[themePresetKey] ?: "OBSIDIAN",
            amoledHighContrastText = prefs[amoledHighContrastKey] ?: false,
            terminalFollowsTheme = prefs[terminalFollowsThemeKey] ?: false,
            enabledToolsets = prefs[enabledToolsetsKey]
                .orEmpty()
                .split(',')
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .toSet(),
            autoInjectMemory = prefs[autoInjectMemoryKey] ?: true,
            pinnedProjectPaths = prefs[pinnedProjectsKey]
                .orEmpty()
                .split('\n')
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .toSet(),
            autoCompactEnabled = prefs[autoCompactEnabledKey] ?: true,
            autoCompactThresholdPercent = (prefs[autoCompactThresholdKey] ?: 80).coerceIn(50, 95),
            customSystemPrompt = prefs[customSystemPromptKey].orEmpty(),
            savedPrompts = SavedPromptTemplate.decodeList(prefs[savedPromptsKey].orEmpty()),
            customThemeSpec = CustomThemeSpec.fromJson(prefs[customThemeSpecKey].orEmpty()),
            biometricLockEnabled = prefs[biometricLockKey] ?: false,
            egressConfig = egressConfig,
            reasoningEffortsByModel = reasoningEfforts
        )
    }

    suspend fun setActiveModel(providerId: String, modelId: String) {
        context.openCodeDataStore.edit { prefs ->
            prefs[activeProviderKey] = providerId
            prefs[activeModelKey] = modelId
        }
    }

    suspend fun setReasoningEffort(providerId: String, modelId: String, effort: String) {
        val key = "$providerId/$modelId"
        val normalized = ModelReasoningEffort.normalize(effort)
        context.openCodeDataStore.edit { prefs ->
            val stored = runCatching { JSONObject(prefs[reasoningEffortsKey].orEmpty()) }.getOrDefault(JSONObject())
            if (normalized == ModelReasoningEffort.AUTO) stored.remove(key) else stored.put(key, normalized)
            prefs[reasoningEffortsKey] = stored.toString()
        }
    }

    suspend fun saveProviderConfig(providerId: String, apiKey: String, customUrl: String) {
        context.openCodeDataStore.edit { prefs ->
            if (apiKey.isBlank()) {
                prefs.remove(apiKeyPref(providerId))
            } else {
                prefs[apiKeyPref(providerId)] = ApiKeyCipher.encrypt(apiKey.trim())
            }
            if (customUrl.isBlank()) {
                prefs.remove(baseUrlPref(providerId))
            } else {
                prefs[baseUrlPref(providerId)] = customUrl.trim().trimEnd('/')
            }
        }
    }

    suspend fun setToolApprovalPreferences(autoApproveSafe: Boolean, autoApproveBash: Boolean) {
        context.openCodeDataStore.edit { prefs ->
            prefs[autoApproveSafeKey] = autoApproveSafe
            prefs[autoApproveBashKey] = autoApproveBash
        }
    }

    suspend fun saveMcpServers(servers: List<McpServerConfig>) {
        context.openCodeDataStore.edit { prefs ->
            prefs[mcpServersKey] = ApiKeyCipher.encrypt(McpClientManager.encodeList(servers))
        }
    }

    suspend fun setThemePreset(presetId: String) {
        context.openCodeDataStore.edit { prefs ->
            prefs[themePresetKey] = presetId
        }
    }

    suspend fun setAmoledHighContrastText(enabled: Boolean) {
        context.openCodeDataStore.edit { prefs ->
            prefs[amoledHighContrastKey] = enabled
        }
    }

    suspend fun setTerminalFollowsTheme(enabled: Boolean) {
        context.openCodeDataStore.edit { prefs ->
            prefs[terminalFollowsThemeKey] = enabled
        }
    }

    suspend fun setEnabledToolsets(toolsets: Set<String>) {
        val clean = toolsets.map { it.trim().lowercase() }.filter { it.isNotBlank() }.sorted()
        context.openCodeDataStore.edit { prefs ->
            prefs[enabledToolsetsKey] = clean.joinToString(",")
        }
    }

    suspend fun setAutoInjectMemory(enabled: Boolean) {
        context.openCodeDataStore.edit { prefs ->
            prefs[autoInjectMemoryKey] = enabled
        }
    }

    suspend fun setPinnedProjectPaths(paths: Set<String>) {
        val clean = paths.map { it.trim().trimEnd('/') }.filter { it.isNotBlank() }.sorted()
        context.openCodeDataStore.edit { prefs ->
            prefs[pinnedProjectsKey] = clean.joinToString("\n")
        }
    }

    suspend fun setAutoCompact(enabled: Boolean, thresholdPercent: Int) {
        context.openCodeDataStore.edit { prefs ->
            prefs[autoCompactEnabledKey] = enabled
            prefs[autoCompactThresholdKey] = thresholdPercent.coerceIn(50, 95)
        }
    }

    suspend fun setCustomSystemPrompt(prompt: String) {
        context.openCodeDataStore.edit { prefs ->
            prefs[customSystemPromptKey] = prompt.take(4_000)
        }
    }

    suspend fun setSavedPrompts(prompts: List<SavedPromptTemplate>) {
        context.openCodeDataStore.edit { prefs ->
            prefs[savedPromptsKey] = SavedPromptTemplate.encodeList(prompts.take(50))
        }
    }

    suspend fun setCustomThemeSpec(spec: CustomThemeSpec) {
        context.openCodeDataStore.edit { prefs ->
            prefs[customThemeSpecKey] = spec.toJson()
        }
    }

    suspend fun setBiometricLockEnabled(enabled: Boolean) {
        context.openCodeDataStore.edit { prefs ->
            prefs[biometricLockKey] = enabled
        }
    }

    fun exportNonSecretConfigJson(state: ProviderSettingsState): String {
        val sanitizedMcp = state.mcpServers.map { it.copy(bearerToken = "") }
        return JSONObject().apply {
            put("schemaVersion", 3)
            put("themePresetId", state.themePresetId)
            put("amoledHighContrastText", state.amoledHighContrastText)
            put("terminalFollowsTheme", state.terminalFollowsTheme)
            put("autoApproveSafeTools", state.autoApproveSafeTools)
            put("autoApproveBash", state.autoApproveBash)
            put("autoInjectMemory", state.autoInjectMemory)
            put("autoCompactEnabled", state.autoCompactEnabled)
            put("autoCompactThresholdPercent", state.autoCompactThresholdPercent)
            put("customSystemPrompt", state.customSystemPrompt)
            put("savedPrompts", org.json.JSONArray(SavedPromptTemplate.encodeList(state.savedPrompts)))
            state.customThemeSpec?.let { put("customThemeSpec", JSONObject(it.toJson())) }
            put("biometricLockEnabled", state.biometricLockEnabled)
            put("enabledToolsets", org.json.JSONArray(state.enabledToolsets.sorted()))
            put("pinnedProjectPaths", org.json.JSONArray(state.pinnedProjectPaths.sorted()))
            put("activeProviderId", state.activeProviderId)
            put("activeModelId", state.activeModelId)
            put("egress", JSONObject().apply {
                put("mode", state.egressConfig.mode.name)
                put("autoRotateOnLimit", state.egressConfig.autoRotateOnLimit)
                put("warpProxyPort", state.egressConfig.warpProxyPort)
                put("warpWaitSec", state.egressConfig.warpWaitSec)
                put("rotateTriesMax", state.egressConfig.rotateTriesMax)
                put("rotateCooldownSec", state.egressConfig.rotateCooldownSec)
                put("targetCountry", state.egressConfig.targetCountry)
                put("targetPrefix", state.egressConfig.targetPrefix)
                put("probeEnabled", state.egressConfig.probeEnabled)
                put("probeModel", state.egressConfig.probeModel)
                put("resumeMsg", state.egressConfig.resumeMsg)
            })
            put("mcpServers", org.json.JSONArray(McpClientManager.encodeList(sanitizedMcp)))
        }.toString(2)
    }

    suspend fun importNonSecretConfigJson(rawJson: String, current: ProviderSettingsState): Result<Int> {
        return runCatching {
            val obj = JSONObject(rawJson.trim())
            var applied = 0
            obj.optString("themePresetId").takeIf { it.isNotBlank() }?.let { themeId ->
                setThemePreset(themeId)
                applied++
            }
            if (obj.has("amoledHighContrastText")) {
                setAmoledHighContrastText(obj.optBoolean("amoledHighContrastText"))
                applied++
            }
            if (obj.has("terminalFollowsTheme")) {
                setTerminalFollowsTheme(obj.optBoolean("terminalFollowsTheme"))
                applied++
            }
            if (obj.has("autoInjectMemory")) {
                setAutoInjectMemory(obj.optBoolean("autoInjectMemory"))
                applied++
            }
            if (obj.has("autoCompactEnabled") || obj.has("autoCompactThresholdPercent")) {
                setAutoCompact(
                    obj.optBoolean("autoCompactEnabled", current.autoCompactEnabled),
                    obj.optInt("autoCompactThresholdPercent", current.autoCompactThresholdPercent)
                )
                applied++
            }
            if (obj.has("customSystemPrompt")) {
                setCustomSystemPrompt(obj.optString("customSystemPrompt"))
                applied++
            }
            obj.optJSONArray("savedPrompts")?.let { arr ->
                setSavedPrompts(SavedPromptTemplate.decodeList(arr.toString()))
                applied++
            }
            obj.optJSONObject("customThemeSpec")?.let { themeObj ->
                CustomThemeSpec.fromJson(themeObj.toString())?.let {
                    setCustomThemeSpec(it)
                    applied++
                }
            }
            if (obj.has("biometricLockEnabled")) {
                setBiometricLockEnabled(obj.optBoolean("biometricLockEnabled"))
                applied++
            }
            obj.optJSONArray("enabledToolsets")?.let { arr ->
                val parsed = (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }.toSet()
                setEnabledToolsets(parsed)
                applied++
            }
            obj.optJSONArray("pinnedProjectPaths")?.let { arr ->
                val parsed = (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }.toSet()
                setPinnedProjectPaths(parsed)
                applied++
            }
            if (obj.has("autoApproveSafeTools") || obj.has("autoApproveBash")) {
                setToolApprovalPreferences(
                    autoApproveSafe = obj.optBoolean("autoApproveSafeTools", current.autoApproveSafeTools),
                    autoApproveBash = obj.optBoolean("autoApproveBash", current.autoApproveBash)
                )
                applied++
            }
            obj.optJSONObject("egress")?.let { eg ->
                val d = current.egressConfig
                saveEgressConfig(
                    d.copy(
                        mode = EgressMode.fromString(eg.optString("mode", d.mode.name)),
                        autoRotateOnLimit = eg.optBoolean("autoRotateOnLimit", d.autoRotateOnLimit),
                        warpProxyPort = eg.optInt("warpProxyPort", d.warpProxyPort).coerceIn(1024, 65535),
                        warpWaitSec = eg.optInt("warpWaitSec", d.warpWaitSec).coerceIn(3, 120),
                        rotateTriesMax = eg.optInt("rotateTriesMax", d.rotateTriesMax).coerceIn(1, 20),
                        rotateCooldownSec = eg.optInt("rotateCooldownSec", d.rotateCooldownSec).coerceIn(0, 120),
                        targetCountry = eg.optString("targetCountry", d.targetCountry),
                        targetPrefix = eg.optString("targetPrefix", d.targetPrefix),
                        probeEnabled = eg.optBoolean("probeEnabled", d.probeEnabled),
                        probeModel = eg.optString("probeModel", d.probeModel),
                        resumeMsg = eg.optString("resumeMsg", d.resumeMsg)
                    )
                )
                applied++
            }
            obj.optJSONArray("mcpServers")?.let { arr ->
                val imported = McpClientManager.decodeList(arr.toString())
                val existingByName = current.mcpServers.associateBy { it.name.lowercase() }
                val merged = imported.map { srv ->
                    val existing = existingByName[srv.name.lowercase()]
                    if (srv.bearerToken.isBlank() && existing != null) {
                        srv.copy(bearerToken = existing.bearerToken)
                    } else srv
                }
                if (merged.isNotEmpty()) {
                    saveMcpServers(merged)
                    applied++
                }
            }
            applied
        }
    }

    suspend fun saveEgressConfig(config: EgressConfig) {
        context.openCodeDataStore.edit { prefs ->
            prefs[egressModeKey] = config.mode.name
            prefs[autoRotateOnLimitKey] = config.autoRotateOnLimit
            prefs[warpProxyPortKey] = config.warpProxyPort.coerceIn(1024, 65535)
            prefs[warpWaitSecKey] = config.warpWaitSec.coerceIn(3, 120)
            prefs[rotateTriesMaxKey] = config.rotateTriesMax.coerceIn(1, 20)
            prefs[rotateCooldownSecKey] = config.rotateCooldownSec.coerceIn(0, 120)
            prefs[targetCountryKey] = config.targetCountry.trim().uppercase()
            prefs[targetPrefixKey] = config.targetPrefix.trim()
            prefs[probeEnabledKey] = config.probeEnabled
            prefs[probeModelKey] = config.probeModel.trim()
            prefs[resumeMsgKey] = config.resumeMsg.trim().ifBlank { EgressConfig().resumeMsg }
        }
    }
}
