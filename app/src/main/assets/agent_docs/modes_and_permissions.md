# Modos de agente y permisos

## Modos nativos y extensión

`AgentMode` define las políticas base nativas BUILD y PLAN. `AgentExtensionRegistry` registra esas definiciones y los `AgentModeDefinition` aportados por plugins. El registro resuelve un ID persistido a un modo base y a instrucciones adicionales; no se debe convertir una etiqueta de UI en permiso.

- BUILD: herramientas de lectura y mutación disponibles según configuración/consentimiento.
- PLAN: herramientas de análisis, sin edición, bash ni commit. Para herramientas MCP se requiere `annotations.readOnlyHint: true`; para tools de plugin JS/TS o JSON se requiere `readOnly: true` o `permission: "read"`.
- Modo plugin: hereda `baseMode` (BUILD/PLAN), agrega prompt y puede restringir con `disabledTools`. Si el plugin desaparece, el ID persistido no se borra; se informa al usuario/agente y se aplica BUILD como fallback seguro, nunca un permiso inferido.

La entidad Room guarda `mode` como String. Mantén BUILD/PLAN legibles para compatibilidad y valida IDs externos. `selectAgentMode` persiste, `/mode id` y `/agent id` seleccionan; el selector y la paleta reciben el mismo registro.

Los agentes plugin se declaran en `agents` con `mode: primary|subagent|all`, `baseMode`, `prompt`, `model`, `maxSteps` y `disabledTools`. `primary`/`all` aparecen en el selector/paleta; `subagent` queda disponible para `task`. `baseMode: PLAN` conserva el filtro read-only del host para la selección y la delegación; `disabledTools` añade restricciones.

## Aplicar permisos

La restricción debe estar en dos lugares:
1. `OpenCodeToolSchemas`/proveedor para no anunciar tools prohibidas.
2. Antes de ejecutar cada llamada en el loop, bloquear herramientas configuradas como deshabilitadas.

Además, ejecutar la evaluación de `opencode.json` y los prompts de aprobación. Las tools de plugin pasan por esa política; un hook `tool.execute.before` puede bloquear o alterar argumentos, pero no concede autorización. En cambio, los callbacks de `ui.actions` y `workflows` son código confiable ejecutado tras selección explícita y no pasan por el permiso granular de tools. No instalar plugins no confiables; para operaciones sujetas a confirmación, implementarlas como tools.

Cuando se añade una nueva herramienta, actualizar schemas, routing, permission mapping, llamadas directas, historial, docs `tools_and_workflows` y pruebas. No asumir que por ocultarla del modelo queda protegida.
