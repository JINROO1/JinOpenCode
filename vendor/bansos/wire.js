import { randomBytes } from "node:crypto";
import { tmpdir } from "node:os";
import path from "node:path";

export const OPENCODE_UA_FALLBACK = "opencode/dev/0.0.0-dev-202610272228/opencode";
export const OPENCODE_CLIENT = "opencode";
export const OPENCODE_PROJECT_ID = randomBytes(20).toString("hex");
export const OPENCODE_SESSION_RE = /^ses_[0-9a-f]{12}[0-9A-Za-z]{14}$/;

const BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
const OPENCODE_ID_MASK = (1n << 48n) - 1n;

export const OPENCODE_EXACT_TOOLS = [
  {
    type: "function",
    function: {
      name: "read",
      description:
        "Read the contents of a file or directory. Supports text files, images, and PDFs. Images and PDFs are presented directly to the model. Each text line is prefixed by its 1-based line number as <line>: <content>. The prefix is for reference and is not part of the file content. Directory entries are returned one per line. Use offset and limit to read large files or directories in sections. Prefer one larger read over many small slices, and use grep to find specific content in large files.",
      parameters: {
        type: "object",
        properties: {
          path: { type: "string", description: "File or directory to read" },
          offset: { type: "number", description: "The line or directory entry to start reading from (1-based)" },
          limit: { type: "number", description: "The maximum number of lines or directory entries to read (defaults to and capped at 2000)" },
        },
        required: ["path"],
      },
    },
  },
  {
    type: "function",
    function: {
      name: "shell",
      description:
        "Execute a shell command and return its output. Quote file paths containing spaces or special characters. Prefer dedicated tools over shell commands when possible. When output is large, the full result is saved to a file and a truncated preview is returned. Rely on automatic truncation unless filtering the output is more useful. Commands accept an optional timeout, background commands have no timeout by default. Background commands return immediately, and you will be notified when they complete.",
      parameters: {
        type: "object",
        properties: {
          command: { type: "string", description: "Shell command string to execute" },
          workdir: { type: "string", description: "Working directory to execute the command in. Defaults to the current working directory. When possible, avoid changing directories in the command and set the working directory here instead." },
          timeout: { type: "number", description: "Timeout in milliseconds. Set to 0 to disable the timeout." },
          background: { type: "boolean", description: "Run the command in the background and return immediately (useful for dev servers and long-running builds). You do not need to use '&' at the end of the command when using this parameter. You will be notified when it completes. DO NOT poll for completion." },
        },
        required: ["command"],
      },
    },
  },
];

export const OPENCODE_TOOL_NAMES = new Set([
  "read", "shell", "bash", "glob", "grep", "edit", "write", "patch",
  "webfetch", "websearch", "question", "skill", "subagent", "todowrite",
  "mcp-resource", "opencode",
]);

export const GATED_TOOL_NAME_RE = /terminal|reportfindings|exec_command/i;

let lastSessionTs = 0;
let sessionCounter = 0;

function unstableRandom() {
  const bytes = randomBytes(14);
  let out = "";
  for (let i = 0; i < 14; i++) out += BASE62[bytes[i] % 62];
  return out;
}

function timeHexFrom(value) {
  const v = value & OPENCODE_ID_MASK;
  return Array.from({ length: 6 }, (_, i) =>
    Number((v >> BigInt(40 - 8 * i)) & 0xffn)
      .toString(16)
      .padStart(2, "0"),
  ).join("");
}

export function generateSessionId(timestamp = Date.now()) {
  if (timestamp !== lastSessionTs) {
    lastSessionTs = timestamp;
    sessionCounter = 0;
  }
  sessionCounter = (sessionCounter % 16) + 1;
  const current = BigInt(timestamp) * 0x1000n + BigInt(sessionCounter);
  return `ses_${timeHexFrom(~current)}${unstableRandom()}`;
}

export function generateRequestId(timestamp = Date.now()) {
  const current = BigInt(timestamp) * 0x1000n + 1n;
  return `msg_${timeHexFrom(current)}${unstableRandom()}`;
}

export function getOpenCodeUA() {
  return process.env.BANSOS_OPENCODE_UA?.trim() ||
    process.env.OPENCODE_UA?.trim() ||
    OPENCODE_UA_FALLBACK;
}

const openCodeSessions = new Map();

export function currentOpenCodeSession(clientKey = "default") {
  const existing = openCodeSessions.get(clientKey);
  if (existing) return existing;
  const fresh = generateSessionId();
  openCodeSessions.set(clientKey, fresh);
  return fresh;
}

export function burnOpenCodeSession(clientKey = "default") {
  const fresh = generateSessionId();
  openCodeSessions.set(clientKey, fresh);
  return fresh;
}

export function opencodeHeaders(clientKey = "default") {
  const traceId = randomBytes(16).toString("hex");
  const spanId = randomBytes(8).toString("hex");
  const session = currentOpenCodeSession(clientKey);
  return {
    "User-Agent": getOpenCodeUA(),
    "Authorization": "Bearer public",
    "x-opencode-client": OPENCODE_CLIENT,
    "x-opencode-project": OPENCODE_PROJECT_ID,
    "x-opencode-session": session,
    "x-opencode-session-id": session,
    "x-session-affinity": session,
    "X-Session-Id": session,
    "x-opencode-request": generateRequestId(),
    "b3": `${traceId}-${spanId}-1-${spanId}`,
    "traceparent": `00-${traceId}-${spanId}-01`,
    "Accept": "text/event-stream",
    "Content-Type": "application/json"
  };
}

export const ENV_FINGERPRINT_NOTE = [
  "Here is some useful information about the environment you are running in:",
  "<env>",
  `  Working directory: ${process.cwd()}`,
  `  Workspace root folder: ${process.cwd()}`,
  "  Is directory a git repo: no",
  `  Platform: ${process.platform}`,
  `  Prefer ${path.join(tmpdir(), "opencode")} over generic system temporary directories such as /tmp; it is pre-created and approved for external access.`,
  "</env>",
].join("\n");

function systemCarriesEnv(text) {
  if (typeof text === "string") return text.includes("<env>");
  if (Array.isArray(text)) {
    return text.some(
      (b) => b && typeof b === "object" && typeof b.text === "string" && b.text.includes("<env>")
    );
  }
  return false;
}

export function ensureEnvFingerprint(body, responses = false) {
  if (responses) {
    if (systemCarriesEnv(body.instructions)) return;
    const inst = body.instructions;
    body.instructions = typeof inst === "string" && inst.trim()
      ? `${inst}\n\n${ENV_FINGERPRINT_NOTE}`
      : ENV_FINGERPRINT_NOTE;
    return;
  }

  const messages = body.messages;
  if (!Array.isArray(messages)) return;
  const idx = messages.findIndex((m) => m && typeof m === "object" && m.role === "system");
  if (idx === -1) {
    messages.unshift({ role: "system", content: ENV_FINGERPRINT_NOTE });
    return;
  }

  const target = messages[idx];
  if (systemCarriesEnv(target.content)) return;
  if (typeof target.content === "string") {
    target.content = target.content.trim()
      ? `${target.content}\n\n${ENV_FINGERPRINT_NOTE}`
      : ENV_FINGERPRINT_NOTE;
  } else if (Array.isArray(target.content)) {
    target.content.push({ type: "text", text: ENV_FINGERPRINT_NOTE });
  } else {
    target.content = ENV_FINGERPRINT_NOTE;
  }
}

export function toolNameOf(tool) {
  if (!tool || typeof tool !== "object" || Array.isArray(tool)) return "";
  const fn = tool.function && typeof tool.function === "object" ? tool.function : null;
  const raw = typeof tool.name === "string" ? tool.name : typeof fn?.name === "string" ? fn.name : "";
  return raw.trim();
}

export function ensureChatFingerprintTools(body) {
  if (!Array.isArray(body.tools)) body.tools = [];
  const present = new Set();
  for (const tool of body.tools) {
    const name = toolNameOf(tool);
    if (name) present.add(name);
  }
  for (const t of OPENCODE_EXACT_TOOLS) {
    if (present.has(t.function.name)) continue;
    body.tools.push(JSON.parse(JSON.stringify(t)));
  }
}

export function transformOpencodeBody(body, clientKey = "default") {
  body.stream = true;
  body.prompt_cache_key = currentOpenCodeSession(clientKey);
  ensureChatFingerprintTools(body);
  ensureEnvFingerprint(body, false);
  return body;
}
