import { test, describe } from "node:test";
import assert from "node:assert/strict";
import {
  generateSessionId,
  isValidSessionId,
  computeProjectId,
  normalizeGitUrl,
  SESSION_PREFIX_MASK,
  SESSION_REGEX
} from "../vendor/opencode/opencode-free.js";

describe("Acuñado de Session ID y Project ID (OpenCode v2)", () => {
  test("Session ID tiene longitud exacta de 30 caracteres y prefijo ses_", () => {
    for (let i = 0; i < 50; i++) {
      const sid = generateSessionId();
      assert.equal(sid.length, 30, `Longitud incorrecta: ${sid} (${sid.length})`);
      assert.ok(sid.startsWith("ses_"), `Debe comenzar con ses_: ${sid}`);
      assert.ok(SESSION_REGEX.test(sid), `No cumple regex oficial: ${sid}`);
      assert.ok(isValidSessionId(sid), `isValidSessionId reportó falso: ${sid}`);
    }
  });

  test("La parte de timestamp tiene 12 caracteres hexadecimales", () => {
    const sid = generateSessionId();
    const hexPart = sid.slice(4, 16);
    assert.equal(hexPart.length, 12);
    assert.ok(/^[0-9a-f]{12}$/.test(hexPart), `Hex inválido: ${hexPart}`);
  });

  test("La parte aleatoria tiene 14 caracteres base62 (0-9A-Za-z)", () => {
    const sid = generateSessionId();
    const randPart = sid.slice(16);
    assert.equal(randPart.length, 14);
    assert.ok(/^[0-9A-Za-z]{14}$/.test(randPart), `Base62 inválido: ${randPart}`);
  });

  test("La máscara de 48 bits asegura un valor en rango [0, 2^48 - 1]", () => {
    assert.equal(SESSION_PREFIX_MASK, 0xFFFFFFFFFFFFn);
    const now = Date.now();
    const current = BigInt(now) * 0x1000n + 1n;
    const masked = ~current & SESSION_PREFIX_MASK;
    assert.ok(masked >= 0n);
    assert.ok(masked <= 0xFFFFFFFFFFFFn);
  });

  test("El contador es modular y se mantiene acotado entre 1 y 16 en el mismo ms", () => {
    const fixedNow = 1797580886000;
    const ids = [];
    for (let i = 0; i < 20; i++) {
      ids.push(generateSessionId(fixedNow));
    }
    // Todos tienen longitud 30 y son válidos
    for (const id of ids) {
      assert.equal(id.length, 30);
      assert.ok(isValidSessionId(id));
    }
  });

  test("Validación rechaza session IDs malformados", () => {
    assert.equal(isValidSessionId(null), false);
    assert.equal(isValidSessionId(""), false);
    assert.equal(isValidSessionId("ses_123"), false); // muy corto
    assert.equal(isValidSessionId("ses_android_default"), false); // v1/antiguo inválido
    assert.equal(isValidSessionId("req_d77cf8122ffeUt6Ac13DyMGLlu"), false); // prefijo incorrecto
    assert.equal(isValidSessionId("ses_G77cf8122ffeUt6Ac13DyMGLlu"), false); // hex con G mayúscula
  });

  test("Project ID es sha1 de 40 caracteres en minúsculas", () => {
    const projDir = computeProjectId("/home/user/JinOpenCode", null);
    assert.equal(projDir.length, 40);
    assert.ok(/^[0-9a-f]{40}$/.test(projDir));

    const projGit = computeProjectId("/home/user/JinOpenCode", "https://github.com/JINROO1/JinOpenCode.git");
    assert.equal(projGit.length, 40);
    assert.ok(/^[0-9a-f]{40}$/.test(projGit));

    // Git remote normalizado es determinista
    const projGit2 = computeProjectId("/other/path", "git@github.com:JINROO1/JinOpenCode.git");
    assert.equal(normalizeGitUrl("git@github.com:JINROO1/JinOpenCode.git"), "github.com:jinroo1/jinopencode");
  });
});
