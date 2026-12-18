import { test, describe } from "node:test";
import assert from "node:assert/strict";
import {
  classifyError,
  isValidFreeModel,
  injectPreamble,
  streamChat,
  SessionManager,
  resetPacingForTests
} from "../vendor/opencode/opencode-free.js";

describe("Política de reintentos, errores tipados y validaciones", () => {
  test("403 se clasifica como free_tier_rejected sin reintento ciego", () => {
    const res = classifyError(403, "FreeTierError: OpenCode free tier can only be used from within OpenCode");
    assert.equal(res.type, "free_tier_rejected");
    assert.equal(res.retryable, false);
    assert.equal(res.error.code, "free_tier_rejected");
    assert.ok(res.error.message.includes("403"));
  });

  test("426 se clasifica como upgrade_required sin reintento ciego", () => {
    const res = classifyError(426, "Upgrade Required");
    assert.equal(res.type, "upgrade_required");
    assert.equal(res.retryable, false);
    assert.equal(res.error.code, "upgrade_required");
  });

  test("401 se clasifica como invalid_credential sin reintento ciego", () => {
    const res = classifyError(401, "Unauthorized: bad key");
    assert.equal(res.type, "invalid_credential");
    assert.equal(res.retryable, false);
    assert.equal(res.error.code, "invalid_credential");
  });

  test("429 FreeUsageLimitError marca rotateIdentity: true", () => {
    const res = classifyError(429, "FreeUsageLimitError: Free usage limit reached");
    assert.equal(res.type, "quota_exceeded");
    assert.equal(res.retryable, true);
    assert.equal(res.rotateIdentity, true);
    assert.equal(res.error.code, "rate_limited");
  });

  test("429 overloaded marca rotateIdentity: false y reintenta con misma identidad", () => {
    const res = classifyError(429, "The inference service is overloaded. Please try again later.");
    assert.equal(res.type, "overloaded");
    assert.equal(res.retryable, true);
    assert.equal(res.rotateIdentity, false);
    assert.equal(res.error.code, "rate_limited");
  });

  test("5xx se clasifica como gateway_error con reintento", () => {
    const res502 = classifyError(502, "Bad Gateway");
    assert.equal(res502.type, "gateway_error");
    assert.equal(res502.retryable, true);
    assert.equal(res502.error.code, "gateway_error");

    const res503 = classifyError(503, "Service Unavailable");
    assert.equal(res503.type, "gateway_error");
    assert.equal(res503.retryable, true);
  });

  test("Rechazo local de modelos que no terminan en -free ni son big-pickle", () => {
    assert.ok(isValidFreeModel("deepseek-v4.1-flash-free"));
    assert.ok(isValidFreeModel("big-pickle"));
    assert.ok(isValidFreeModel("muse-ember-1.1-free"));
    assert.ok(isValidFreeModel("mimo-v2.6-flash-free"));

    assert.equal(isValidFreeModel("gpt-5"), false);
    assert.equal(isValidFreeModel("claude-sonnet-4"), false);
    assert.equal(isValidFreeModel("o3-mini"), false);
    assert.equal(isValidFreeModel("deepseek-chat"), false);
  });

  test("streamChat lanza error local inmediato si se solicita un modelo de pago", async () => {
    let threw = false;
    try {
      const it = streamChat({
        model: "gpt-5",
        messages: [{ role: "user", content: "hola" }]
      });
      await it.next();
    } catch (err) {
      threw = true;
      assert.equal(err.code, "invalid_model");
      assert.ok(err.message.includes("carril opencode-free solo admite modelos gratuitos"));
    }
    assert.ok(threw, "Debió rechazar localmente el modelo de pago");
  });

  test("Inyección de preámbulo es idempotente", () => {
    const msgs = [{ role: "user", content: "Hola agente" }];
    const injected1 = injectPreamble(msgs, "PREAMBLE TEST: You are an AI agent running in OpenCode");
    assert.equal(injected1.length, 2);
    assert.equal(injected1[0].role, "system");
    assert.ok(injected1[0].content.includes("You are an AI agent running in OpenCode"));

    // Segunda inyección no debe duplicar
    const injected2 = injectPreamble(injected1, "PREAMBLE TEST: You are an AI agent running in OpenCode");
    assert.equal(injected2.length, 2);
    assert.equal(injected2[0].content, injected1[0].content);
  });

  test("429 de cuota fuerza rotación de identidad y reintento exitoso", async () => {
    resetPacingForTests();
    const sessionManager = new SessionManager();
    const convId = "test_quota_rotation";
    const initialIdentity = sessionManager.get(convId);

    let calls = 0;
    const recordedIdentities = [];

    const mockFetch = async (url, options) => {
      calls++;
      const headers = options.headers;
      recordedIdentities.push({
        session: headers["x-opencode-session"],
        project: headers["x-opencode-project"]
      });

      if (calls === 1) {
        // Primer intento: 429 cuota agotada
        return {
          ok: false,
          status: 429,
          text: async () => "FreeUsageLimitError: Free usage limit reached for this session."
        };
      }

      // Segundo intento: 200 OK con identidad nueva
      const sseBody = [
        `data: {"choices":[{"delta":{"content":"¡Hola desde el reintento!"}}]}\n\n`,
        `data: [DONE]\n\n`
      ];

      return {
        ok: true,
        status: 200,
        body: (async function* () {
          for (const line of sseBody) yield line;
        })()
      };
    };

    const deltas = [];
    const stream = streamChat({
      model: "deepseek-v4.1-flash-free",
      messages: [{ role: "user", content: "hola" }],
      conversationId: convId,
      sessionManager,
      fetchFn: mockFetch
    });

    for await (const ev of stream) {
      if (ev.type === "text_delta") deltas.push(ev.content);
    }

    assert.equal(calls, 2, "Debió reintentar exactamente una vez tras rotar identidad");
    assert.equal(deltas.join(""), "¡Hola desde el reintento!");

    // La identidad del segundo intento debe diferir de la del primero
    assert.equal(recordedIdentities[0].session, initialIdentity.sessionId);
    assert.notEqual(recordedIdentities[1].session, initialIdentity.sessionId);
    assert.notEqual(recordedIdentities[1].project, initialIdentity.projectId);
  });
});
