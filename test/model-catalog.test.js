import assert from "node:assert/strict";
import { test, describe } from "node:test";
import {
  OPENCODE_MODELS,
  KILO_MODELS,
  ALL_BANSOS_MODELS,
  isKiloModel
} from "../vendor/bansos/models.js";

describe("Catálogo curado de pi-bansos (22 modelos)", () => {
  test("Tiene exactamente 11 modelos OpenCode Zen y 11 modelos KiloCode", () => {
    assert.equal(OPENCODE_MODELS.length, 11);
    assert.equal(KILO_MODELS.length, 11);
    assert.equal(ALL_BANSOS_MODELS.length, 22);
  });

  test("isKiloModel identifica correctamente los modelos de KiloCode", () => {
    assert.equal(isKiloModel("kilo-auto/free"), true);
    assert.equal(isKiloModel("openrouter/free"), true);
    assert.equal(isKiloModel("meta/muse-ember-1.1:free"), true);
    assert.equal(isKiloModel("deepseek-v4.1-flash-free"), false);
    assert.equal(isKiloModel("big-pickle"), false);
  });
});
