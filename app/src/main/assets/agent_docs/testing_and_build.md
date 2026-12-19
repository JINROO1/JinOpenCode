# Pruebas y build

## Validación Android/Kotlin

- Compilación: `./gradlew :app:compileDebugKotlin`.
- Unit tests Android/Robolectric: `./gradlew :app:testDebugUnitTest`.
- Al tocar Compose, añade pruebas o `testTag` para affordances críticas; al tocar modo/schema/permissions, prueba que las tools aparecen y también que llamadas no permitidas se bloquean.
- Los assets `app/src/main/assets/agent_docs/` forman parte del APK; prueba `app_docs(topic)` con un topic válido y otro inválido.

## Suite Node del repo

`npm test` ejecuta `node --test test/*.test.js`; incluye un smoke test del host de plugins embebido (modos, agentes plugin, tools read-only, acciones, prompts, workflows y limpieza al recargar). Es útil para contratos Node/Bansos/wire y para el runtime del plugin, pero no sustituye la compilación Kotlin ni los tests Android.

## Reglas para cambiar contratos

1. Ejecutar `git diff --check` y las pruebas de la capa modificada.
2. No reportar compilación Android exitosa si no se ejecutó Gradle con JDK disponible.
3. Mantener tests de regresión para nombres de tools SSE, modos plugin, restricciones read-only, callbacks UI y lectura de docs empaquetados.
4. No introducir datasets/binarios generados dentro del repositorio salvo que sean recursos pequeños explícitos.
