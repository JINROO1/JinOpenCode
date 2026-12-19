# Arquitectura de plugins

## Límites y modelo de confianza

JinOpenCode tiene un kernel Android/Compose y un runtime JS/Bun dentro de Debian PRoot. Plugins son código ejecutable, no un sandbox: los archivos JS pueden usar shell y acceso a recursos del usuario. No cargar plugins no confiables sin revisión y autorización. El host —no el plugin— controla permisos de herramientas, persistencia, modo efectivo y renderizado Compose.

`PluginHostManager` descubre archivos directos de `.opencode/plugins/`, `.opencode/plugin/` y `/root/.config/opencode/plugins/`, además de paquetes configurados en el array `plugin` de `opencode.json`. Los módulos npm deben estar instalados y resolverse desde el workspace. Recarga con `/plugins` o desde Ajustes → Plugins.

## Contrato JS/TS

Una factory exportada por defecto o con nombre recibe `{ project, client, $, directory, worktree }` y devuelve un objeto que puede combinar hooks, `tool`, `modes`, `agents`, `prompts`, `workflows` y `ui.actions`/`ui.sections`. Metadata de `agents`, `prompts`, workflows basados en prompt y `ui.sections` también están disponibles en plugins JSON declarativos.

```js
export default async ({ directory, worktree, $ }) => ({
  modes: {
    review: {
      label: "REVIEW",
      description: "Revisa cambios sin modificarlos",
      baseMode: "PLAN",
      prompt: "Busca bugs, regresiones, riesgos y pruebas ausentes. Prioriza hallazgos concretos.",
      disabledTools: ["git_commit"]
    }
  },
  ui: {
    actions: [{
      id: "show-root",
      label: "Mostrar raíz del proyecto",
      description: "Muestra el directorio activo en la paleta",
      execute: async ({ directory: activeDirectory }) => `Workspace: ${activeDirectory}`
    }]
  },
  tool: {
    count_files: {
      description: "Cuenta archivos del workspace",
      readOnly: true,
      args: { depth: { type: "string", description: "Profundidad", isOptional: true } },
      execute: async ({ depth = "2" }) => (await $`find . -maxdepth ${depth} -type f | wc -l`).stdout.trim()
    }
  },
  "tool.execute.before": async (input, output) => {},
  "tool.execute.after": async (input, output) => {},
  "chat.message": async (input, output) => {},
  "experimental.chat.system.transform": async (input, output) => {},
  event: async ({ event }) => {}
});
```

### Modos de plugin

`modes` es un objeto indexado por ID. IDs en minúsculas deben coincidir con `[a-z][a-z0-9_-]{1,39}` y ser únicos; no puede reemplazar BUILD/PLAN. Cada entrada admite:

- `label`, `description`: etiqueta y explicación para selector y paleta.
- `baseMode`: `BUILD` o `PLAN`; hereda la política central de capacidades (BUILD permite mutaciones; PLAN es read-only).
- `prompt`: instrucciones adicionales, limitadas por el host.
- `disabledTools`: tools que se quitan del catálogo y se bloquean también en ejecución.

Las tools JS pueden declararse con `readOnly: true` (o `permission: "read"`) para que el modo PLAN las anuncie. El modo PLAN excluye tools de plugin sin esa marca; la marca es metadata confiable del autor del plugin, no un sandbox.

El ID se guarda en `SessionEntity.mode`; selecciona el modo con el selector, `/mode <id>` o `/agent <id>`. Si el plugin se descarga, la sesión mantiene el ID pero el host cae de forma segura al modo BUILD visualmente y avisa al agente para no asumir que el modo extensional sigue activo. No uses `disabledTools` para permitir más capacidades que `baseMode`; para un perfil más restrictivo elige PLAN.

### Agentes, prompts y workflows

`agents` puede ser objeto por ID o lista de definiciones `{ id, description, mode, baseMode, model, prompt, maxSteps, disabledTools }`. `mode` acepta `primary`, `subagent` o `all`; los dos últimos papeles pueden aparecer al delegar con `task`, mientras `primary`/`all` se muestran en el selector. `baseMode` (`BUILD`/`PLAN`) hereda las restricciones del kernel; `maxSteps` se limita a 1–20 y las tools bloqueadas también se comprueban al ejecutar.

`prompts` aporta textos estáticos `{ id, label, description, prompt }`; seleccionar uno envía el texto como un mensaje del usuario y usa el ciclo normal de tools/permisos. JSON declarativo también admite `workflows` con `{ label, description, prompt }`, tratados igual pero listados como flujo. Máximo 80 por tipo/plugin y 8000 caracteres por texto. En JS/TS `workflows` son callbacks `{ id, label, description, execute(context) }` que se invocan solo por selección y reciben `directory`/`worktree`; salida hasta 4000 caracteres. Los callbacks JS de UI/workflows son código confiable y no pasan por los permisos granulares de tools. Para operaciones que deban confirmarse, implementa tools de plugin y usa el executor host.

### Acciones de UI

`ui.actions` es una lista de acciones declarativas: `{ id, label, description, execute(context) }`. Se presentan como comandos de plugin en la paleta Compose; no se dibuja UI arbitraria ni se aceptan layouts, HTML o código Android. Al seleccionarlas, el host ejecuta `execute` dentro del runtime JS y entrega `directory`/`worktree`; muestra el texto devuelto como estado de la app. La acción requiere interacción explícita del usuario.

## Kernel y siguientes extensiones

Mantén estable el contrato del kernel y agrega capacidades por registro: `AgentModeDefinition`, agentes, tools, hooks, `PluginPrompt`, `PluginWorkflow` y `PluginUiAction`. Un nuevo tipo de contribución requiere: modelo tipado, validación de manifest, registro/reload, callback acotado, representación de UI controlada, política de permisos, documentación `app_docs`, pruebas y fallback si el plugin desaparece. No conviertas una string aportada por un plugin en permiso efectivo sin validación del executor.
