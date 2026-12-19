# Tools y workflows

## Registro y ejecución

- Schemas de herramientas nativas: `OpenCodeToolSchemas` en `AiRepository.kt`.
- Tools plugin: se descubren desde `PluginHostManager`, se anexan al schema y se ejecutan por el mismo executor/plugin bridge.
- Envío y control de permisos: `OpenCodeViewModel` antes de `DebianToolExecutor.executeTool`.
- Debe existir una ruta de ejecución y de rechazo consistente; nunca confiar solo en el schema entregado al modelo.

Los tools aportados por plugins necesitan nombre único, descripción accionable, objeto de argumentos validado, output limitado y errores visibles. Declara `readOnly: true` o `permission: "read"` solo para una tool que no mute ni ejecute efectos; PLAN solo expone tools de plugin (JS/TS y JSON) con esa marca. Las acciones mutantes o que accedan a red requieren aprobación y siguen sujetas al permiso central.

## Agregar una herramienta core

1. Definir schema y documentación.
2. Registrar permiso seguro/ASK/edición con mínimo privilegio.
3. Añadir dispatch a `DebianToolExecutor` o al servicio propietario.
4. Aplicar límites de ruta, tamaño, timeout, salida y cleanup según el recurso.
5. Integrarla al sistema de undo/snapshot cuando modifique workspace.
6. Cubrir éxito, argumentos inválidos, permisos denegados, errores y salida truncada.

## Workflows

Un workflow es una acción de usuario o secuencia declarada por plugin. En JS/TS se declara en `workflows` como objeto por ID o como lista de objetos `{ id, label, description, execute }`; `execute(context)` recibe `directory` y `worktree`, y su respuesta de texto/JSON se limita a 4000 caracteres. En JSON declarativo, cada workflow tiene `{ label, description, prompt }`; al seleccionarlo, el prompt se envía por el ciclo normal del agente, de modo que las tools y sus aprobaciones siguen en el host. Todos aparecen en la paleta y requieren selección explícita. Los callbacks JS son código confiable del plugin y no pasan por el permiso granular de tools; para operaciones sujetas a confirmación, usa tools del host. No asumas que el límite de salida es un sandbox.

Un plugin también puede aportar `prompts`, como objeto por ID o lista con `{ id, label, description, prompt }`. El texto (máximo 8000 caracteres) aparece en la paleta y, al seleccionarlo, se envía como un mensaje de usuario por el ciclo normal del agente; las tools resultantes conservan los permisos del host.

Planifica tareas multi-step con `todowrite` y valida cada paso con herramientas disponibles.
