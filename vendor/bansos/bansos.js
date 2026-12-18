import {
  opencodeHeaders,
  transformOpencodeBody,
  currentOpenCodeSession,
  burnOpenCodeSession,
  generateSessionId,
  generateRequestId
} from "./wire.js";
import {
  buildKiloFallbackBody,
  rewriteModelInSseLine,
  DEFAULT_KILO_FALLBACK_MODEL
} from "./kilo-fallback.js";
import { isKiloModel, ALL_BANSOS_MODELS } from "./models.js";

export const UPSTREAM_OPENCODE = "https://opencode.ai/inference/v1/chat/completions";
export const KILO_CHAT_URL = "https://api.kilo.ai/api/gateway/chat/completions";
export { DEFAULT_KILO_FALLBACK_MODEL } from "./kilo-fallback.js";

export async function* parseSseStream(stream) {
  const decoder = new TextDecoder();
  let buffer = "";

  for await (const chunk of stream) {
    buffer += typeof chunk === "string" ? chunk : decoder.decode(chunk, { stream: true });
    const lines = buffer.split("\n");
    buffer = lines.pop() || "";

    for (const line of lines) {
      const trimmed = line.trim();
      if (!trimmed.startsWith("data:")) continue;
      const data = trimmed.slice(5).trim();
      if (data === "[DONE]") return;
      if (!data) continue;

      try {
        const json = JSON.parse(data);
        yield json;
      } catch {}
    }
  }

  if (buffer.trim()) {
    const trimmed = buffer.trim();
    if (trimmed.startsWith("data:")) {
      const data = trimmed.slice(5).trim();
      if (data && data !== "[DONE]") {
        try {
          yield JSON.parse(data);
        } catch {}
      }
    }
  }
}

export async function* streamChat({
  model,
  messages,
  tools = [],
  conversationId = "default",
  signal = null,
  fetchFn = globalThis.fetch,
  kiloFallbackEnabled = true,
  kiloFallbackModel = DEFAULT_KILO_FALLBACK_MODEL
}) {
  const isKilo = isKiloModel(model);

  if (isKilo) {
    // KiloCode Keyless Free Lane
    const payload = {
      model,
      stream: true,
      messages,
      tools: tools.length > 0 ? tools : undefined
    };

    const res = await fetchFn(KILO_CHAT_URL, {
      method: "POST",
      headers: {
        "Content-Type": "application/json"
      },
      body: JSON.stringify(payload),
      signal
    });

    if (!res.ok) {
      const errText = await res.text().catch(() => "");
      throw new Error(`[kilo_error] HTTP ${res.status}: ${errText.slice(0, 160)}`);
    }

    for await (const chunk of parseSseStream(res.body)) {
      const delta = chunk.choices?.[0]?.delta;
      if (delta?.content) {
        yield { type: "text_delta", content: delta.content };
      }
    }
    yield { type: "completed", toolCalls: [] };
    return;
  }

  // OpenCode Zen Lane with v3 wire fingerprint
  const rawPayload = {
    model,
    stream: true,
    messages: JSON.parse(JSON.stringify(messages)),
    tools: JSON.parse(JSON.stringify(tools))
  };

  const transformedPayload = transformOpencodeBody(rawPayload, conversationId);
  const headers = opencodeHeaders(conversationId);

  let attempt = 0;
  const maxOverloadAttempts = 8;

  while (attempt < maxOverloadAttempts) {
    let res;
    try {
      res = await fetchFn(UPSTREAM_OPENCODE, {
        method: "POST",
        headers,
        body: JSON.stringify(transformedPayload),
        signal
      });
    } catch (err) {
      if (signal?.aborted) throw err;
      attempt++;
      if (attempt >= maxOverloadAttempts) {
        if (kiloFallbackEnabled) break; // fallback to KiloCode
        throw err;
      }
      await new Promise(r => setTimeout(r, 800 * attempt));
      continue;
    }

    if (!res.ok) {
      const errBody = await res.text().catch(() => "");
      const lower = errBody.toLowerCase();

      // Overload check
      if (res.status === 429 && (lower.includes("overload") || lower.includes("overloaded"))) {
        attempt++;
        if (attempt >= maxOverloadAttempts) {
          if (kiloFallbackEnabled) break;
          throw new Error(`[rate_limited] Servicio sobrecargado tras ${maxOverloadAttempts} intentos.`);
        }
        await new Promise(r => setTimeout(r, 800 * attempt));
        continue;
      }

      // Quota reached: 429 FreeUsageLimitError -> Immediate KiloCode Free Fallback!
      if (res.status === 429 || res.status === 403) {
        if (kiloFallbackEnabled) {
          burnOpenCodeSession(conversationId);
          break; // proceed to KiloCode fallback
        }
        throw new Error(`[rate_limited] HTTP ${res.status}: ${errBody.slice(0, 160)}`);
      }

      if (res.status >= 500) {
        attempt++;
        if (attempt >= maxOverloadAttempts) {
          if (kiloFallbackEnabled) break;
          throw new Error(`[gateway_error] HTTP ${res.status}: ${errBody.slice(0, 160)}`);
        }
        await new Promise(r => setTimeout(r, 800 * attempt));
        continue;
      }

      throw new Error(`[client_error] HTTP ${res.status}: ${errBody.slice(0, 160)}`);
    }

    // Success 200 from OpenCode!
    for await (const chunk of parseSseStream(res.body)) {
      const delta = chunk.choices?.[0]?.delta;
      if (delta?.content) {
        yield { type: "text_delta", content: delta.content };
      }
    }
    yield { type: "completed", toolCalls: [] };
    return;
  }

  // KiloCode Free Fallback replay:
  // Replays original request on KiloCode's keyless gateway
  const fallbackBody = buildKiloFallbackBody(JSON.stringify(rawPayload), kiloFallbackModel, 32768);
  if (!fallbackBody) {
    throw new Error("[fallback_error] No se pudo construir payload de fallback");
  }

  const fbRes = await fetchFn(KILO_CHAT_URL, {
    method: "POST",
    headers: {
      "Content-Type": "application/json"
    },
    body: JSON.stringify(fallbackBody),
    signal
  });

  if (!fbRes.ok) {
    const errText = await fbRes.text().catch(() => "");
    throw new Error(`[fallback_failed] KiloCode fallback HTTP ${fbRes.status}: ${errText.slice(0, 160)}`);
  }

  for await (const chunk of parseSseStream(fbRes.body)) {
    const delta = chunk.choices?.[0]?.delta;
    if (delta?.content) {
      yield { type: "text_delta", content: delta.content };
    }
  }
  yield { type: "completed", toolCalls: [] };
}
