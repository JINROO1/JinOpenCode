# Plugins de OpenCode en JinOpenCode (compatibilidad v2)

Esta guía describe cómo configurar, crear, cargar y diagnosticar plugins desde el workspace Android/Debian. JinOpenCode implementa una **capa de compatibilidad con el formato de plugins de OpenCode**, no el runtime upstream completo. Antes de asumir que un hook o API está disponible, consulta la matriz de compatibilidad al final.

## 1. Dónde se descubren

Se cargan archivos directos (no subdirectorios recursivos) con estas extensiones:

- Proyecto: `<workspace>/.opencode/plugins/*.{js,mjs,cjs,ts,json}` y el alias heredado `<workspace>/.opencode/plugin/`.
- Usuario Debian: `/root/.config/opencode/plugins/*.{js,mjs,cjs,ts,json}`.
- Paquetes npm: entradas de texto en el array `plugin` de `opencode.json` o `opencode.jsonc`.

Los archivos del workspace prevalecen sobre los globales si tienen el mismo nombre. Mantén nombres de archivo distintos para evitar colisiones. El runtime JS/TS requiere Node.js o Bun instalado dentro del Debian PRoot; los plugins JSON declarativos no requieren Node.

Ejemplo de configuración de paquete:

```json
{
  "plugin": ["@acme/opencode-audit"]
}
```

Instala la dependencia en el proyecto Debian para que Node pueda resolverla desde el workspace (por ejemplo, ejecuta `npm install @acme/opencode-audit` en el workspace). Después, usa `/plugins` o el botón **Recargar** en Ajustes → Modelos, Plugins & Temas. La app no instala automáticamente paquetes listados en `plugin`.

## 2. Forma de un plugin JavaScript

Un plugin exporta por defecto (o como export nombrado) una factory async que recibe el contexto y devuelve un objeto de hooks y/o tools. Escribe el archivo, por ejemplo, en `.opencode/plugins/workspace_tools.js`:

```js
export default async ({ project, client, $, directory, worktree }) => ({
  "tool.execute.before": async (input, output) => {
    if (input.tool === "bash" && /\brm\s+-rf\s+\//.test(output.args?.command ?? "")) {
      throw new Error("Comando destructivo rechazado por el plugin");
    }
  },

  "tool.execute.after": async (input, output) => {
    // output.output es el texto que verá el agente tras ejecutar la herramienta.
    if (input.tool === "git_status") output.output += "\n[revisado por el plugin]";
  },

  "chat.message": async (input, output) => {
    // output.text contiene el mensaje de usuario que se enviará al agente.
  },

  "experimental.chat.system.transform": async (input, output) => {
    // output.system es un array de bloques de texto del system prompt.
  },

  event: async ({ event }) => {
    // Observa eventos emitidos por la app, por ejemplo session.created/tool.executed.
  },

  tool: {
    workspace_summary: {
      description: "Resume el directorio del workspace",
      args: {
        limit: { type: "string", description: "Número máximo de entradas", isOptional: true }
      },
      execute: async ({ limit = "30" }, context) => {
        const res = await $`find ${context.directory} -maxdepth 2 -type f | head -n ${limit}`;
        return res.stdout || "No hay archivos que mostrar";
      }
    }
  }
});
```

### Contexto y datos de hooks

La factory recibe `project` (`worktree`, `name`), `directory`, `worktree`, `client.app.log()` (stub sin salida) y `$`, un helper de shell estilo tagged-template. `$` ejecuta en Debian con el workspace como directorio de trabajo y devuelve `{ stdout, stderr, exitCode, text() }`. Trata el helper como ejecución de comandos con privilegios del usuario: no interpolar datos externos sin validarlos.

- `tool.execute.before(input, output)`: `input` incluye `tool` y `sessionID`; `output.args` contiene los argumentos. Modifica `output.args` para ajustar argumentos o lanza una excepción para bloquear la herramienta.
- `tool.execute.after(input, output)`: `output` incluye `title` y `output` (texto de resultado). Modifica `output.output` para cambiar lo que recibe el agente.
- `chat.message(input, output)`: puede modificar `output.text` antes de enviar el mensaje del usuario al modelo.
- `experimental.chat.system.transform(input, output)`: `output.system` es una lista de textos del prompt del sistema; puede transformarse.
- `event({ event })`: recibe el evento emitido y sus propiedades; es observacional.
- `tool`: cada tool debe definir `description`, `args` y `execute(args, context)`. El contexto de ejecución contiene `sessionID`, `directory` y `worktree`. El resultado puede ser una cadena o un valor serializable a JSON.

Para `args`, usa JSON Schema (`{ type: "object", properties: {...}, required: [...] }`) o descriptores simples (`{ field: { type: "string", description: "...", isOptional: true } }`). Marca una tool como `readOnly: true` (o `permission: "read"`) solo si no ejecuta mutaciones ni efectos; PLAN solo incluye tools de plugin con esa marca. No dependas de Zod ni de transformaciones complejas de tipos sin probarlas con el runtime instalado.

## 3. Plugins JSON declarativos

Para reglas sencillas, prompts estáticos, perfiles de agente, modos, workflows de prompt, secciones UI y tools de shell sin Node, crea `.opencode/plugins/safety.plugin.json` (también se aceptan archivos `.json` en esa carpeta):

```json
{
  "name": "workspace-safety",
  "beforeToolRules": [
    {
      "tool": "bash",
      "argRegex": "rm\\s+-rf\\s+/",
      "action": "deny",
      "message": "El plugin bloqueó la eliminación de la raíz."
    }
  ],
  "prompts": {
    "review_request": {
      "label": "Revisión con evidencia",
      "description": "Prompt reutilizable",
      "prompt": "Inspecciona cambios y reporta hallazgos; no edites."
    }
  },
  "workflows": {
    "audit_workspace": {
      "label": "Auditar workspace",
      "description": "Revisión multi-paso con herramientas aprobadas",
      "prompt": "Audita el workspace paso a paso. Usa solo herramientas disponibles y pide aprobación cuando corresponda."
    }
  },
  "ui": {
    "sections": {
      "audit_dashboard": {
        "title": "Auditoría",
        "description": "Panel de revisión",
        "icon": "code",
        "elements": [
          { "type": "heading", "text": "Estado" },
          { "type": "text", "text": "Resumen de revisión." },
          { "type": "prompt", "label": "Analizar", "prompt": "Analiza cambios sin editar archivos." },
          { "type": "workflow", "label": "Auditoría completa", "workflow": "audit_workspace" }
        ]
      }
    }
  },
  "agents": {
    "readonly_auditor": {
      "mode": "primary",
      "baseMode": "PLAN",
      "description": "Auditor de solo lectura",
      "prompt": "Prioriza defectos verificables.",
      "maxSteps": 5,
      "disabledTools": ["websearch"]
    }
  },
  "tools": {
    "show_workspace": {
      "description": "Muestra las primeras líneas del listado del workspace",
      "inputSchema": {
        "type": "object",
        "properties": {
          "limit": { "type": "string", "description": "Número de líneas" }
        }
      },
      "command": "find . -maxdepth 2 -type f | head -n \"{{limit}}\""
    }
  }
}
```

`beforeToolRules` acepta `tool` (nombre exacto o `*`), `argRegex`, `action: "deny"` y `message`. Las tools declarativas requieren `command`; sus argumentos se sustituyen mediante `{{nombre}}`. Como la sustitución se ejecuta en shell, no uses este mecanismo con valores no confiables. `agents`, `prompts` y `workflows` aceptan objetos por ID o listas; la app los namespacia con el nombre del plugin, limita prompts/workflow prompts a 8000 caracteres y cada contribución a 80 por plugin. `ui.sections` también acepta objeto/lista, hasta 12 secciones por plugin y 40 elementos por sección. JSON admite headings, texto, divisores y botones para prompts/workflows; JS/TS también puede incluir botones que invoquen `ui.actions` registradas. Referencias inválidas se ignoran. Los workflows JSON se envían como petición del usuario al ciclo del agente, por lo que las herramientas siguen sujetas a los permisos del host. Para lógica compleja, validación rigurosa o llamadas API, prefiere una tool JS que valide cada argumento.

## 4. Ciclo de trabajo recomendado para el agente

1. Inspeccionar `opencode.json`/`opencode.jsonc`, los archivos de `.opencode/plugins/` y el estado mostrado en la tarjeta de Plugins.
2. No reemplazar ni sobrescribir plugins existentes; identificar primero sus exports, hooks y efectos secundarios.
3. Acordar permisos y riesgos antes de añadir comandos shell, modificar argumentos, acceder a red o escribir fuera del workspace.
4. Crear un plugin pequeño, usar nombres de tools únicos y declarar descripciones/esquemas claros para que el modelo sepa cuándo invocarlo.
5. Recargar con `/plugins`; revisar el estado, hooks, tools y errores que aparecen en la tarjeta.
6. Probar primero un caso seguro y un caso de rechazo. Confirmar que la tool aparece al modelo y que el output llega al chat.
7. No reportar compatibilidad con OpenCode upstream hasta probar el plugin en este runtime concreto.

## 5. Diagnóstico

- **No aparece el plugin JS/TS:** instalar Node/Bun con el botón de Ajustes, confirmar que el archivo está directamente en la carpeta admitida y pulsar `/plugins`.
- **Paquete no resoluble:** comprobar que el nombre está en `plugin` y que está instalado en el `node_modules` del workspace activo. El host resuelve paquetes desde ese proyecto.
- **Error de sintaxis TS en Node:** usar `.js` o Bun. El fallback de Node transpila solo TypeScript básico; no es `tsc` ni un bundler.
- **El plugin carga pero la tool no aparece:** exportar la factory, devolver `tool: { nombre: { description, args, execute } }` y verificar que `execute` sea función.
- **La edición no surte efecto:** volver a cargar `/plugins`; se destruye el host anterior y se inicia de nuevo.
- **Una tool falla al ejecutarse:** revisar el mensaje de error en la tarjeta/chat, comprobar el runtime y validar los argumentos antes de invocar shell o red.

## 6. Compatibilidad y límites explícitos

| Funcionalidad | Estado en JinOpenCode |
| --- | --- |
| Factories default o export nombrado | Compatible |
| Plugins JS/MJS/CJS locales | Compatible mediante Node/Bun |
| Plugins TS locales | Bun directo; en Node, transpilation básica solamente |
| Paquetes npm listados en `plugin` | Compatible si están instalados y resolubles desde el workspace |
| `tool.execute.before`, `tool.execute.after` | Compatible; before puede transformar args o bloquear lanzando error |
| `chat.message`, `experimental.chat.system.transform`, `event` | Compatible de forma básica, según las estructuras documentadas arriba |
| Tool declarativa `tool` | Compatible con `description`, `args`/`parameters` y `execute` |
| `workflows` de extensión JinOpenCode | JS/TS: callback manual desde la paleta, output de 4000 caracteres; JSON: workflow declarativo con prompt estático que pasa por el loop de permisos |
| `prompts` de extensión JinOpenCode | Compatible como objeto o lista de prompts estáticos (hasta 8000 caracteres), enviados como solicitud del usuario al seleccionarlos |
| `ui.sections` de extensión JinOpenCode | Secciones nuevas declarativas en destino Extensiones; Compose renderiza solo elementos allowlist, no código/HTML del plugin |
| `.plugin.json` | Extensión propia simplificada: `beforeToolRules`, modos/agentes, prompts, workflows de prompt, `ui.sections` y tools de shell |
| `permission.ask`, auth providers, TUI/UI APIs, servicios del cliente SDK, hooks de otros ciclos y APIs experimentales no listadas | No conectados/no garantizados |

Un plugin upstream que use APIs no listadas puede no funcionar aunque su sintaxis sea válida. Los plugins son código ejecutable y no están aislados en un sandbox; instala solo código de confianza y revísalo antes de recargarlo.

## Modos y acciones de interfaz aportados por plugins

La app permite que un plugin agregue modos seleccionables, acciones de interfaz y flujos nombrados en la paleta Compose. Los flujos se exponen como objeto por ID o como lista de definiciones y se ejecutan solo por selección explícita del usuario:

```js
export default async () => ({
  modes: {
    review: {
      label: "REVIEW",
      description: "Auditoría de código sin editar",
      baseMode: "PLAN",
      prompt: "Busca defectos y reporta ubicación y evidencia.",
      disabledTools: ["websearch"]
    }
  },
  ui: {
    actions: [{
      id: "summary",
      label: "Resumen del workspace",
      description: "Muestra un resumen desde el plugin",
      execute: async ({ directory }) => `Workspace: ${directory}`
    }],
    sections: [{
      id: "dashboard",
      title: "Panel de auditoría",
      description: "Resumen y acciones de revisión",
      icon: "code",
      elements: [
        { type: "heading", text: "Estado del workspace" },
        { type: "text", text: "El agente puede revisar cambios y reportar riesgos." },
        { type: "prompt", label: "Revisar cambios", prompt: "Revisa los cambios sin editar archivos." },
        { type: "workflow", label: "Auditoría completa", workflow: "audit" },
        { type: "action", label: "Información", action: "summary" }
      ]
    }]
  },
  workflows: {
    audit: {
      label: "Auditar workspace",
      description: "Inicia una revisión manual",
      execute: async ({ directory, worktree }) => `Revisión: ${directory} (${worktree})`
    }
  },
  agents: {
    reviewer: {
      description: "Revisa riesgos y evidencia sin editar",
      mode: "primary",
      baseMode: "PLAN",
      prompt: "Prioriza hallazgos verificables y cita rutas.",
      disabledTools: ["bash", "write_file", "edit_file", "patch_file", "delete_file", "git_commit"]
    },
    explorer: {
      description: "Agente de exploración para tareas delegadas",
      mode: "subagent",
      maxSteps: 5
    }
  },
  prompts: {
    inspect: {
      label: "Inspección segura",
      description: "Revisa cambios sin editar",
      prompt: "Inspecciona los cambios y reporta hallazgos con evidencia. No edites archivos."
    }
  }
});
```

`modes` se presenta en el selector de modo y en la paleta; se activa también con `/mode review`. Cada modo hereda el conjunto seguro de `BUILD` o `PLAN`, añade `prompt` y puede restringir herramientas con `disabledTools`; los plugins nunca amplían permisos mediante esta propiedad. `ui.actions` aparece como acción bajo demanda en la paleta. `workflows` permite publicar ejecuciones nombradas con `execute(context)`, donde el contexto incluye `directory` y `worktree`; las acciones y flujos solo se invocan al seleccionarlos y su salida se limita. Los callbacks se ejecutan como código confiable del plugin y no pasan por el permiso granular del executor. Para operaciones que requieran confirmación granular, declara tools y deja que el agente las invoque por el flujo de permisos de la app. `prompts` ofrece textos estáticos reutilizables: al seleccionarlos, se envían como solicitud del usuario por la ruta normal del chat. `agents` acepta definiciones como objeto o lista con `description`, `mode` (`primary`, `subagent` o `all`), `baseMode` (`BUILD`/`PLAN`), `prompt`, `model`, `maxSteps` y `disabledTools`: `primary`/`all` aparecen como agentes seleccionables y `subagent` se ofrece al tool de delegación. Limita `maxSteps` (1–20); `disabledTools` solo restringe capabilities y no concede permisos. `ui.sections` declara secciones visibles en el destino Extensiones de la app: el host renderiza texto/títulos/divisores y botones de prompt/tool-action/workflow como componentes Compose controlados; no se cargan composables, HTML ni clases Android del plugin.

La documentación que el agente lee dentro de la aplicación está empaquetada en `app/src/main/assets/agent_docs/` y se consulta mediante la herramienta `app_docs(topic)`. Mantén esos topics alineados con cambios en APIs y permisos.
