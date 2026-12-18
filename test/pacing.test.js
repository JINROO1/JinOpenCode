import { test, describe } from "node:test";
import assert from "node:assert/strict";
import {
  paceRequest,
  resetPacingForTests,
  PACING_INTERVAL_MS
} from "../vendor/opencode/opencode-free.js";

describe("Pacing de peticiones consecutivas", () => {
  test("La constante de pacing es de al menos 2.5s (2500ms)", () => {
    assert.ok(PACING_INTERVAL_MS >= 2500);
  });

  test("paceRequest retarda peticiones consecutivas en el intervalo configurado", async () => {
    resetPacingForTests();
    const testInterval = 100; // 100ms para que el test unitario sea rápido

    const t0 = Date.now();
    await paceRequest(testInterval);
    const t1 = Date.now();
    await paceRequest(testInterval);
    const t2 = Date.now();

    const diff = t2 - t1;
    assert.ok(diff >= 90, `El pacing debió demorar ~100ms, demoró ${diff}ms`);
  });
});
