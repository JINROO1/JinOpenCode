# Sesiones y persistencia

Room es la fuente de estado persistente para sesiones, mensajes, tool records, diffs y snapshots. La capa DAO está en `dev.jin.coder.data`; conserva IDs estables y contratos serializados por compatibilidad.

- `SessionEntity.mode` es String: almacena BUILD/PLAN existentes o el ID de un modo plugin; no cambiarlo a enum sin migración y sin plan para sesiones ya guardadas.
- Mensajes assistant con tool calls se guardan junto con sus tool outputs; al reconstruir historial conservar orden, `tool_call_id` y nombre de herramienta.
- Adjuntos e imágenes usan campos de serialización dedicados; no incluir base64 en el prompt de sistema.
- Diffs/undo/redo/checkpoints se gestionan con `WorkspaceSnapshotManager`; las escrituras deben producir diffs coherentes y hacer rollback ante error.
- Worktrees y forks mantienen la asociación de sesión/proyecto; no asumir que el workspace activo coincide con el root por defecto.

Al añadir estado: define entidad/DAO y serialización, revisa Room version/migrations, compatibilidad con fork/export/restore y pruebas de migración. No persistir callbacks de plugin; resolver IDs de extensión contra el registro actual al cargar la sesión y manejar plugin ausente con fallback visible.
