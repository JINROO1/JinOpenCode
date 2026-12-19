# Extensiones de interfaz

La interfaz está en Jetpack Compose; los plugins JS/Bun corren en otro proceso en Debian. Nunca intentar cargar o ejecutar composables Android desde ese proceso.

## Contribuciones soportadas

- Agentes plugin (`agents`) aparecen como agente primario y/o subagente según `mode`, con prompt/modelo, límite de pasos, `baseMode` y tools deshabilitadas.
- Modos de plugin se presentan en el selector de modo de la barra superior y en la paleta de comandos. El estado guarda el ID en la sesión.
- `ui.actions` se muestra como entradas de acción en la paleta; su ejecución vuelve al host del plugin vía JSON-RPC y se dispara solamente por selección explícita.
- `ui.sections` añade secciones dentro del destino Extensiones. El host Compose solo renderiza headings, texto, divisores y botones declarativos para prompts/workflows; JS/TS también puede referenciar acciones registradas. JSON ofrece el subconjunto estático, sin callbacks de acción.
- `workflows` registra flujos con nombre en la paleta. JS/TS admite callbacks `execute(context)`; JSON declara un prompt estático (`label`, `description`, `prompt`) que entra al loop normal del agente y sus permisos.
- `prompts` registra plantillas estáticas con `id`, `label`, `description` y `prompt`. Aparecen en la paleta; seleccionar una envía su texto como mensaje de usuario y sigue el flujo de permisos normal del agente.

La lista de slots debe seguir declarativa y acotada (máximo 80 acciones, 80 workflows, 80 prompts y agentes, 12 secciones con 40 elementos cada una por plugin; IDs únicos dentro del namespace). Para añadir un slot de UI nuevo: definir un modelo con ID estable, label, descripción y tipo; validar en el host; renderizar en un componente Compose conocido con límites de longitud/cantidad; enrutar callbacks por el manager, mostrar errores/status y testear accesibilidad y lifecycle. No aceptar HTML, URLs de layout, nombres de clases o snippets de Compose desde plugin.

## Seguridad y lifecycle

El plugin es código confiable o no debe cargarse. La UI no debe ejecutar acciones al renderizar. Las acciones y workflows deben pedir contexto mínimo, devolver texto o JSON acotado y manejar el host caído. Son callbacks de plugin confiable y no reciben permiso granular del executor; las acciones mutantes deben ofrecerse como tools para usar la ruta de aprobación del host. Recargar destruye el worker previo; UI, modos y flujos se reconstruyen desde el estado actual. No conservar callbacks a un worker viejo.
