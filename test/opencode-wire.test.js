import assert from "node:assert/strict";
import { test, describe } from "node:test";
import {
  getOpenCodeUA,
  opencodeHeaders,
  currentOpenCodeSession,
  burnOpenCodeSession,
  generateSessionId,
  generateRequestId,
  OPENCODE_UA_FALLBACK,
  OPENCODE_SESSION_RE,
  OPENCODE_CLIENT
} from "../vendor/bansos/wire.js";

describe("OpenCode v3 Wire Fingerprint (pi-bansos)", () => {
  test("v3 wire: UA es un dev-wire stamp canónico (opencode/dev/...)", () => {
    assert.match(OPENCODE_UA_FALLBACK, /^opencode\/dev\/[\w.-]+\/opencode$/);
    assert.equal(getOpenCodeUA(), OPENCODE_UA_FALLBACK);
  });

  test("v3 wire: sesión cumple formato ses_<12hex><14base62> de 30 caracteres", () => {
    for (let i = 0; i < 20; i++) {
      const sid = generateSessionId();
      assert.equal(sid.length, 30);
      assert.ok(sid.startsWith("ses_"));
      assert.ok(OPENCODE_SESSION_RE.test(sid));
    }
  });

  test("v3 wire: identificador por solicitud msg_<12hex><14base62>", () => {
    const req1 = generateRequestId();
    const req2 = generateRequestId();
    assert.ok(req1.startsWith("msg_"));
    assert.ok(req2.startsWith("msg_"));
    assert.notEqual(req1, req2);
  });

  test("v3 wire: cabeceras incluyen las cuatro de sesión, x-opencode-request y client 'opencode'", () => {
    const h = opencodeHeaders("test_client");
    const session = h["x-opencode-session"];
    assert.equal(h["x-opencode-client"], OPENCODE_CLIENT);
    assert.equal(h["x-opencode-session-id"], session);
    assert.equal(h["x-session-affinity"], session);
    assert.equal(h["X-Session-Id"], session);
    assert.match(h["x-opencode-request"], /^msg_[0-9A-Za-z]+$/);
    assert.match(h["x-opencode-project"], /^[0-9a-f]{40}$/);
    assert.equal(h["Authorization"], "Bearer public");
    assert.equal(h["Accept"], "text/event-stream");
    assert.equal("prompt_cache_key" in h, false); // prompt_cache_key va en el cuerpo, no en headers
  });

  test("v3 wire: quemar sesión genera una nueva sesión válida", () => {
    const s1 = currentOpenCodeSession("c1");
    const s2 = burnOpenCodeSession("c1");
    assert.notEqual(s1, s2);
    assert.ok(OPENCODE_SESSION_RE.test(s2));
  });
});
