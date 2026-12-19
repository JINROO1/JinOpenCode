# Plugin architecture evolution

JinOpenCode is moving toward a plugin-oriented kernel. The host owns lifecycle, permissions, session persistence, event delivery, and Compose rendering; plugins contribute capabilities through validated registries.

## Current extension contracts

- `AgentModeDefinition`: custom mode ID, label, description, BUILD/PLAN base policy, prompt additions, and additional disabled tools.
- Plugin agent profiles map onto `CustomAgentSpec` for primary selection or subagent delegation; they carry prompt/model, step cap, role and further disabled tools.
- `PluginDiscoveredTool`: model-callable plugin tool with a JSON schema and runtime callback.
- `PluginUiAction`: user-triggered command-palette action routed through the plugin JSON-RPC host.
- `PluginUiSection`/`PluginUiElement`: declarative content model rendered inside Compose-owned extension sections, restricted to an allowlisted element schema.
- `PluginWorkflow`: named plugin callback exposed in the command palette; explicit user selection invokes it through the worker.
- `PluginPrompt`: named static prompt contribution; selecting it submits its content as the user's prompt through the normal chat/tool permission loop.
- hooks: `tool.execute.before/after`, `chat.message`, `experimental.chat.system.transform`, and `event`.
- declarative JSON supports before-tool deny rules, shell tools, custom modes, plugin agents, static prompts, and prompt-based workflows.

JS/TS plugin factory shape:

```js
export default async (context) => ({
  modes: {
    review: {
      label: "REVIEW",
      description: "Analiza cambios sin editarlos",
      baseMode: "PLAN",
      prompt: "Identifica bugs con archivo, línea y evidencia.",
      disabledTools: ["websearch"]
    }
  },
  ui: {
    actions: [{
      id: "hello",
      label: "Saludar",
      description: "Ejemplo de acción del plugin",
      execute: async ({ directory }) => `Workspace: ${directory}`
    }],
    sections: [{
      id: "status",
      title: "Estado del plugin",
      description: "Panel declarativo",
      elements: [
        { type: "heading", text: "Workspace" },
        { type: "text", text: "Resumen en texto plano" },
        { type: "prompt", label: "Analizar", prompt: "Analiza el workspace con las herramientas disponibles." },
        { type: "workflow", label: "Auditar", workflow: "audit" },
        { type: "action", label: "Saludar", action: "hello" }
      ]
    }]
  },
  workflows: {
    audit: {
      label: "Auditar workspace",
      description: "Ejecuta un flujo de revisión manual",
      execute: async ({ directory }) => `Revisión iniciada en ${directory}`
    }
  },
  agents: {
    reviewer: {
      description: "Revisa riesgos y evidencia",
      mode: "primary",
      baseMode: "PLAN",
      prompt: "Prioriza fallos verificables; no edites archivos.",
      disabledTools: ["bash", "write_file", "edit_file", "patch_file", "delete_file", "git_commit"]
    },
    explorer: {
      description: "Explora el repositorio para una tarea delegada",
      mode: "subagent",
      maxSteps: 5
    }
  },
  prompts: {
    inspect: {
      label: "Inspección segura",
      description: "Revisión sin editar",
      prompt: "Inspecciona cambios y reporta riesgos con evidencia. No edites archivos."
    }
  },
  tool: {
    hello_tool: {
      description: "Ejemplo de tool",
      args: {},
      execute: async () => "hola"
    }
  }
});
```

The UI renders these contributions using Compose-owned slots. `ui.sections` creates new entries inside the app's Extensions destination; its allowlisted blocks are text, headings, dividers, prompt buttons, and references to registered workflows. JS/TS sections may also reference registered `ui.actions`; JSON sections are static and use the text/prompt/workflow subset. Never load arbitrary Compose code, HTML or Android classes from Debian. UI actions and named workflows execute only after explicit user selection, through the plugin worker. Workflows receive `directory` and `worktree`; output is capped at 4000 characters. These callbacks do not go through per-tool permission prompts; route workspace operations that need host approval through registered tools. Plugins are trusted executable code, not sandboxed; inspect them first.

## Agent access to documentation

The docs in `app/src/main/assets/agent_docs/` are packaged with the Android app. The `app_docs` tool reads topics on demand: `overview`, `plugin_architecture`, `modes_and_permissions`, `tools_and_workflows`, `ui_extensions`, `providers_and_streaming`, `sessions_and_storage`, `networking_and_local_api`, and `testing_and_build`. Keep these topic files updated whenever a contract or extension point changes. The system prompt instructs the agent to load the relevant topic before architecture changes.

## Adding a new capability

1. Define an immutable, typed contribution model and stable ID.
2. Parse with size/format constraints; namespace plugin callbacks; first valid contribution wins on duplicate IDs.
3. Register/unregister during plugin reload and clean up worker references.
4. Render only in a known UI slot or schema; callbacks must go through the host.
5. Apply permission policy both when advertising capabilities and at execution time.
6. Document the behavior in both bundled agent docs and user-facing docs.
7. Add tests for valid, invalid, duplicate, unloaded, denied, and callback-failure cases.
