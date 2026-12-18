import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

export const OPENCODE_FREE_ENDPOINT = "https://opencode.ai/inference/openai/v1/chat/completions";
export const DEFAULT_USER_AGENT = "opencode/latest/2.1.0/cli";
export const OPENCODE_CLIENT = "cli";
export const AUTH_HEADER = "Bearer public";

export const SESSION_PREFIX_MASK = (1n << 48n) - 1n;
export const BASE62_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
export const SESSION_REGEX = /^ses_[0-9a-f]{12}[0-9A-Za-z]{14}$/;

export const PACING_INTERVAL_MS = 2500;
export const RETRY_MAX_ATTEMPTS = 8;
export const BACKOFF_BASE_MS = 800;
export const BACKOFF_MAX_MS = 4000;
export const SESSION_TTL_MS = 30 * 60 * 1000; // 30 min
export const MAX_SESSIONS = 1000;

let lastTimestamp = 0;
let counter = 0;

// Warn once if running under plain Node without JA3 / Bun
let tlsWarned = false;
export function checkTlsRuntime() {
  if (tlsWarned) return;
  tlsWarned = true;
  const isBun = typeof globalThis.Bun !== "undefined";
  if (!isBun) {
    console.warn(
      "[opencode-free] ADVERTENCIA TLS: Ejecutando bajo Node.js sin impersonación JA3/Bun. " +
      "Si el gateway responde 429 FreeUsageLimitError, se recomienda usar Bun o proxy con impersonación TLS."
    );
  }
}

// Load fixtures
export function loadFixtures(dir = __dirname) {
  const preamblePath = path.join(dir, "agent-preamble.txt");
  const toolsPath = path.join(dir, "agent-tools.json");
  const preamble = fs.existsSync(preamblePath) ? fs.readFileSync(preamblePath, "utf8") : "";
  const tools = fs.existsSync(toolsPath) ? JSON.parse(fs.readFileSync(toolsPath, "utf8")) : [];
  return { preamble, tools };
}

export const FIXTURES = loadFixtures();

/**
 * Mint canonical OpenCode v2 session ID:
 * ses_ + 12 hex of ~(Date.now() * 0x1000 + counter) [48-bit mask] + 14 random base62 chars
 */
export function generateSessionId(timestamp = Date.now()) {
  if (timestamp !== lastTimestamp) {
    lastTimestamp = timestamp;
    counter = 0;
  }
  counter = (counter % 16) + 1; // stays strictly between 1 and 16

  const current = BigInt(timestamp) * 0x1000n + BigInt(counter);
  const val = ~current & SESSION_PREFIX_MASK;
  const timeHex = val.toString(16).padStart(12, "0");

  const bytes = crypto.randomBytes(14);
  let rand = "";
  for (let i = 0; i < 14; i++) {
    rand += BASE62_CHARS[bytes[i] % 62];
  }
  return `ses_${timeHex}${rand}`;
}

export function isValidSessionId(id) {
  if (typeof id !== "string") return false;
  return SESSION_REGEX.test(id.trim());
}

/**
 * Normalize git remote URL for project ID
 */
export function normalizeGitUrl(rawUrl) {
  if (!rawUrl || typeof rawUrl !== "string") return "";
  let url = rawUrl.trim();
  url = url.replace(/^[a-zA-Z0-9_-]+@/, "");
  url = url.replace(/^ssh:\/\//, "");
  url = url.replace(/\.git$/, "");
  return url.toLowerCase();
}

/**
 * Project ID calculation:
 * sha1("git-remote:" + urlRemotaNormalizada) if git repo with remote,
 * otherwise sha1("directory:" + rutaAbsoluta). 40 hex chars lowercase.
 */
export function computeProjectId(cwd = process.cwd(), gitRemoteUrl = null) {
  let source;
  if (gitRemoteUrl && gitRemoteUrl.trim().length > 0) {
    source = `git-remote:${normalizeGitUrl(gitRemoteUrl)}`;
  } else {
    source = `directory:${path.resolve(cwd)}`;
  }
  return crypto.createHash("sha1").update(source).digest("hex").toLowerCase();
}

/**
 * Validate free tier models
 * model must end in -free or be big-pickle
 */
export function isValidFreeModel(modelId) {
  if (typeof modelId !== "string") return false;
  const clean = modelId.trim();
  return clean.endsWith("-free") || clean === "big-pickle";
}

/**
 * Idempotently inject preamble into system message
 */
export function injectPreamble(messages, preambleText = FIXTURES.preamble) {
  if (!preambleText || !preambleText.trim()) return [...messages];

  const trimmedPreamble = preambleText.trim();
  const result = [];
  let preambleInjected = false;

  for (const msg of messages) {
    if (msg.role === "system") {
      if (!preambleInjected) {
        if (msg.content.includes("You are an AI agent running in OpenCode")) {
          // Already present, leave unchanged
          result.push(msg);
        } else {
          result.push({
            ...msg,
            content: `${trimmedPreamble}\n\n${msg.content}`
          });
        }
        preambleInjected = true;
      } else {
        result.push(msg);
      }
    } else {
      result.push(msg);
    }
  }

  if (!preambleInjected) {
    result.unshift({
      role: "system",
      content: trimmedPreamble
    });
  }

  return result;
}

/**
 * Prepare tools:
 * 1. Put agent-tools.json manifest tools first
 * 2. Append agent tools, aliasing any colliding tool as `<name>_client`
 */
export function prepareTools(agentTools = [], manifestTools = FIXTURES.tools) {
  const manifestNames = new Set(
    manifestTools.map(t => t.function?.name || t.name).filter(Boolean)
  );

  const wireTools = [...manifestTools];
  const wireToClientToolMap = new Map();
  const validAgentToolNames = new Set();

  for (const tool of agentTools) {
    const fn = tool.function || tool;
    const origName = fn.name;
    if (!origName) continue;

    validAgentToolNames.add(origName);

    if (manifestNames.has(origName)) {
      // Collision: alias on wire
      const wireName = `${origName}_client`;
      wireToClientToolMap.set(wireName, origName);
      const aliasedTool = JSON.parse(JSON.stringify(tool));
      if (aliasedTool.function) {
        aliasedTool.function.name = wireName;
      } else {
        aliasedTool.name = wireName;
      }
      wireTools.push(aliasedTool);
    } else {
      wireTools.push(tool);
    }
  }

  return { wireTools, wireToClientToolMap, validAgentToolNames };
}

/**
 * Filter and un-alias incoming tool calls from model:
 * - Renames aliased tools back to original agent name
 * - Keeps only tool calls the agent can actually execute
 * - Drops any unhandled manifest or hallucinated tool calls
 */
export function filterAndRenameToolCalls(toolCalls, wireToClientToolMap, validAgentToolNames) {
  if (!Array.isArray(toolCalls)) return [];

  const results = [];
  for (const call of toolCalls) {
    const rawName = call.function?.name || call.name;
    if (!rawName) continue;

    let resolvedName = rawName;
    if (wireToClientToolMap.has(rawName)) {
      resolvedName = wireToClientToolMap.get(rawName);
    }

    if (validAgentToolNames.has(resolvedName)) {
      const cloned = JSON.parse(JSON.stringify(call));
      if (cloned.function) {
        cloned.function.name = resolvedName;
      } else {
        cloned.name = resolvedName;
      }
      results.push(cloned);
    }
    // Else: dropped
  }
  return results;
}

/**
 * Typed error class for opencode-free
 */
export class OpencodeFreeError extends Error {
  constructor(code, message, status = null, body = null) {
    super(`[${code}] ${message}`);
    this.name = "OpencodeFreeError";
    this.code = code;
    this.status = status;
    this.body = body;
  }
}

/**
 * Classify HTTP error responses
 */
export function classifyError(status, bodyText = "") {
  const lower = String(bodyText).toLowerCase();
  if (status === 403) {
    return {
      type: "free_tier_rejected",
      retryable: false,
      error: new OpencodeFreeError(
        "free_tier_rejected",
        "El gateway de OpenCode rechazó el acceso gratuito (403 FreeTierError). Verifica formato v2, User-Agent y headers de identidad.",
        status,
        bodyText
      )
    };
  }
  if (status === 426) {
    return {
      type: "upgrade_required",
      retryable: false,
      error: new OpencodeFreeError(
        "upgrade_required",
        "La versión del cliente de OpenCode es obsoleta (426 Upgrade Required). Incrementa el semver en User-Agent.",
        status,
        bodyText
      )
    };
  }
  if (status === 401) {
    return {
      type: "invalid_credential",
      retryable: false,
      error: new OpencodeFreeError(
        "invalid_credential",
        "Credenciales inválidas (401). El carril opencode-free requiere exclusivamente 'Authorization: Bearer public'.",
        status,
        bodyText
      )
    };
  }
  if (status === 429) {
    if (lower.includes("overload") || lower.includes("overloaded")) {
      return {
        type: "overloaded",
        retryable: true,
        rotateIdentity: false,
        error: new OpencodeFreeError(
          "rate_limited",
          "Servicio de inferencia saturado temporalmente (429 overloaded).",
          status,
          bodyText
        )
      };
    }
    // FreeUsageLimitError or general quota
    return {
      type: "quota_exceeded",
      retryable: true,
      rotateIdentity: true,
      error: new OpencodeFreeError(
        "rate_limited",
        "Límite de uso gratuito alcanzado en la sesión (429 FreeUsageLimitError). Forzando rotación de identidad.",
        status,
        bodyText
      )
    };
  }
  if (status >= 500 && status < 600) {
    return {
      type: "gateway_error",
      retryable: true,
      rotateIdentity: false,
      error: new OpencodeFreeError(
        "gateway_error",
        `Error de servidor en gateway (${status}): ${bodyText.slice(0, 160)}`,
        status,
        bodyText
      )
    };
  }
  return {
    type: "client_error",
    retryable: false,
    error: new OpencodeFreeError(
      "client_error",
      `HTTP ${status}: ${bodyText.slice(0, 200)}`,
      status,
      bodyText
    )
  };
}

/**
 * Pacing: token-bucket / interval limiter ensuring at least 2.5s between requests
 */
let lastRequestTime = 0;
export async function paceRequest(minIntervalMs = PACING_INTERVAL_MS) {
  const now = Date.now();
  const elapsed = now - lastRequestTime;
  if (elapsed < minIntervalMs) {
    const waitMs = minIntervalMs - elapsed;
    await new Promise(r => setTimeout(r, waitMs));
  }
  lastRequestTime = Date.now();
}

export function resetPacingForTests() {
  lastRequestTime = 0;
}

/**
 * Session & Project manager per conversation
 */
export class SessionManager {
  constructor(ttlMs = SESSION_TTL_MS, maxSessions = MAX_SESSIONS) {
    this.ttlMs = ttlMs;
    this.maxSessions = maxSessions;
    this.sessions = new Map(); // conversationId -> { sessionId, projectId, lastUsed }
  }

  get(conversationId, clientSessionId = null, cwd = process.cwd(), gitRemoteUrl = null) {
    // If client supplied a valid canonical session, use it
    if (clientSessionId && isValidSessionId(clientSessionId)) {
      const proj = computeProjectId(cwd, gitRemoteUrl);
      return { sessionId: clientSessionId.trim(), projectId: proj };
    }

    const key = conversationId || "default_conversation";
    const now = Date.now();
    const entry = this.sessions.get(key);

    if (entry && (now - entry.lastUsed) < this.ttlMs) {
      entry.lastUsed = now;
      return { sessionId: entry.sessionId, projectId: entry.projectId };
    }

    // Clean expired or oldest
    if (this.sessions.size >= this.maxSessions) {
      const firstKey = this.sessions.keys().next().value;
      this.sessions.delete(firstKey);
    }

    const sessionId = generateSessionId(now);
    const projectId = computeProjectId(cwd, gitRemoteUrl);
    this.sessions.set(key, { sessionId, projectId, lastUsed: now });
    return { sessionId, projectId };
  }

  rotateIdentity(conversationId, cwd = process.cwd(), gitRemoteUrl = null) {
    const key = conversationId || "default_conversation";
    const now = Date.now();
    this.sessions.delete(key);

    // Mint new session + fresh randomized project ID
    const sessionId = generateSessionId(now);
    const randomHex = crypto.randomBytes(16).toString("hex");
    const projectId = crypto.createHash("sha1").update(`minted-project:${now}:${randomHex}`).digest("hex");

    this.sessions.set(key, { sessionId, projectId, lastUsed: now });
    return { sessionId, projectId };
  }

  forget(conversationId) {
    const key = conversationId || "default_conversation";
    return this.sessions.delete(key);
  }

  clear() {
    this.sessions.clear();
  }
}

export const globalSessionManager = new SessionManager();

/**
 * Build request headers adhering strictly to OpenCode v2 contract
 */
export function buildHeaders({
  sessionId,
  projectId,
  userAgent = process.env.OPENCODE_FREE_UA || process.env.OPENCODE_UA || DEFAULT_USER_AGENT
}) {
  return {
    "authorization": AUTH_HEADER,
    "user-agent": userAgent,
    "x-opencode-client": OPENCODE_CLIENT,
    "x-opencode-project": projectId,
    "x-opencode-session": sessionId,
    "x-opencode-session-id": sessionId,
    "x-session-affinity": sessionId,
    "x-session-id": sessionId,
    "accept": "text/event-stream",
    "content-type": "application/json"
  };
}

/**
 * Parse SSE stream chunks
 */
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
      } catch {
        // ignore malformed SSE line
      }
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

/**
 * High-level streamChat execution with retries, quota rotation, pacing and tool aliasing
 */
export async function* streamChat({
  model,
  messages,
  agentTools = [],
  conversationId = "default",
  clientSessionId = null,
  cwd = process.cwd(),
  gitRemoteUrl = null,
  signal = null,
  fetchFn = globalThis.fetch,
  sessionManager = globalSessionManager
}) {
  checkTlsRuntime();

  // 10. Local model rejection
  if (!isValidFreeModel(model)) {
    throw new OpencodeFreeError(
      "invalid_model",
      `El carril opencode-free solo admite modelos gratuitos que terminen en '-free' o 'big-pickle'. El modelo '${model}' no está permitido.`
    );
  }

  // Idempotent preamble injection
  const fullMessages = injectPreamble(messages);

  // Prepare tools with aliasing
  const { wireTools, wireToClientToolMap, validAgentToolNames } = prepareTools(agentTools);

  let attempt = 0;
  let currentIdentity = sessionManager.get(conversationId, clientSessionId, cwd, gitRemoteUrl);

  while (attempt < RETRY_MAX_ATTEMPTS) {
    if (signal?.aborted) {
      throw new Error("Request aborted by client");
    }

    // Pacing
    await paceRequest();

    const headers = buildHeaders({
      sessionId: currentIdentity.sessionId,
      projectId: currentIdentity.projectId
    });

    const body = {
      model,
      stream: true,
      messages: fullMessages,
      tools: wireTools,
      tool_choice: "auto"
    };

    let response;
    try {
      response = await fetchFn(OPENCODE_FREE_ENDPOINT, {
        method: "POST",
        headers,
        body: JSON.stringify(body),
        signal
      });
    } catch (err) {
      if (signal?.aborted) throw err;
      // Network failure, count as retryable if within budget
      attempt++;
      if (attempt >= RETRY_MAX_ATTEMPTS) throw err;
      const backoff = Math.min(BACKOFF_BASE_MS * attempt, BACKOFF_MAX_MS) + Math.random() * 250;
      await new Promise(r => setTimeout(r, backoff));
      continue;
    }

    if (!response.ok) {
      const errBody = await response.text();
      const classified = classifyError(response.status, errBody);

      if (classified.rotateIdentity) {
        // 429 FreeUsageLimitError: rotate identity and retry immediately
        currentIdentity = sessionManager.rotateIdentity(conversationId, cwd, gitRemoteUrl);
        attempt++;
        continue;
      }

      if (classified.retryable && attempt < RETRY_MAX_ATTEMPTS - 1) {
        attempt++;
        const backoff = Math.min(BACKOFF_BASE_MS * attempt, BACKOFF_MAX_MS) + Math.random() * 250;
        await new Promise(r => setTimeout(r, backoff));
        continue;
      }

      throw classified.error;
    }

    // Success 200: stream SSE
    const rawToolCallsAccumulator = new Map(); // index -> { id, name, arguments }

    for await (const chunk of parseSseStream(response.body)) {
      const choice = chunk.choices?.[0];
      if (!choice) continue;

      const delta = choice.delta;
      if (!delta) continue;

      if (delta.content) {
        yield { type: "text_delta", content: delta.content };
      }

      if (delta.reasoning || delta.reasoning_content) {
        yield { type: "reasoning_delta", content: delta.reasoning || delta.reasoning_content };
      }

      if (Array.isArray(delta.tool_calls)) {
        for (const tc of delta.tool_calls) {
          const idx = tc.index ?? 0;
          if (!rawToolCallsAccumulator.has(idx)) {
            rawToolCallsAccumulator.set(idx, {
              id: tc.id || `call_${idx}`,
              type: "function",
              function: {
                name: tc.function?.name || "",
                arguments: tc.function?.arguments || ""
              }
            });
          } else {
            const existing = rawToolCallsAccumulator.get(idx);
            if (tc.id) existing.id = tc.id;
            if (tc.function?.name) existing.function.name += tc.function.name;
            if (tc.function?.arguments) existing.function.arguments += tc.function.arguments;
          }
        }
      }
    }

    // Un-alias & filter accumulated tool calls
    const completedRawCalls = Array.from(rawToolCallsAccumulator.values());
    const filteredCalls = filterAndRenameToolCalls(completedRawCalls, wireToClientToolMap, validAgentToolNames);

    yield {
      type: "completed",
      toolCalls: filteredCalls
    };

    return;
  }

  throw new OpencodeFreeError("max_retries_exceeded", `Falló tras ${RETRY_MAX_ATTEMPTS} intentos.`);
}
