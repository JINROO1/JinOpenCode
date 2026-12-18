# Proveedor `bansos` (Port de la extensión pi-bansos)

Implementación del carril de modelos gratuitos de **pi-bansos** (`bansos`) para **JinOpenCode**.

---

## Características de la Arquitectura `pi-bansos`

1. **Doble Carril Upstream (22 Modelos Gratuitos)**:
   - **OpenCode Zen (11 modelos)**: `deepseek-v4.1-flash-free`, `big-pickle`, `mimo-v2.6-flash-free`, `flint-v1.1-free`, `hy4-flash-free`, `iceman-free`, `muse-ember-1.1-free`, `nemotron-3.5-lightning-free`, `nemotron-3.5-super-vl-free`, `seaglass-alpha-free`, `subq-savant-1.4-free`.
   - **KiloCode Gateway Keyless (11 modelos)**: `kilo-auto/free`, `meta/muse-ember-1.1:free`, `nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free`, `nvidia/nemotron-3-ultra-550b-a55b:free`, `nvidia/nemotron-3.5-lightning:free`, `nvidia/nemotron-3.5-super-vl:free`, `openrouter/free`, `recursive/flint-v1.1:free`, `reflection/beam-contributor`, `stealth/glyph-cluster`, `liquid/lfm-3-1.7b:free`.

2. **OpenCode v3 Wire Fingerprint**:
   - **User-Agent**: `opencode/dev/0.0.0-dev-202610272228/opencode` (dev-wire stamp canónico).
   - **Authorization**: `Bearer public`.
   - **x-opencode-client**: `opencode` (identidad de cliente v3).
   - **x-opencode-project**: Hash hexadecimal de 40 caracteres por arranque.
   - **x-opencode-session**: `ses_<12_hex><14_base62>`.
   - **x-opencode-session-id**, **x-session-affinity**, **X-Session-Id**: Las cuatro cabeceras de sesión sincronizadas.
   - **x-opencode-request**: `msg_<12_hex><14_base62>` (identificador canónico por solicitud).
   - **b3** y **traceparent**: Cabeceras de rastreo distribuido de OpenCode.
   - **prompt_cache_key**: Vinculado a la sesión en el cuerpo JSON de la petición.
   - **Bloque `<env>`**: El bloque de entorno canónico de OpenCode CLI inyectado en el mensaje del sistema.
   - **Herramientas Exactas**: Definiciones exactas de `read` y `shell` de OpenCode adjuntas en `tools`, con aliasing (`_pi`) de herramientas del llamador en colisión.

3. **Fallback Automático a KiloCode en HTTP 429**:
   - Si la IP o la sesión alcanzan el límite de cuota gratuita en OpenCode (`429 FreeUsageLimitError`), en lugar de fallar tras múltiples reintentos con `[max_retries_exceeded]`, la petición se repite automáticamente en el gateway gratuito keyless de KiloCode (`https://api.kilo.ai/api/gateway/chat/completions`) usando el modelo de respaldo `kilo-auto/free` (o `meta/muse-ember-1.1:free` / `openrouter/free`), garantizando respuesta 200 y streaming inmediato al usuario.
