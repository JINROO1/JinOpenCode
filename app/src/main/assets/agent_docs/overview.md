# Guía interna de JinCoder para el agente

Consulta esta documentación bajo demanda con `app_docs(topic)` antes de cambiar código de arquitectura. Cada topic es un contrato mantenido junto con la app; el código y las pruebas siguen siendo la fuente definitiva cuando discrepen.

## Arquitectura

- Android UI: Jetpack Compose en `dev.jin.coder.ui` y `dev.jin.coder.ui.screens`.
- Coordinación del agente, sesiones, prompts, tool loop y comandos slash: `OpenCodeViewModel`.
- Contratos y ejecución de herramientas: `dev.jin.coder.agent.DebianToolExecutor`.
- Catálogo de schemas y orquestación de proveedores: `dev.jin.coder.ai.AiRepository` / `OpenCodeToolSchemas`.
- Plugins: `PluginHostManager`; ejecuta JS/TS en Node/Bun dentro de Debian por JSON-RPC stdio y suma contribuciones declarativas JSON.
- Estado de sesión: Room; `SessionEntity.mode` se conserva como String para permitir IDs de modo registrados por plugins sin cambiar el schema de base de datos.
- Entorno del proyecto: Debian PRoot; las rutas de plugins y módulos npm se resuelven en el workspace Debian activo.

## Registro de extensiones

La UI y el loop usan `AgentExtensionRegistry` para presentar modos nativos y aportados por plugins. Los tools de plugins ya pasan por schemas, controles de permiso del agente y `DebianToolExecutor`. Las acciones de UI declaradas aparecen en la paleta y solo se ejecutan cuando el usuario las selecciona.

No cargues código Android/Compose arbitrario desde un plugin. La UI de plugin debe usar contribuciones declarativas controladas por Compose; el host mantiene el lifecycle, permisos y renderizado.

## Flujo de cambios

1. Leer `plugin_architecture`, `modes_and_permissions`, `tools_and_workflows` o `ui_extensions` según el área.
2. Preservar compatibilidad con sesiones existentes (`BUILD`/`PLAN`) y plugins OpenCode ya soportados.
3. Registrar nuevas capacidades en un contrato tipado y validar en el host, no confiar en valores arbitrarios del plugin.
4. Aplicar políticas tanto al presentar tools al modelo como al ejecutar una tool; ocultarla del schema no es un límite de seguridad suficiente.
5. Probar registros válidos/invalidos, reload, colisiones, fallo del plugin y restauración de la sesión.
