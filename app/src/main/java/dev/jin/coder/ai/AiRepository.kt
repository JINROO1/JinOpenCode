package dev.jin.coder.ai

import dev.jin.coder.agent.CustomAgentSpec
import dev.jin.coder.agent.PluginDiscoveredTool
import dev.jin.coder.data.AgentMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONArray
import org.json.JSONObject

data class ChatTurnMessage(
    val role: String, // "system", "user", "assistant", "tool"
    val content: String,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val toolCalls: List<ToolCallRequest> = emptyList(),
    val imageBase64List: List<String> = emptyList()
)

data class ToolCallRequest(
    val id: String,
    val name: String,
    val argumentsJson: String
)

sealed interface AiStreamEvent {
    data class TextDelta(val delta: String) : AiStreamEvent
    /** Provider-authored reasoning summary only; raw/private reasoning traces are never surfaced. */
    data class ReasoningSummaryDelta(val delta: String) : AiStreamEvent
    data class Completed(
        val fullText: String,
        val toolCalls: List<ToolCallRequest>,
        val estimatedTokens: Int = 0,
        val isPlaceholderNotice: Boolean = false,
        val reasoningSummary: String = "",
        val reportedTokens: Int? = null,
        val reportedInputTokens: Int? = null,
        val reportedOutputTokens: Int? = null
    ) : AiStreamEvent

    data class Error(val message: String) : AiStreamEvent
}

interface AiRepository {
    fun streamTurn(
        provider: OpenCodeProvider,
        modelId: String,
        apiKey: String?,
        customBaseUrl: String?,
        mode: AgentMode,
        messages: List<ChatTurnMessage>,
        mcpTools: List<McpDiscoveredTool> = emptyList(),
        pluginTools: List<PluginDiscoveredTool> = emptyList(),
        allowSubagents: Boolean = true,
        disabledTools: Set<String> = emptySet(),
        contextTokens: Int = 128_000,
        maxOutputTokens: Int = 16_384,
        customSubagents: List<CustomAgentSpec> = emptyList(),
        sessionId: String? = null,
        usesResponsesApi: Boolean = false,
        modelApiBaseUrl: String? = null,
        reasoningEffort: String = ModelReasoningEffort.AUTO,
        allowTools: Boolean = true,
        temperatureOverride: Float? = null,
        maxTokensOverride: Int? = null
    ): Flow<AiStreamEvent>
}

object OpenCodeToolSchemas {
    fun openAiToolsJson(
        mode: AgentMode,
        mcpTools: List<McpDiscoveredTool> = emptyList(),
        pluginTools: List<PluginDiscoveredTool> = emptyList(),
        allowSubagents: Boolean = true,
        disabledTools: Set<String> = emptySet(),
        customSubagents: List<CustomAgentSpec> = emptyList(),
        allowTools: Boolean = true
    ): JSONArray {
        if (!allowTools) return JSONArray()
        val rawTools = mutableListOf<Pair<String, JSONObject>>()
        fun addTool(name: String, def: JSONObject) {
            if (name !in disabledTools) {
                rawTools.add(name to def)
            }
        }
        addTool(
            "read_file",
            toolDef(
                name = "read_file",
                description = "Lee el contenido de uno o varios archivos dentro del entorno Debian con números de línea (o lista un directorio).",
                props = JSONObject().apply {
                    put("path", prop("string", "Ruta relativa al workspace (/root/workspace), absoluta en Debian, o lista separada por comas"))
                    put(
                        "paths",
                        JSONObject().apply {
                            put("type", "array")
                            put("items", JSONObject().put("type", "string"))
                            put("description", "Lista opcional de múltiples rutas para inspeccionar varios archivos en una sola llamada")
                        }
                    )
                    put("offset", prop("integer", "Línea inicial (1-indexed, opcional, para archivo único)"))
                    put("limit", prop("integer", "Máximo de líneas a leer (opcional, defecto 200)"))
                },
                required = emptyList()
            )
        )
        addTool(
            "list_files",
            toolDef(
                name = "list_files",
                description = "Lista archivos y subdirectorios en una ruta del entorno Debian.",
                props = JSONObject().apply {
                    put("path", prop("string", "Directorio a explorar (opcional, defecto /root/workspace)"))
                },
                required = emptyList()
            )
        )
        addTool(
            "glob",
            toolDef(
                name = "glob",
                description = "Encuentra rutas de archivos que coincidan con un patrón glob (ej: **/*.py, src/*.kt).",
                props = JSONObject().apply {
                    put("pattern", prop("string", "Patrón glob (ej: **/*.py)"))
                    put("path", prop("string", "Directorio base opcional"))
                },
                required = listOf("pattern")
            )
        )
        addTool(
            "grep_search",
            toolDef(
                name = "grep_search",
                description = "Busca texto o expresiones regulares en archivos dentro del proyecto Debian.",
                props = JSONObject().apply {
                    put("pattern", prop("string", "Texto o regex a buscar"))
                    put("path", prop("string", "Ruta base opcional"))
                    put("include", prop("string", "Filtro glob opcional de archivos (ej: *.kt, src/**/*.ts)"))
                },
                required = listOf("pattern")
            )
        )
        addTool(
            "find_symbol",
            toolDef(
                name = "find_symbol",
                description = "Encuentra la definición o declaración de una función, clase, método, interfaz o tipo en todo el proyecto.",
                props = JSONObject().apply {
                    put("name", prop("string", "Nombre del símbolo o identificador a buscar (ej: calculateTotal, UserSession, executeBash)"))
                    put("path", prop("string", "Directorio base opcional (defecto /root/workspace)"))
                    put("include", prop("string", "Filtro glob opcional de extensiones (ej: *.kt, *.py, *.ts)"))
                },
                required = listOf("name")
            )
        )
        addTool(
            "webfetch",
            toolDef(
                name = "webfetch",
                description = "Descarga contenido de una URL o documentación en línea y devuelve markdown, texto o html.",
                props = JSONObject().apply {
                    put("url", prop("string", "URL http/https a consultar"))
                    put("format", prop("string", "Formato deseado: markdown (defecto) | text | html"))
                },
                required = listOf("url")
            )
        )
        addTool(
            "websearch",
            toolDef(
                name = "websearch",
                description = "Realiza una búsqueda web de documentación, paquetes o soluciones técnicas y devuelve títulos, URLs y extractos.",
                props = JSONObject().apply {
                    put("query", prop("string", "Consulta de búsqueda web"))
                },
                required = listOf("query")
            )
        )
        addTool(
            "skill",
            toolDef(
                name = "skill",
                description = "Carga las instrucciones completas de un skill configurado en .opencode/skills/<nombre>/SKILL.md.",
                props = JSONObject().apply {
                    put("name", prop("string", "Nombre del skill a cargar"))
                },
                required = listOf("name")
            )
        )
        addTool(
            "app_docs",
            toolDef(
                name = "app_docs",
                description = "Lee documentación oficial integrada de JinCoder. Topics: overview, plugin_architecture, modes_and_permissions, tools_and_workflows, ui_extensions, providers_and_streaming, sessions_and_storage, networking_and_local_api, testing_and_build.",
                props = JSONObject().apply {
                    put("topic", prop("string", "Topic: overview | plugin_architecture | modes_and_permissions | tools_and_workflows | ui_extensions | providers_and_streaming | sessions_and_storage | networking_and_local_api | testing_and_build"))
                },
                required = listOf("topic")
            )
        )
        addTool(
            "question",
            toolDef(
                name = "question",
                description = "Muestra una pregunta estructurada interactiva al usuario con opciones seleccionables cuando falte definir un requisito.",
                props = JSONObject().apply {
                    put("question", prop("string", "Pregunta clara para el usuario"))
                    put(
                        "options",
                        JSONObject().apply {
                            put("type", "array")
                            put("items", JSONObject().put("type", "string"))
                            put("description", "Lista de opciones breves (2-5)")
                        }
                    )
                },
                required = listOf("question", "options")
            )
        )
        addTool(
            "todoread",
            toolDef(
                name = "todoread",
                description = "Lee la lista actual de tareas (todos) de la sesión.",
                props = JSONObject(),
                required = emptyList()
            )
        )
        addTool(
            "todowrite",
            toolDef(
                name = "todowrite",
                description = "Actualiza la lista estructurada de tareas (todos) para tareas complejas de múltiples pasos.",
                props = JSONObject().apply {
                    put(
                        "todos",
                        JSONObject().apply {
                            put("type", "array")
                            put("description", "Lista completa actualizada de tareas")
                            put(
                                "items",
                                JSONObject().apply {
                                    put("type", "object")
                                    put(
                                        "properties",
                                        JSONObject().apply {
                                            put("id", prop("string", "Identificador único de tarea"))
                                            put("content", prop("string", "Descripción breve"))
                                            put("status", prop("string", "pending | in_progress | completed | cancelled"))
                                        }
                                    )
                                }
                            )
                        }
                    )
                },
                required = listOf("todos")
            )
        )
        addTool(
            "lsp_diagnostics",
            toolDef(
                name = "lsp_diagnostics",
                description = "Consulta el servidor LSP del proyecto en Debian (pyright, typescript-language-server, clangd, gopls, rust-analyzer) o validación sintáctica.",
                props = JSONObject().apply {
                    put("path", prop("string", "Ruta del archivo a analizar"))
                },
                required = listOf("path")
            )
        )
        addTool(
            "lsp_query",
            toolDef(
                name = "lsp_query",
                description = "Consulta símbolos del documento, hover o definición usando LSP (o análisis estructural integrado).",
                props = JSONObject().apply {
                    put("path", prop("string", "Ruta del archivo a inspeccionar"))
                    put("operation", prop("string", "Operación: documentSymbol (defecto) | hover | definition"))
                    put("line", prop("integer", "Número de línea (1-indexed, para hover/definition)"))
                    put("character", prop("integer", "Columna en la línea (1-indexed, opcional)"))
                },
                required = listOf("path")
            )
        )
        addTool(
            "job_manager",
            toolDef(
                name = "job_manager",
                description = "Monitorea, inspecciona logs o termina procesos y servidores en segundo plano lanzados con bash(background=true).",
                props = JSONObject().apply {
                    put("action", prop("string", "Acción a realizar: list (listar jobs y estado) | logs (ver logs) | kill (terminar proceso)"))
                    put("job_id", prop("string", "Identificador del job (ej: job_12345), requerido para logs y kill"))
                    put("lines", prop("integer", "Cantidad de líneas de log a leer para action='logs' (defecto 50)"))
                },
                required = listOf("action")
            )
        )
        addTool(
            "list_ports",
            toolDef(
                name = "list_ports",
                description = "Lista los puertos TCP y servidores locales en escucha dentro del entorno Debian (útil para verificar servidores web o dev servers).",
                props = JSONObject(),
                required = emptyList()
            )
        )
        addTool(
            "git_status",
            toolDef(
                name = "git_status",
                description = "Obtiene el estado estructurado y limpio de Git en el workspace: rama actual, tracking, ahead/behind y archivos modificados/staged/untracked.",
                props = JSONObject().apply {
                    put("path", prop("string", "Ruta del repositorio opcional (defecto /root/workspace)"))
                },
                required = emptyList()
            )
        )
        addTool(
            "git_diff",
            toolDef(
                name = "git_diff",
                description = "Muestra las diferencias de Git (diff unificado y estadísticas) para cambios preparados (staged) o sin preparar.",
                props = JSONObject().apply {
                    put("staged", prop("boolean", "Si es true, muestra cambios preparados con git diff --cached (defecto false)"))
                    put("path", prop("string", "Ruta de archivo o directorio específico opcional"))
                },
                required = emptyList()
            )
        )
        addTool(
            "file_tree",
            toolDef(
                name = "file_tree",
                description = "Genera una vista en árbol jerárquica y legible del workspace Debian con tamaños y conteo de directorios.",
                props = JSONObject().apply {
                    put("path", prop("string", "Directorio base (opcional, defecto /root/workspace)"))
                    put("max_depth", prop("integer", "Profundidad máxima del árbol (1-5, defecto 3)"))
                },
                required = emptyList()
            )
        )
        addTool(
            "create_checkpoint",
            toolDef(
                name = "create_checkpoint",
                description = "Crea una instantánea nombrada del estado completo de los archivos del workspace antes de cambios grandes.",
                props = JSONObject().apply {
                    put("label", prop("string", "Nombre o etiqueta descriptiva del punto de restauración (ej: antes_de_refactorizar)"))
                },
                required = listOf("label")
            )
        )
        addTool(
            "restore_checkpoint",
            toolDef(
                name = "restore_checkpoint",
                description = "Restaura todos los archivos del workspace al estado exacto de un punto de restauración nombrado.",
                props = JSONObject().apply {
                    put("label", prop("string", "Nombre de la etiqueta del checkpoint a restaurar"))
                },
                required = listOf("label")
            )
        )
        addTool(
            "archive_tool",
            toolDef(
                name = "archive_tool",
                description = "Inspecciona, extrae o crea archivos comprimidos (.zip, .tar.gz, .tgz, .tar) de forma segura.",
                props = JSONObject().apply {
                    put("path", prop("string", "Ruta del archivo comprimido"))
                    put("action", prop("string", if (mode == AgentMode.BUILD) "Acción: list (defecto) | extract | create" else "Acción: list"))
                    put("source", prop("string", "Ruta de archivo o carpeta origen para action='create'"))
                    put("target_dir", prop("string", "Directorio destino para extract (opcional, defecto /root/workspace)"))
                },
                required = listOf("path")
            )
        )
        if (allowSubagents) {
            val subagentSpecs = customSubagents.filter { it.mode != "primary" }
            val extraAgentHints = if (subagentSpecs.isNotEmpty()) {
                " Agentes personalizados disponibles: " + subagentSpecs.joinToString(", ") { "${it.name} (${it.description})" }
            } else ""
            val subTypes = (listOf("explore", "general") + subagentSpecs.map { it.name }).distinct().joinToString(" | ")
            addTool(
                "task",
                toolDef(
                    name = "task",
                    description = "Lanza un subagente OpenCode aislado ('explore' para búsqueda solo lectura, 'general' para subtarea autónoma, o un subagente configurado) y devuelve su reporte.$extraAgentHints",
                    props = JSONObject().apply {
                        put("subagent_type", prop("string", subTypes))
                        put("description", prop("string", "Título breve de la subtarea"))
                        put("prompt", prop("string", "Instrucciones detalladas para el subagente"))
                    },
                    required = listOf("subagent_type", "prompt")
                )
            )
        }
        if (mode == AgentMode.BUILD) {
            addTool(
                "write_file",
                toolDef(
                    name = "write_file",
                    description = "Crea o sobrescribe un archivo en el workspace Debian y registra el diff para revisión.",
                    props = JSONObject().apply {
                        put("path", prop("string", "Ruta del archivo"))
                        put("content", prop("string", "Contenido completo del archivo"))
                    },
                    required = listOf("path", "content")
                )
            )
            addTool(
                "edit_file",
                toolDef(
                    name = "edit_file",
                    description = "Reemplaza un bloque de texto en un archivo existente y genera un diff unificado.",
                    props = JSONObject().apply {
                        put("path", prop("string", "Ruta del archivo"))
                        put("old_text", prop("string", "Texto actual a reemplazar"))
                        put("new_text", prop("string", "Nuevo texto de reemplazo"))
                        put("replace_all", prop("boolean", "Si es true, reemplaza todas las ocurrencias (defecto false)"))
                    },
                    required = listOf("path", "old_text", "new_text")
                )
            )
            addTool(
                "patch_file",
                toolDef(
                    name = "patch_file",
                    description = "Aplica múltiples reemplazos secuenciales sobre un archivo y genera un único diff.",
                    props = JSONObject().apply {
                        put("path", prop("string", "Ruta del archivo"))
                        put(
                            "edits",
                            JSONObject().apply {
                                put("type", "array")
                                put(
                                    "items",
                                    JSONObject().apply {
                                        put("type", "object")
                                        put(
                                            "properties",
                                            JSONObject().apply {
                                                put("old_text", prop("string", "Texto a buscar"))
                                                put("new_text", prop("string", "Texto de reemplazo"))
                                            }
                                        )
                                    }
                                )
                            }
                        )
                    },
                    required = listOf("path", "edits")
                )
            )
            addTool(
                "batch_replace",
                toolDef(
                    name = "batch_replace",
                    description = "Busca y reemplaza un texto en múltiples archivos del proyecto simultáneamente, registrando diffs reversibles para cada archivo modificado.",
                    props = JSONObject().apply {
                        put("find", prop("string", "Texto exacto a buscar en los archivos"))
                        put("replace", prop("string", "Texto de reemplazo"))
                        put("path", prop("string", "Directorio base opcional (defecto /root/workspace)"))
                        put("include", prop("string", "Filtro glob opcional de archivos a modificar (ej: *.kt, *.ts, src/**/*.py)"))
                    },
                    required = listOf("find", "replace")
                )
            )
            addTool(
                "git_commit",
                toolDef(
                    name = "git_commit",
                    description = "Crea un commit de Git con un mensaje descriptivo dentro del repositorio Debian.",
                    props = JSONObject().apply {
                        put("message", prop("string", "Mensaje del commit (ej: feat: agregar autenticacion OAuth)"))
                        put("all", prop("boolean", "Si es true, prepara automáticamente todos los cambios con git add -A (defecto true)"))
                    },
                    required = listOf("message")
                )
            )
            addTool(
                "delete_file",
                toolDef(
                    name = "delete_file",
                    description = "Elimina un archivo del workspace registrando un diff reversible con /undo.",
                    props = JSONObject().apply {
                        put("path", prop("string", "Ruta del archivo a eliminar"))
                    },
                    required = listOf("path")
                )
            )
            addTool(
                "bash",
                toolDef(
                    name = "bash",
                    description = "Ejecuta un comando shell dentro del entorno Debian PRoot en /root/workspace.",
                    props = JSONObject().apply {
                        put("command", prop("string", "Comando bash a ejecutar"))
                        put("workdir", prop("string", "Directorio de trabajo opcional en Debian"))
                        put("timeout", prop("integer", "Timeout en milisegundos (2000-180000, defecto 45000)"))
                        put("background", prop("boolean", "Si es true, ejecuta el comando en segundo plano y retorna inmediatamente con job_id y log"))
                        put("description", prop("string", "Resumen breve de lo que hace el comando"))
                    },
                    required = listOf("command")
                )
            )
        }

        addTool(
            "enable_toolset",
            toolDef(
                name = "enable_toolset",
                description = "Lista, activa o desactiva grupos de herramientas extendidas (git_advanced, code_quality, http_data, env_system, memory_ui, all) para mantener el prompt ligero.",
                props = JSONObject().apply {
                    put("action", prop("string", "list | enable | disable"))
                    put("toolset", prop("string", "git_advanced | code_quality | http_data | env_system | memory_ui | all"))
                },
                required = listOf("action")
            )
        )

        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("manage_checkpoints")) {
            addTool(
                "manage_checkpoints",
                toolDef(
                    name = "manage_checkpoints",
                    description = "Lista, compara contra el workspace actual o elimina checkpoints guardados en la sesión.",
                    props = JSONObject().apply {
                        put("action", prop("string", if (mode == AgentMode.BUILD) "list | diff | delete" else "list | diff"))
                        put("label", prop("string", "Etiqueta parcial del checkpoint (para diff o delete)"))
                        put("checkpoint_id", prop("string", "ID exacto del checkpoint (opcional)"))
                    },
                    required = listOf("action")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("code_outline")) {
            addTool(
                "code_outline",
                toolDef(
                    name = "code_outline",
                    description = "Extrae firmas de clases, funciones, métodos y tipos con número de línea sin leer cuerpos completos.",
                    props = JSONObject().apply {
                        put("path", prop("string", "Archivo o carpeta relativa al workspace (defecto .)"))
                        put("max_depth", prop("integer", "Profundidad máxima (1-5, defecto 2)"))
                        put("include", prop("string", "Filtro glob opcional (ej: *.kt, *.ts)"))
                    },
                    required = emptyList()
                )
            )
        }
        if (mode == AgentMode.BUILD && dev.jin.coder.agent.AgentToolsets.isToolEnabled("move_or_copy_file")) {
            addTool(
                "move_or_copy_file",
                toolDef(
                    name = "move_or_copy_file",
                    description = "Mueve, renombra o copia archivos o carpetas dentro del workspace registrando diffs reversibles.",
                    props = JSONObject().apply {
                        put("source", prop("string", "Ruta origen"))
                        put("destination", prop("string", "Ruta destino"))
                        put("action", prop("string", "move (defecto) | copy"))
                        put("overwrite", prop("boolean", "Sobrescribir destino si existe (defecto false)"))
                    },
                    required = listOf("source", "destination")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("project_memory")) {
            addTool(
                "project_memory",
                toolDef(
                    name = "project_memory",
                    description = "Lee o actualiza la memoria persistente del proyecto en .opencode/memory.md (convenciones, comandos de build, decisiones).",
                    props = JSONObject().apply {
                        put("action", prop("string", if (mode == AgentMode.BUILD) "read | write | append | delete" else "read | list"))
                        put("content", prop("string", "Contenido Markdown a escribir o añadir"))
                        put("section", prop("string", "Título opcional de sección para append"))
                    },
                    required = listOf("action")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("session_search")) {
            addTool(
                "session_search",
                toolDef(
                    name = "session_search",
                    description = "Busca texto en el historial de sesiones anteriores guardadas en Room.",
                    props = JSONObject().apply {
                        put("query", prop("string", "Texto a buscar"))
                        put("limit", prop("integer", "Máximo de resultados (1-30, defecto 10)"))
                    },
                    required = listOf("query")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("device_and_env_info")) {
            addTool(
                "device_and_env_info",
                toolDef(
                    name = "device_and_env_info",
                    description = "Reporta versión Android, ABI, tamaño de página, PRoot/PTY, RAM/disco y herramientas CLI instaladas en Debian.",
                    props = JSONObject(),
                    required = emptyList()
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("git_log")) {
            addTool(
                "git_log",
                toolDef(
                    name = "git_log",
                    description = "Muestra historial compacto de commits con estadísticas opcionalmente filtrado por ruta o fecha.",
                    props = JSONObject().apply {
                        put("limit", prop("integer", "Número de commits (1-50, defecto 15)"))
                        put("path", prop("string", "Ruta opcional a filtrar"))
                        put("since", prop("string", "Filtro git --since opcional (ej: '7 days ago')"))
                    },
                    required = emptyList()
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("git_branch")) {
            addTool(
                "git_branch",
                toolDef(
                    name = "git_branch",
                    description = "Lista o gestiona ramas de Git.",
                    props = JSONObject().apply {
                        put("action", prop("string", if (mode == AgentMode.BUILD) "list | create | switch | delete" else "list"))
                        put("name", prop("string", "Nombre de la rama (requerido excepto para list)"))
                    },
                    required = listOf("action")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("git_worktree")) {
            addTool(
                "git_worktree",
                toolDef(
                    name = "git_worktree",
                    description = "Lista, crea o elimina Git worktrees aislados en /root/.opencode/worktrees/.",
                    props = JSONObject().apply {
                        put("action", prop("string", if (mode == AgentMode.BUILD) "list | create | remove" else "list"))
                        put("slug", prop("string", "Nombre corto del worktree (para create)"))
                        put("path", prop("string", "Ruta del worktree en /root/.opencode/worktrees/ (para remove)"))
                    },
                    required = listOf("action")
                )
            )
        }
        if (mode == AgentMode.BUILD && dev.jin.coder.agent.AgentToolsets.isToolEnabled("run_tests")) {
            addTool(
                "run_tests",
                toolDef(
                    name = "run_tests",
                    description = "Detecta y ejecuta la suite de pruebas (npm, pytest, cargo, go, gradle, phpunit) devolviendo un resumen compacto de fallos.",
                    props = JSONObject().apply {
                        put("runner", prop("string", "Opcional: npm | pytest | cargo | go | gradle | phpunit"))
                        put("filter", prop("string", "Filtro opcional de test/archivo"))
                        put("timeout", prop("integer", "Timeout en ms (5000-180000, defecto 90000)"))
                    },
                    required = emptyList()
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("find_references")) {
            addTool(
                "find_references",
                toolDef(
                    name = "find_references",
                    description = "Encuentra definiciones y todos los usos/referencias de un símbolo en el workspace.",
                    props = JSONObject().apply {
                        put("symbol", prop("string", "Nombre exacto del símbolo"))
                        put("path", prop("string", "Carpeta o archivo base opcional"))
                        put("include", prop("string", "Filtro glob opcional (ej: *.kt, *.ts)"))
                        put("limit", prop("integer", "Máximo de resultados (1-200, defecto 80)"))
                    },
                    required = listOf("symbol")
                )
            )
        }
        if (mode == AgentMode.BUILD && dev.jin.coder.agent.AgentToolsets.isToolEnabled("apply_unified_diff")) {
            addTool(
                "apply_unified_diff",
                toolDef(
                    name = "apply_unified_diff",
                    description = "Aplica un parche unified diff multiarchivo de forma atómica (todo o nada) registrando diffs reversibles.",
                    props = JSONObject().apply {
                        put("patch", prop("string", "Contenido del parche en formato unified diff (---/+++/@@)"))
                    },
                    required = listOf("patch")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("format_and_lint")) {
            addTool(
                "format_and_lint",
                toolDef(
                    name = "format_and_lint",
                    description = "Ejecuta linter o formateador (prettier, eslint, ruff, black, gofmt, rustfmt, ktlint).",
                    props = JSONObject().apply {
                        put("tool", prop("string", "Opcional: prettier | eslint | ruff | black | gofmt | rustfmt | ktlint"))
                        put("path", prop("string", "Ruta relativa a revisar (defecto .)"))
                        put("fix", prop("boolean", if (mode == AgentMode.BUILD) "Si es true, corrige automáticamente" else "Solo lectura en PLAN (debe ser false)"))
                    },
                    required = emptyList()
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("http_request")) {
            addTool(
                "http_request",
                toolDef(
                    name = "http_request",
                    description = "Realiza peticiones HTTP/HTTPS (GET/HEAD/POST/PUT/PATCH/DELETE) respetando el egress/proxy activo.",
                    props = JSONObject().apply {
                        put("url", prop("string", "URL http:// o https://"))
                        put("method", prop("string", if (mode == AgentMode.BUILD) "GET | HEAD | OPTIONS | POST | PUT | PATCH | DELETE" else "GET | HEAD | OPTIONS"))
                        put("headers", JSONObject().put("type", "object").put("description", "Headers opcionales"))
                        put("body", prop("string", "Cuerpo opcional (JSON o texto)"))
                    },
                    required = listOf("url")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("sqlite_query")) {
            addTool(
                "sqlite_query",
                toolDef(
                    name = "sqlite_query",
                    description = "Lista tablas, inspecciona esquema o ejecuta SQL en una base .db/.sqlite del workspace.",
                    props = JSONObject().apply {
                        put("db_path", prop("string", "Ruta al archivo .db/.sqlite dentro del workspace"))
                        put("action", prop("string", "tables (defecto) | schema | query"))
                        put("sql", prop("string", if (mode == AgentMode.BUILD) "Consulta SQL" else "Solo lectura: SELECT/WITH/EXPLAIN/PRAGMA"))
                        put("limit", prop("integer", "Límite de filas (1-200, defecto 50)"))
                    },
                    required = listOf("db_path")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("structured_data_query")) {
            addTool(
                "structured_data_query",
                toolDef(
                    name = "structured_data_query",
                    description = "Consulta rutas JSON o resume archivos CSV/TSV/YAML/TOML/XML sin cargarlos enteros en contexto.",
                    props = JSONObject().apply {
                        put("path", prop("string", "Ruta del archivo"))
                        put("query", prop("string", "Ruta dot/bracket para JSON (ej: scripts.test, items[0].id) o texto a buscar"))
                    },
                    required = listOf("path")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("secret_scan")) {
            addTool(
                "secret_scan",
                toolDef(
                    name = "secret_scan",
                    description = "Escanea el workspace en busca de tokens, claves API o archivos .env sensibles (con valores redactados).",
                    props = JSONObject().apply {
                        put("path", prop("string", "Carpeta o archivo base (defecto .)"))
                    },
                    required = emptyList()
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("read_image")) {
            addTool(
                "read_image",
                toolDef(
                    name = "read_image",
                    description = "Inspecciona una imagen del workspace (dimensiones, formato) y la adjunta como entrada visual JPEG Base64.",
                    props = JSONObject().apply {
                        put("path", prop("string", "Ruta a la imagen (.png, .jpg, .webp, .gif)"))
                    },
                    required = listOf("path")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("notify_user")) {
            addTool(
                "notify_user",
                toolDef(
                    name = "notify_user",
                    description = "Muestra una notificación local de Android (o aviso en app) al finalizar tareas largas.",
                    props = JSONObject().apply {
                        put("title", prop("string", "Título breve"))
                        put("message", prop("string", "Mensaje descriptivo"))
                    },
                    required = listOf("message")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("open_in_ui")) {
            addTool(
                "open_in_ui",
                toolDef(
                    name = "open_in_ui",
                    description = "Abre un archivo del workspace o cambia a una pestaña de JinCoder (file, diffs, terminal, debian, providers, extensions, projects).",
                    props = JSONObject().apply {
                        put("target", prop("string", "file | diffs | terminal | debian | providers | extensions | projects"))
                        put("path", prop("string", "Ruta del archivo (requerida si target='file')"))
                    },
                    required = listOf("target")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("clipboard_tool")) {
            addTool(
                "clipboard_tool",
                toolDef(
                    name = "clipboard_tool",
                    description = "Copia texto al portapapeles de Android (o lo lee con confirmación explícita del usuario).",
                    props = JSONObject().apply {
                        put("action", prop("string", "copy | read"))
                        put("text", prop("string", "Texto a copiar (para action='copy')"))
                    },
                    required = listOf("action")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("package_manager")) {
            addTool(
                "package_manager",
                toolDef(
                    name = "package_manager",
                    description = "Gestiona paquetes de forma segura con apt, pip, npm, cargo o go (verifica espacio en disco antes de instalar).",
                    props = JSONObject().apply {
                        put("manager", prop("string", "apt | pip | npm | cargo | go"))
                        put("action", prop("string", if (mode == AgentMode.BUILD) "list | search | info | outdated | install | remove" else "list | search | info | outdated"))
                        put("package", prop("string", "Nombre del paquete (si aplica)"))
                    },
                    required = listOf("manager", "action")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("git_blame")) {
            addTool(
                "git_blame",
                toolDef(
                    name = "git_blame",
                    description = "Muestra autor y commit por rango de líneas de un archivo rastreado por Git.",
                    props = JSONObject().apply {
                        put("path", prop("string", "Ruta del archivo"))
                        put("start_line", prop("integer", "Línea inicial (1-indexed, defecto 1)"))
                        put("end_line", prop("integer", "Línea final (máx +120 líneas)"))
                    },
                    required = listOf("path")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("git_stash")) {
            addTool(
                "git_stash",
                toolDef(
                    name = "git_stash",
                    description = "Lista o gestiona cambios guardados temporalmente con Git stash.",
                    props = JSONObject().apply {
                        put("action", prop("string", if (mode == AgentMode.BUILD) "list | push | pop | apply | drop" else "list"))
                        put("message", prop("string", "Mensaje opcional para push"))
                        put("ref", prop("string", "Referencia opcional (ej: stash@{0})"))
                    },
                    required = listOf("action")
                )
            )
        }
        if (mode == AgentMode.BUILD && dev.jin.coder.agent.AgentToolsets.isToolEnabled("git_undo_or_restore")) {
            addTool(
                "git_undo_or_restore",
                toolDef(
                    name = "git_undo_or_restore",
                    description = "Revierte cambios de forma no destructiva: restaura un archivo, quita de staging o deshace el último commit (--soft).",
                    props = JSONObject().apply {
                        put("action", prop("string", "restore_file | unstage | soft_undo_commit"))
                        put("path", prop("string", "Ruta del archivo (para restore_file o unstage)"))
                    },
                    required = listOf("action")
                )
            )
        }
        if (dev.jin.coder.agent.AgentToolsets.isToolEnabled("diff_files")) {
            addTool(
                "diff_files",
                toolDef(
                    name = "diff_files",
                    description = "Compara dos archivos cualesquiera del workspace y genera un diff unificado.",
                    props = JSONObject().apply {
                        put("file_a", prop("string", "Primer archivo"))
                        put("file_b", prop("string", "Segundo archivo"))
                    },
                    required = listOf("file_a", "file_b")
                )
            )
        }

        mcpTools.filter { mode == AgentMode.BUILD || it.readOnly }.forEach { mcp ->
            addTool(
                mcp.qualifiedName,
                JSONObject().apply {
                    put("type", "function")
                    put(
                        "function",
                        JSONObject().apply {
                            put("name", mcp.qualifiedName)
                            put("description", mcp.description)
                            put("parameters", mcp.inputSchema)
                        }
                    )
                }
            )
        }

        pluginTools.filter { mode == AgentMode.BUILD || it.readOnly }.forEach { pt ->
            addTool(
                pt.toolName,
                JSONObject().apply {
                    put("type", "function")
                    put(
                        "function",
                        JSONObject().apply {
                            put("name", pt.toolName)
                            put("description", pt.description)
                            put("parameters", pt.inputSchema)
                        }
                    )
                }
            )
        }

        val tools = JSONArray()
        rawTools.forEach { (_, def) -> tools.put(def) }
        return tools
    }

    private fun toolDef(
        name: String,
        description: String,
        props: JSONObject,
        required: List<String>
    ): JSONObject = JSONObject().apply {
        put("type", "function")
        put(
            "function",
            JSONObject().apply {
                put("name", name)
                put("description", description)
                put(
                    "parameters",
                    JSONObject().apply {
                        put("type", "object")
                        put("properties", props)
                        put("required", JSONArray(required))
                    }
                )
            }
        )
    }

    private fun prop(type: String, description: String): JSONObject = JSONObject().apply {
        put("type", type)
        put("description", description)
    }
}

class CompositeAiRepository(
    private val openAiClient: OpenAiCompatibleClient = OpenAiCompatibleClient(),
    private val anthropicClient: AnthropicClient = AnthropicClient(),
    private val firebasePlaceholderClient: FirebaseRequiredPlaceholderClient = FirebaseRequiredPlaceholderClient(),
    private val bansosClient: BansosClient = BansosClient()
) : AiRepository {
    override fun streamTurn(
        provider: OpenCodeProvider,
        modelId: String,
        apiKey: String?,
        customBaseUrl: String?,
        mode: AgentMode,
        messages: List<ChatTurnMessage>,
        mcpTools: List<McpDiscoveredTool>,
        pluginTools: List<PluginDiscoveredTool>,
        allowSubagents: Boolean,
        disabledTools: Set<String>,
        contextTokens: Int,
        maxOutputTokens: Int,
        customSubagents: List<CustomAgentSpec>,
        sessionId: String?,
        usesResponsesApi: Boolean,
        modelApiBaseUrl: String?,
        reasoningEffort: String,
        allowTools: Boolean,
        temperatureOverride: Float?,
        maxTokensOverride: Int?
    ): Flow<AiStreamEvent> {
        if (provider.id == "bansos" || provider.id == "opencode-free" || provider.protocol == ProviderProtocol.BANSOS || provider.protocol == ProviderProtocol.OPENCODE_FREE) {
            return bansosClient.streamChat(
                provider = provider,
                modelId = modelId,
                mode = mode,
                messages = messages,
                mcpTools = mcpTools,
                pluginTools = pluginTools,
                allowSubagents = allowSubagents,
                disabledTools = disabledTools,
                contextTokens = contextTokens,
                customSubagents = customSubagents,
                sessionId = sessionId,
                allowTools = allowTools
            )
        }
        return when (provider.protocol) {
            ProviderProtocol.OPENAI_COMPATIBLE,
            ProviderProtocol.GITHUB_COPILOT -> openAiClient.streamChat(
                provider = provider,
                modelId = modelId,
                apiKey = apiKey,
                customBaseUrl = customBaseUrl,
                mode = mode,
                messages = messages,
                mcpTools = mcpTools,
                pluginTools = pluginTools,
                allowSubagents = allowSubagents,
                disabledTools = disabledTools,
                contextTokens = contextTokens,
                customSubagents = customSubagents,
                sessionId = sessionId,
                usesResponsesApi = usesResponsesApi,
                modelApiBaseUrl = modelApiBaseUrl,
                reasoningEffort = reasoningEffort,
                allowTools = allowTools,
                temperatureOverride = temperatureOverride,
                maxTokensOverride = maxTokensOverride
            )
            ProviderProtocol.ANTHROPIC -> anthropicClient.streamChat(
                provider = provider,
                modelId = modelId,
                apiKey = apiKey,
                customBaseUrl = customBaseUrl,
                mode = mode,
                messages = messages,
                mcpTools = mcpTools,
                pluginTools = pluginTools,
                allowSubagents = allowSubagents,
                disabledTools = disabledTools,
                maxOutputTokens = maxOutputTokens,
                customSubagents = customSubagents,
                allowTools = allowTools
            )
            ProviderProtocol.FIREBASE_PLACEHOLDER -> firebasePlaceholderClient.streamPlaceholder(
                modelId = modelId,
                messages = messages
            )
        }
    }
}

class FirebaseRequiredPlaceholderClient {
    fun streamPlaceholder(
        modelId: String,
        messages: List<ChatTurnMessage>
    ): Flow<AiStreamEvent> = flow {
        val lastUserPrompt = messages.lastOrNull { it.role == "user" }?.content.orEmpty()
        val sampleResponse = buildString {
            appendLine("[Aviso: Gemini integrado ($modelId) requiere Firebase AI Logic]")
            appendLine()
            appendLine("La configuración de Firebase no fue aceptada durante el asistente inicial, por lo que el proveedor Gemini integrado muestra esta respuesta de ejemplo.")
            appendLine()
            appendLine("• Para usar modelos gratuitos reales ahora mismo sin Firebase, selecciona **OpenCode Zen** (por ejemplo `nemotron-3-ultra-free` o `deepseek-v4.1-flash-free`), **OpenRouter (:free)**, **Groq** u **Ollama local** en la pestaña **Modelos**.")
            appendLine("• Tu última consulta fue: \"${lastUserPrompt.take(120)}\"")
        }
        emit(AiStreamEvent.TextDelta(sampleResponse))
        emit(
            AiStreamEvent.Completed(
                fullText = sampleResponse,
                toolCalls = emptyList(),
                estimatedTokens = sampleResponse.length / 4,
                isPlaceholderNotice = true
            )
        )
    }
}
