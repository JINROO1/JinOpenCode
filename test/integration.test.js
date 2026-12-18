import { test, describe } from "node:test";
import assert from "node:assert/strict";
import {
  OPENCODE_FREE_ENDPOINT,
  buildHeaders,
  generateSessionId,
  computeProjectId,
  injectPreamble,
  prepareTools,
  FIXTURES
} from "../vendor/opencode/opencode-free.js";

describe("Test de integración con el gateway (se salta si no hay red)", () => {
  test("Petición real contra opencode.ai (o skip si no hay red / sandbox cerrado)", async (t) => {
    let networkAvailable = false;
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 4000);

    try {
      const probe = await fetch(OPENCODE_FREE_ENDPOINT, {
        method: "HEAD",
        signal: controller.signal
      });
      networkAvailable = true;
    } catch (err) {
      // Red no alcanzable en el sandbox (egress restringido o timeout)
      networkAvailable = false;
    } finally {
      clearTimeout(timeout);
    }

    if (!networkAvailable) {
      t.skip("Red no disponible o egress hacia opencode.ai restringido en este entorno. Saltando test de integración en vivo.");
      return;
    }

    // Si hay red, ejecutar la petición con la forma canónica v2
    const sid = generateSessionId();
    const pid = computeProjectId();
    const headers = buildHeaders({ sessionId: sid, projectId: pid });
    const msgs = injectPreamble([{ role: "user", content: "hola" }]);
    const { wireTools } = prepareTools();

    const response = await fetch(OPENCODE_FREE_ENDPOINT, {
      method: "POST",
      headers,
      body: JSON.stringify({
        model: "deepseek-v4.1-flash-free",
        stream: true,
        messages: msgs,
        tools: wireTools,
        tool_choice: "auto"
      })
    });

    assert.ok(response.status === 200 || response.status === 429, `Status inesperado: ${response.status}`);
  });
});
