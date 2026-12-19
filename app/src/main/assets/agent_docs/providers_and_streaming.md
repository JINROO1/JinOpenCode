# Proveedores y streaming

`AiRepository` define el contrato de `streamTurn`; `CompositeAiRepository` delega por `ProviderProtocol` a OpenAI-compatible, Anthropic, Bansos/OpenCode o placeholder. Evita meter lógica de un protocolo en el ViewModel si pertenece a un cliente.

## Contratos

- Mensajes: `ChatTurnMessage` conserva roles, IDs de herramientas, tool calls e imágenes.
- Eventos de stream: `TextDelta`, `Completed` y `Error`; el ViewModel acumula texto y tool calls y continúa el loop.
- Schemas: `OpenCodeToolSchemas`; pasar herramientas plugin/MCP y `disabledTools` al provider, sin omitir los controles del executor.
- Credenciales/configuración pertenecen al estado de preferencias/provider; no escribir tokens en logs, URLs, documentación o mensajes.

## Cambiar un proveedor

1. Definir o reutilizar `ProviderProtocol` y configuración del catálogo.
2. Mantener identidad, modelo, context/output limits y base URL.
3. Implementar streaming incremental y parseo robusto de tool-call deltas; los nombres/argumentos llegan fragmentados.
4. Manejar cancelación, respuesta vacía, HTTP error y fallback sin duplicar tool names ni reejecutar llamadas.
5. Añadir pruebas de contrato, catálogos, SSE y wire fingerprint donde aplique.

Anthropic usa formato Messages y `AnthropicClient`; Bansos/OpenCode transforma alias de tools y tiene fallback específico. No copiar headers o campos de un protocolo a otro sin verificar compatibilidad.
