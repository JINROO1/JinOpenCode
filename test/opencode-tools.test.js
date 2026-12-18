import assert from "node:assert/strict";
import { test, describe } from "node:test";
import {
  ensureChatFingerprintTools,
  OPENCODE_EXACT_TOOLS
} from "../vendor/bansos/wire.js";

describe("Herramientas exactas de OpenCode (pi-bansos)", () => {
  test("ensureChatFingerprintTools adjunta exactamente read y shell", () => {
    const body = { tools: [] };
    ensureChatFingerprintTools(body);
    assert.equal(body.tools.length, 2);
    assert.equal(body.tools[0].function.name, "read");
    assert.equal(body.tools[1].function.name, "shell");
    assert.ok(body.tools[0].function.description.includes("Read the contents of a file or directory"));
    assert.ok(body.tools[1].function.description.includes("Execute a shell command and return its output"));
  });

  test("No duplica read o shell si ya están declaradas", () => {
    const body = {
      tools: [
        {
          type: "function",
          function: { name: "read", description: "custom", parameters: { type: "object" } }
        }
      ]
    };
    ensureChatFingerprintTools(body);
    assert.equal(body.tools.length, 2); // añade solo shell
    assert.equal(body.tools[1].function.name, "shell");
  });
});
