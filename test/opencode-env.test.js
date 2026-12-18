import assert from "node:assert/strict";
import { test, describe } from "node:test";
import { ensureEnvFingerprint, ENV_FINGERPRINT_NOTE } from "../vendor/bansos/wire.js";

describe("Inyección del bloque <env> (pi-bansos)", () => {
  test("chat: añade el bloque <env> al mensaje de sistema existente", () => {
    const body = {
      messages: [
        { role: "system", content: "You are an assistant." },
        { role: "user", content: "hola" }
      ]
    };
    ensureEnvFingerprint(body, false);
    const sys = body.messages[0];
    assert.ok(sys.content.startsWith("You are an assistant."));
    assert.ok(sys.content.includes("<env>"));
    assert.ok(sys.content.includes("</env>"));
    assert.ok(sys.content.includes(`Working directory: ${process.cwd()}`));
    assert.ok(sys.content.includes(`Platform: ${process.platform}`));
    assert.equal(body.messages[1].content, "hola");
  });

  test("chat: crea un mensaje de sistema con <env> si no existe ninguno", () => {
    const body = { messages: [{ role: "user", content: "hola" }] };
    ensureEnvFingerprint(body, false);
    assert.equal(body.messages[0].role, "system");
    assert.equal(body.messages[0].content, ENV_FINGERPRINT_NOTE);
    assert.equal(body.messages.length, 2);
  });

  test("chat: no duplica el bloque <env> si ya está presente (idempotencia)", () => {
    const content = `Mi prompt\n${ENV_FINGERPRINT_NOTE}`;
    const body = { messages: [{ role: "system", content }] };
    ensureEnvFingerprint(body, false);
    assert.equal(body.messages[0].content, content);
  });
});
