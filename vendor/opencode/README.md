# Proveedor `opencode-free` (OpenCode v2 Free Models)

Implementación del carril de modelos gratuitos de OpenCode v2 sin cuenta y sin API key para **JinOpenCode**.

El gateway gratuito de OpenCode no es una API pública: valida de forma estricta la forma de las peticiones para asegurarse de que proceden del cliente oficial de OpenCode CLI v2. Si falta una cabecera, el formato de sesión no es exacto, no se envía el preámbulo o faltan las herramientas oficiales, el gateway responde con `403 FreeTierError` o `429 FreeUsageLimitError`.

---

## 1. Contrato del Gateway

| Parámetro | Valor |
|---|---|
| **Endpoint** | `POST https://opencode.ai/inference/openai/v1/chat/completions` (No usar `/zen/v1` ni `/inference/v1`) |
| **Auth** | `Authorization: Bearer public` (literal `public`, sin ninguna otra credencial) |
| **User-Agent** | `opencode/latest/2.1.0/cli` (Mayor >= 2. Override mediante env `OPENCODE_FREE_UA` o `OPENCODE_UA`) |
| **Modelos válidos** | Debe terminar en `-free` (ej. `deepseek-v4.1-flash-free`, `muse-ember-1.1-free`) o ser `big-pickle` |
| **Streaming** | `stream: true` obligatorio (no existe modo no-streaming en el tier gratuito) |

---

## 2. Cabeceras y justificación de cada una

Todas las siguientes cabeceras son obligatorias en cada solicitud:

- `authorization: Bearer public`: Token anónimo público aceptado por el gateway v2.
- `user-agent: opencode/latest/2.1.0/cli`: Formato gramatical `opencode/<canal>/<semver>/<cliente>`. Versiones v1 (`opencode/1.18.x`) o majors inferiores a 2 provocan `403 FreeTierError` o `426 Upgrade Required`.
- `x-opencode-client: cli`: Indica al router que la llamada proviene de la interfaz de línea de comandos oficial.
- `x-opencode-project: <sha1_hex_40>`: Identificador único del proyecto local. Se calcula como `sha1("git-remote:" + urlGitNormalizada)` si hay repositorio Git con remoto, o `sha1("directory:" + rutaAbsoluta)` si no lo hay.
- `x-opencode-session: <ses_...>`: Identificador de sesión canónico acuñado con la marca de tiempo actual.
- `x-opencode-session-id`: Mismo valor que `x-opencode-session`.
- `x-session-affinity`: Mismo valor que `x-opencode-session`, utilizado por el balanceador upstream para retener afinidad de sesión.
- `x-session-id`: Mismo valor que `x-opencode-session`.
- `accept: text/event-stream`: Exige flujo de eventos SSE.
- `content-type: application/json`: Codificación del cuerpo.
- **NO ENVIAR `x-opencode-request`**: Esta cabecera pertenece al cliente v1 y provoca un `403 FreeTierError` inmediato en v2.

---

## 3. Algoritmo de Session ID canónico

El Session ID sigue el formato:
```
ses_ + 12 hex de ~(Date.now() * 0x1000 + counter) [enmascarado a 48 bits] + 14 chars base62 (0-9A-Za-z)
```
- Longitud total: exactamente **30 caracteres**.
- Regex de validación: `^ses_[0-9a-f]{12}[0-9A-Za-z]{14}$`.
- El contador es un módulo que se reinicia al cambiar el milisegundo y permanece estrictamente entre 1 y 16.
- La marca de tiempo debe ser actual: el gateway valida la fecha del timestamp descifrando los primeros 12 hex y rechaza marcas de tiempo viejas o futuras.

---

## 4. Preámbulo del Harness y Manifiesto de Tools

1. **Preámbulo del sistema (`agent-preamble.txt`)**:
   El gateway compara el inicio del mensaje del sistema con el texto de bienvenida oficial del harness de OpenCode CLI v2.1.4. Se inyecta al principio del mensaje con rol `system` de forma **idempotente** (si ya está presente, no se duplica).

2. **Manifiesto de herramientas (`agent-tools.json`)**:
   El gateway exige la presencia de las herramientas oficiales (`read`, `edit`, `glob`, `grep`, `shell`, `write`, `execute`, etc.) con sus descripciones y esquemas JSON reales, así como `tool_choice: "auto"`.
   - Se adjuntan primero las herramientas del manifiesto.
   - A continuación se añaden las herramientas reales del agente.
   - **Aliasing de colisiones**: Si una herramienta del agente tiene el mismo nombre que una del manifiesto (`read`, `shell`, etc.), se aliasa en el cable como `<nombre>_client` (ej. `read_client`).
   - **Filtrado en respuesta**: Al recibir las llamadas a tools del modelo:
     - Las llamadas a `<nombre>_client` se renombran de vuelta al nombre original del agente.
     - Se conservan únicamente las herramientas que el agente sabe ejecutar.
     - Se descartan herramientas propias del manifiesto que el agente no haya definido y herramientas alucinadas.

---

## 5. Sesión estable y rotación ante 429

1. **Sesión estable por conversación**:
   Se almacena un mapa `conversationId -> { sessionId, projectId }` con TTL de 30 minutos y límite de entradas LRU. La cuota gratuita se contabiliza por sesión; acuñar una sesión nueva en cada turno quema la cuota rápidamente.
2. **Rotación ante 429 `FreeUsageLimitError`**:
   Cuando el gateway responde HTTP 429 con mensaje de límite de uso alcanzado, se descarta la sesión y se acuña un par `sessionId` + `projectId` nuevo (como una instalación limpia), reintentando inmediatamente.
3. **Reintentos en 429 `overloaded` y 5xx**:
   Ante sobrecarga temporal del servicio de inferencia (`overloaded`) o errores 5xx del gateway, se reintenta manteniendo la misma identidad con retroceso exponencial (800ms, 1600ms, 2400ms, 3200ms, 4000ms, máx 8 intentos con jitter 0-250ms).
4. **Errores tipados (sin reintentos ciegos)**:
   - `403` -> `free_tier_rejected`
   - `426` -> `upgrade_required`
   - `401` -> `invalid_credential`
   - `429` -> `rate_limited`
   - `5xx` -> `gateway_error`
5. **Pacing**:
   Se separa cada petición consecutiva al menos **2,5 segundos** (token bucket / interval lock) para evitar disparar el limitador de ráfagas.

---

## 6. Cómo re-capturar el preámbulo y el manifiesto

Si OpenCode actualiza su harness o sus esquemas de herramientas en versiones futuras:

1. **Obtener la captura de red de un cliente CLI oficial v2**:
   - Con mitmproxy o inspeccionando una sesión de OpenCode CLI v2:
     ```bash
     mitmproxy --listen-port 8080
     HTTPS_PROXY=http://localhost:8080 opencode run "hola"
     ```
   - O descargando las actualizaciones de las fuentes de referencia:
     - Preámbulo: `https://raw.githubusercontent.com/12errh/zen-proxy/main/agent-preamble.txt`
     - Manifiesto: `https://raw.githubusercontent.com/12errh/zen-proxy/main/agent-tools.json`
2. **Actualizar los fixtures en el repositorio**:
   ```bash
   curl -sL https://raw.githubusercontent.com/12errh/zen-proxy/main/agent-preamble.txt -o vendor/opencode/agent-preamble.txt
   curl -sL https://raw.githubusercontent.com/12errh/zen-proxy/main/agent-tools.json -o vendor/opencode/agent-tools.json
   cp vendor/opencode/agent-preamble.txt app/src/main/assets/opencode/
   cp vendor/opencode/agent-tools.json app/src/main/assets/opencode/
   ```
3. **Ejecutar los tests unitarios**:
   ```bash
   npm test
   ```
