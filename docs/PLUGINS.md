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

Para `args`, usa JSON Schema (`{ type: "object", properties: {...}, required: [...] }`) o descriptores simples (`{ field: { type: "string", description: "...", isOptional: true } }`). No dependas de Zod ni de transformaciones complejas de tipos sin probarlas con el runtime instalado.

## 3. Plugins JSON declarativos

Para una regla sencilla o una tool de shell sin Node, crea `.opencode/plugins/safety.plugin.json` (también se aceptan archivos `.json` en esa carpeta):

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

`beforeToolRules` acepta `tool` (nombre exacto o `*`), `argRegex`, `action: "deny"` y `message`. Las tools declarativas requieren `command`; sus argumentos se sustituyen mediante `{{nombre}}`. Como la sustitución se ejecuta en shell, no uses este mecanismo con valores no confiables. Para lógica compleja, validación rigurosa o llamadas API, prefiere una tool JS que valide cada argumento.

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
| `.plugin.json` | Extensión propia simplificada: `beforeToolRules` y tools de shell |
| `permission.ask`, auth providers, TUI/UI APIs, servicios del cliente SDK, hooks de otros ciclos y APIs experimentales no listadas | No conectados/no garantizados |

Un plugin upstream que use APIs no listadas puede no funcionar aunque su sintaxis sea válida. Los plugins son código ejecutable y no están aislados en un sandbox; instala solo código de confianza y revísalo antes de recargarlo.
