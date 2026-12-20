package dev.jin.coder.agent

import dev.jin.coder.data.AgentMode

/**
 * Stable mode contract presented to the UI and agent loop. Session records store [id],
 * while [baseMode] maps extensions onto existing BUILD/PLAN capability policy. Extensions
 * can further restrict tools through [disabledTools], but cannot widen the base policy.
 */
data class AgentModeDefinition(
    val id: String,
    val label: String,
    val description: String,
    val baseMode: AgentMode,
    val prompt: String = "",
    val disabledTools: Set<String> = emptySet(),
    val pluginName: String? = null
)

/** Native modes are represented through the same registry contract as plugin modes. */
object AgentExtensionRegistry {
    val builtInModes: List<AgentModeDefinition> = listOf(
        AgentModeDefinition(
            id = AgentMode.BUILD.name,
            label = "BUILD",
            description = "Implementa cambios y puede editar archivos.",
            baseMode = AgentMode.BUILD
        ),
        AgentModeDefinition(
            id = AgentMode.PLAN.name,
            label = "PLAN",
            description = "Analiza y planifica en modo de solo lectura.",
            baseMode = AgentMode.PLAN
        )
    )

    fun allModes(pluginModes: List<AgentModeDefinition>): List<AgentModeDefinition> =
        (builtInModes + pluginModes.filterNot { candidate ->
            builtInModes.any { it.id.equals(candidate.id, ignoreCase = true) }
        })
            .distinctBy { it.id.trim().lowercase() }
            .sortedWith(compareBy<AgentModeDefinition> { it.pluginName != null }.thenBy { it.label.lowercase() })

    fun find(id: String?, pluginModes: List<AgentModeDefinition>): AgentModeDefinition? {
        if (id.isNullOrBlank()) return builtInModes.first()
        return allModes(pluginModes).firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }
            ?: builtInModes.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }
    }
}
