import { test, describe } from "node:test";
import assert from "node:assert/strict";
import {
  SessionManager,
  generateSessionId,
  isValidSessionId
} from "../vendor/opencode/opencode-free.js";

describe("Caché de sesión estable por conversación", () => {
  test("La misma conversación reutiliza el mismo session id en todos los turnos", () => {
    const manager = new SessionManager(60000, 100);
    const convId = "conv_12345";

    const turn1 = manager.get(convId);
    const turn2 = manager.get(convId);
    const turn3 = manager.get(convId);

    assert.equal(turn1.sessionId, turn2.sessionId, "Turno 2 debe tener el mismo session ID");
    assert.equal(turn1.sessionId, turn3.sessionId, "Turno 3 debe tener el mismo session ID");
    assert.equal(turn1.projectId, turn2.projectId, "Turno 2 debe tener el mismo project ID");
    assert.ok(isValidSessionId(turn1.sessionId));
  });

  test("Distintas conversaciones obtienen session ids independientes", () => {
    const manager = new SessionManager();
    const convA = manager.get("conversation_A");
    const convB = manager.get("conversation_B");

    assert.notEqual(convA.sessionId, convB.sessionId);
  });

  test("Si el cliente trae su propia sesión canónica válida, se respeta", () => {
    const manager = new SessionManager();
    const clientSid = generateSessionId();

    const identity = manager.get("custom_conv", clientSid);
    assert.equal(identity.sessionId, clientSid);
  });

  test("Rotación de identidad descarta la sesión previa y genera nueva sesión y proyecto", () => {
    const manager = new SessionManager();
    const convId = "conv_to_rotate";

    const original = manager.get(convId);
    const rotated = manager.rotateIdentity(convId);

    assert.notEqual(original.sessionId, rotated.sessionId);
    assert.notEqual(original.projectId, rotated.projectId);

    // Turno posterior obtiene la nueva identidad rotada
    const nextTurn = manager.get(convId);
    assert.equal(nextTurn.sessionId, rotated.sessionId);
    assert.equal(nextTurn.projectId, rotated.projectId);
  });
});
