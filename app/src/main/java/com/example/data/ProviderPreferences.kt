package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ai.McpClientManager
import com.example.ai.McpServerConfig
import com.example.ai.ModelReasoningEffort
import org.json.JSONObject
import com.example.egress.EgressConfig
import com.example.egress.EgressMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.openCodeDataStore by preferencesDataStore(name = "opencode_prefs")

data class ProviderSettingsState(
    val activeProviderId: String = "bansos",
    val activeModelId: String = "deepseek-v4.1-flash-free",
    val apiKeys: Map<String, String> = emptyMap(),
    val customBaseUrls: Map<String, String> = emptyMap(),
    val autoApproveSafeTools: Boolean = true,
    val autoApproveBash: Boolean = false,
    val mcpServers: List<McpServerConfig> = emptyList(),
    val themePresetId: String = "OBSIDIAN",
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
        val providerIds = com.example.ai.ProviderCatalog.defaultProviders.map { it.id }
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
