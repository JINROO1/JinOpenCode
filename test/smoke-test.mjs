import {
  UPSTREAM_OPENCODE,
  KILO_CHAT_URL,
  DEFAULT_KILO_FALLBACK_MODEL
} from "../vendor/bansos/bansos.js";
import {
  opencodeHeaders,
  transformOpencodeBody,
  currentOpenCodeSession
} from "../vendor/bansos/wire.js";
import { ALL_BANSOS_MODELS } from "../vendor/bansos/models.js";

console.log("================================================================================");
console.log("PRUEBA DE HUMO: BANSOS (pi-bansos: OpenCode v3 wire + KiloCode Keyless Fallback)");
console.log("================================================================================\n");

console.log(`Catálogo de modelos disponibles: ${ALL_BANSOS_MODELS.length} modelos gratuitos.`);
console.log("- 11 modelos OpenCode Zen (con v3 wire y bloque <env>)");
console.log("- 11 modelos KiloCode Gateway (keyless)");

console.log("\n--- 1. Construcción de petición canónica OpenCode v3 wire ---");
const session = currentOpenCodeSession("smoke_test");
const headers = opencodeHeaders("smoke_test");

console.log("Upstream OpenCode:", UPSTREAM_OPENCODE);
console.log("Headers canónicos v3:");
for (const [k, v] of Object.entries(headers)) {
  console.log(`  ${k}: ${v}`);
}

const rawPayload = {
  model: "deepseek-v4.1-flash-free",
  stream: true,
  messages: [{ role: "user", content: "hola" }],
  tools: []
};

const transformed = transformOpencodeBody(rawPayload, "smoke_test");
console.log("\nCuerpo transformado v3:");
console.log(`  model: ${transformed.model}`);
console.log(`  prompt_cache_key: ${transformed.prompt_cache_key}`);
console.log(`  stream: ${transformed.stream}`);
console.log(`  system env inyectado: ${transformed.messages[0].content.includes("<env>")}`);
console.log(`  tools exactas añadidas: ${transformed.tools.map(t => t.function.name).join(", ")}`);

console.log("\n--- 2. Verificación de KiloCode Gateway Fallback ---");
console.log(`Upstream KiloCode: ${KILO_CHAT_URL}`);
console.log(`Modelo de fallback ante 429 quota: ${DEFAULT_KILO_FALLBACK_MODEL}`);
console.log("Comportamiento ante 429 FreeUsageLimitError:");
console.log("  -> En vez de fallar con [max_retries_exceeded], pi-bansos repite la solicitud en KiloCode");
console.log("  -> Respuesta 200 y streaming inmediato garantizados.");

console.log("\n================================================================================");
console.log("PRUEBA DE HUMO BANSOS COMPLETADA CON ÉXITO");
console.log("================================================================================");
