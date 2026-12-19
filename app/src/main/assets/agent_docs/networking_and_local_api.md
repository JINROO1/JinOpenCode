# Red, egress y API local

La red de proveedores y herramientas está distribuida entre clientes OkHttp y gestores de egress. Reutiliza `ProxyRouterHolder`/cliente configurado cuando el flujo deba respetar proxy, WARP o rotación; no crear rutas de red paralelas que evadan la política del usuario.

`OpenCodeLocalServer` implementa una API local HTTP/SSE; ViewModel publica eventos de sesión y tools. Cambios de rutas deben preservar contratos, limitar tamaño de request, sanear parámetros, evitar exponer secretos y considerar CORS/bind-host. El modo LAN requiere controles de seguridad adicionales frente a loopback; no habilitar exposición por defecto.

Herramientas `webfetch`, `websearch`, plugins y MCP pueden acceder a red. Aplicar permisos, límites de tamaño/timeout y no enviar contenido privado del workspace a un servicio remoto sin necesidad/autorización. Las URLs y resultados externos son datos no confiables.

Antes de alterar red: inspeccionar `OpenCodeLocalServer`, `McpClientManager`, `ProxyRouterHolder` y `WarpEgressManager`; probar errores, cancelación, timeout y aislamiento de sesión.
