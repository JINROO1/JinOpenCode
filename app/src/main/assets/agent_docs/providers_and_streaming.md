# Proveedores y streaming

`AiRepository` define el contrato de `streamTurn`; `CompositeAiRepository` delega por `ProviderProtocol` a OpenAI-compatible, Anthropic, Bansos/OpenCode o placeholder. Evita meter lógica de un protocolo en el ViewModel si pertenece a un cliente.

## Contratos

- Mensajes: `ChatTurnMessage` conserva roles, IDs de herramientas, tool calls e imágenes.
- Eventos de stream: `TextDelta`, `ReasoningSummaryDelta`, `Completed` y `Error`; el ViewModel acumula texto, resumen público del proveedor y tool calls y continúa el loop. Las rondas de herramientas no tienen un tope fijo: cada resultado vuelve al modelo hasta que emite una respuesta final o el usuario cancela. Se mantienen permisos y protección anti-loop para llamadas idénticas que fallan repetidamente. Nunca mostrar `reasoning_content` ni trazas privadas; las tarjetas plegables solo aceptan campos explícitos de resumen.
- El texto visible debe emitirse incrementalmente mientras llegan los eventos SSE. OpenAI-compatible/Responses y Bansos ya procesan deltas; Anthropic Messages usa `stream: true` y procesa `content_block_delta`. No acumular el cuerpo completo de una respuesta SSE antes de notificar `TextDelta`.
- El esfuerzo (`auto`, `low`, `medium`, `high`) se guarda por proveedor/modelo y solo se envía si el catálogo marca ese modelo como compatible: `reasoning_effort` en Chat Completions y `reasoning.effort` en Responses.
- Schemas: `OpenCodeToolSchemas`; pasar herramientas plugin/MCP y `disabledTools` al provider, sin omitir los controles del executor.
- Credenciales/configuración pertenecen al estado de preferencias/provider; no escribir tokens en logs, URLs, documentación o mensajes.

## Cambiar un proveedor

1. Definir o reutilizar `ProviderProtocol` y configuración del catálogo.
2. Mantener identidad, modelo, context/output limits y base URL.
3. Implementar streaming incremental y parseo robusto de tool-call deltas; los nombres/argumentos llegan fragmentados.
4. Manejar cancelación, respuesta vacía, HTTP error y fallback sin duplicar tool names ni reejecutar llamadas.
5. Añadir pruebas de contrato, catálogos, SSE y wire fingerprint donde aplique.

Anthropic usa formato Messages y `AnthropicClient`; Bansos/OpenCode transforma alias de tools y tiene fallback específico. No copiar headers o campos de un protocolo a otro sin verificar compatibilidad.
