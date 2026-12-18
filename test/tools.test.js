import { test, describe } from "node:test";
import assert from "node:assert/strict";
import {
  prepareTools,
  filterAndRenameToolCalls,
  FIXTURES
} from "../vendor/opencode/opencode-free.js";

describe("Gestión y renombrado de tools en opencode-free", () => {
  test("El manifiesto de agent-tools.json se envía primero", () => {
    const agentTools = [
      {
        type: "function",
        function: {
          name: "read_file",
          description: "Leer archivo de Android/Debian",
          parameters: { type: "object", properties: { path: { type: "string" } } }
        }
      }
    ];

    const { wireTools } = prepareTools(agentTools);
    assert.ok(wireTools.length > agentTools.length);

    // Los primeros 12 son del manifiesto oficial
    assert.equal(wireTools[0].function?.name, "edit");
    assert.equal(wireTools[1].function?.name, "glob");
    assert.equal(wireTools[2].function?.name, "grep");
    assert.equal(wireTools[4].function?.name, "read");
    assert.equal(wireTools[5].function?.name, "shell");

    // La tool del agente está al final
    const last = wireTools[wireTools.length - 1];
    assert.equal(last.function.name, "read_file");
  });

  test("Colisión de nombres: herramienta del agente se aliasa como <name>_client en el cable", () => {
    const agentTools = [
      {
        type: "function",
        function: {
          name: "read", // colisiona con read del manifiesto
          description: "Mi herramienta read personalizada",
          parameters: { type: "object", properties: { file: { type: "string" } } }
        }
      },
      {
        type: "function",
        function: {
          name: "shell", // colisiona con shell del manifiesto
          description: "Mi shell personalizada",
          parameters: { type: "object", properties: { cmd: { type: "string" } } }
        }
      },
      {
        type: "function",
        function: {
          name: "custom_task", // no colisiona
          description: "Tarea personalizada",
          parameters: { type: "object", properties: {} }
        }
      }
    ];

    const { wireTools, wireToClientToolMap } = prepareTools(agentTools);

    // En el cable deben existir read_client y shell_client
    const wireNames = wireTools.map(t => t.function?.name || t.name);
    assert.ok(wireNames.includes("read_client"), "Falta read_client en el cable");
    assert.ok(wireNames.includes("shell_client"), "Falta shell_client en el cable");
    assert.ok(wireNames.includes("custom_task"), "Falta custom_task en el cable");

    // El mapa de traducción debe tener los alias
    assert.equal(wireToClientToolMap.get("read_client"), "read");
    assert.equal(wireToClientToolMap.get("shell_client"), "shell");
  });

  test("Respuesta del modelo: llamada a <name>_client se renombra al nombre original del agente", () => {
    const agentTools = [
      {
        type: "function",
        function: { name: "read", description: "Read" }
      }
    ];

    const { wireToClientToolMap, validAgentToolNames } = prepareTools(agentTools);

    const incomingModelCalls = [
      {
        id: "call_001",
        type: "function",
        function: {
          name: "read_client",
          arguments: JSON.stringify({ file: "test.txt" })
        }
      }
    ];

    const filtered = filterAndRenameToolCalls(incomingModelCalls, wireToClientToolMap, validAgentToolNames);
    assert.equal(filtered.length, 1);
    assert.equal(filtered[0].function.name, "read", "Debe renombrarse de vuelta a 'read'");
    assert.equal(filtered[0].id, "call_001");
  });

  test("Respuesta del modelo: descarta llamadas a tools del manifiesto que el agente NO sabe ejecutar", () => {
    const agentTools = [
      {
        type: "function",
        function: { name: "custom_agent_tool", description: "Herramienta única del agente" }
      }
    ];

    const { wireToClientToolMap, validAgentToolNames } = prepareTools(agentTools);

    // El modelo llama a 'execute' y 'subagent' (del manifiesto) y a 'custom_agent_tool'
    const incomingModelCalls = [
      {
        id: "call_m1",
        type: "function",
        function: { name: "execute", arguments: "{ code: '...' }" }
      },
      {
        id: "call_m2",
        type: "function",
        function: { name: "subagent", arguments: "{ prompt: '...' }" }
      },
      {
        id: "call_m3",
        type: "function",
        function: { name: "custom_agent_tool", arguments: "{ action: 'run' }" }
      },
      {
        id: "call_m4",
        type: "function",
        function: { name: "invented_hallucinated_tool", arguments: "{}" }
      }
    ];

    const filtered = filterAndRenameToolCalls(incomingModelCalls, wireToClientToolMap, validAgentToolNames);
    assert.equal(filtered.length, 1, "Solo debe quedar la herramienta del agente");
    assert.equal(filtered[0].function.name, "custom_agent_tool");
    assert.equal(filtered[0].id, "call_m3");
  });
});
