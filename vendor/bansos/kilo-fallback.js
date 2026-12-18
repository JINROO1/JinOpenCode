export const DEFAULT_KILO_FALLBACK_MODEL = "kilo-auto/free";

/**
 * Rebuild caller's request for Kilo's chat completions API
 */
export function buildKiloFallbackBody(rawBody, fallbackModel = DEFAULT_KILO_FALLBACK_MODEL, maxTokens = 32768) {
  let parsed;
  try {
    parsed = typeof rawBody === "string" ? JSON.parse(rawBody) : JSON.parse(rawBody.toString());
  } catch {
    return null;
  }
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
    return null;
  }

  const body = { ...parsed };
  body.model = fallbackModel;
  delete body.prompt_cache_key;
  delete body.__bansosToolAliases;

  if (maxTokens && maxTokens > 0) {
    for (const key of ["max_tokens", "max_completion_tokens"]) {
      const value = body[key];
      if (typeof value === "number" && value > maxTokens) {
        body[key] = maxTokens;
      }
    }
  }
  return body;
}

/**
 * Rewrite model field of non-streaming JSON
 */
export function rewriteModelInJson(text, model) {
  try {
    const json = JSON.parse(text);
    if (json && typeof json === "object" && !Array.isArray(json)) {
      json.model = model;
      return JSON.stringify(json);
    }
  } catch {}
  return text;
}

/**
 * Rewrite model field of SSE data lines
 */
export function rewriteModelInSseLine(line, model) {
  if (!line.startsWith("data:")) return line;
  const safe = model.replace(/"/g, "");
  return line.replace(/"model"\s*:\s*"[^"]*"/, `"model":"${safe}"`);
}
