import assert from "node:assert/strict";
import { test, describe } from "node:test";
import {
  buildKiloFallbackBody,
  DEFAULT_KILO_FALLBACK_MODEL,
  rewriteModelInJson,
  rewriteModelInSseLine
} from "../vendor/bansos/kilo-fallback.js";

describe("KiloCode Free Fallback (pi-bansos)", () => {
  test("Kilo fallback rebuilds original request with fallback model and cleans opencode fields", () => {
    const raw = JSON.stringify({
      model: "deepseek-v4.1-flash-free",
      messages: [{ role: "user", content: "hi" }],
      tools: [
        {
          type: "function",
          function: { name: "shell", parameters: { type: "object" } }
        }
      ],
      stream: true,
      prompt_cache_key: "ses_abc",
      __bansosToolAliases: { run_command: "shell" }
    });

    const body = buildKiloFallbackBody(raw, DEFAULT_KILO_FALLBACK_MODEL);
    assert.ok(body);
    assert.equal(body.model, DEFAULT_KILO_FALLBACK_MODEL);
    assert.equal(body.stream, true);
    assert.deepEqual(body.tools, [
      {
        type: "function",
        function: { name: "shell", parameters: { type: "object" } }
      }
    ]);
    assert.equal("prompt_cache_key" in body, false);
    assert.equal("__bansosToolAliases" in body, false);
  });

  test("Kilo fallback rejects bodies it cannot replay", () => {
    assert.equal(buildKiloFallbackBody("not json", "kilo-auto/free"), null);
    assert.equal(buildKiloFallbackBody("[]", "kilo-auto/free"), null);
    assert.equal(buildKiloFallbackBody("null", "kilo-auto/free"), null);
  });

  test("Kilo fallback restores requested model in JSON responses", () => {
    const out = rewriteModelInJson(
      JSON.stringify({
        id: "x",
        model: "kilo-auto/free",
        choices: [{ message: { role: "assistant", content: "hello" } }]
      }),
      "deepseek-v4.1-flash-free"
    );
    const json = JSON.parse(out);
    assert.equal(json.model, "deepseek-v4.1-flash-free");
    assert.equal(json.choices[0].message.content, "hello");
  });

  test("Kilo fallback rewrites model in SSE data lines only", () => {
    const chunk = `data: {"id":"x","model":"kilo-auto/free","choices":[]}`;
    const out = rewriteModelInSseLine(chunk, "deepseek-v4.1-flash-free");
    assert.match(out, /"model":"deepseek-v4\.1-flash-free"/);
    assert.equal(rewriteModelInSseLine("data: [DONE]", "m"), "data: [DONE]");
    assert.equal(rewriteModelInSseLine("event: message", "m"), "event: message");
  });

  test("Kilo fallback clamps an inherited output cap to the fallback model", () => {
    const body = buildKiloFallbackBody(
      JSON.stringify({
        model: "deepseek-v4.1-flash-free",
        max_tokens: 200000,
        max_completion_tokens: 100000
      }),
      "kilo-auto/free",
      32768
    );
    assert.equal(body.max_tokens, 32768);
    assert.equal(body.max_completion_tokens, 32768);
  });
});
