package dev.jin.coder.agent

import dev.jin.coder.data.SessionEntity
import dev.jin.coder.proot.DebianRootfsInstaller
import java.io.File
import java.text.Normalizer
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class ProjectTemplate(
    val id: String,
    val label: String,
    val description: String
) {
    EMPTY("empty", "Vacío", "Estructura limpia con README.md y .gitignore"),
    WEB("web", "Web (HTML/JS)", "index.html, styles.css y app.js listos para vista previa"),
    NODE("node", "Node.js", "package.json e index.js con script de inicio"),
    EXPRESS("express", "Express API", "Servidor REST minimalista con Express y healthcheck"),
    REACT_VITE("vite", "React / Vite", "React + Vite 6 WASM (seguro en PRoot/arm64)"),
    REACT_TAILWIND_VITE("react_tailwind", "React + Tailwind", "React + Tailwind CSS v3 + Vite 6 WASM"),
    VUE_VITE("vue_vite", "Vue 3 / Vite", "Vue 3 + Vite 6 WASM (sin binarios nativos)"),
    SVELTE_VITE("svelte_vite", "Svelte 5 / Vite", "Svelte + Vite 6 WASM (sin binarios nativos)"),
    PYTHON("python", "Python", "main.py, requirements.txt y estructura básica"),
    FASTAPI("fastapi", "FastAPI", "API REST en Python con endpoint /health")
}

data class WorkspaceProjectInfo(
    val name: String,
    val slug: String,
    val debianPath: String,
    val fileCount: Int,
    val sessionCount: Int,
    val hasGit: Boolean,
    val hasMemory: Boolean,
    val isRootWorkspace: Boolean,
    val lastModifiedMillis: Long,
    val sizeBytes: Long = 0L,
    val isPinned: Boolean = false
)

object WorkspaceProjectManager {
    const val ROOT_WORKSPACE_DEBIAN = "/root/workspace"
    private val SKIP_DIR_NAMES = setOf(
        ".git", ".opencode", "node_modules", "build", ".gradle",
        "__pycache__", ".venv", "venv", "dist", "out", "target"
    )
    private val VALID_SLUG_REGEX = Regex("^[a-z0-9][a-z0-9_-]{0,47}$")
    private val SAFE_GIT_URL_REGEX = Regex("^(https?://|git@[A-Za-z0-9.-]+:)[^\\s;&|`$()<>\"'\\\\]+$")

    fun sanitizeSlug(rawName: String): String {
        return Normalizer.normalize(rawName.trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .replace(Regex("-+"), "-")
            .trim('-', '_')
            .take(48)
    }

    fun isValidSlug(slug: String): Boolean =
        slug.isNotBlank() && VALID_SLUG_REGEX.matches(slug) && !slug.contains("..")

    fun validateGitCloneUrl(url: String): Boolean {
        val clean = url.trim()
        if (clean.isEmpty() || clean.startsWith("-") || clean.length > 300) return false
        return SAFE_GIT_URL_REGEX.matches(clean)
    }

    fun deriveNameFromGitUrl(url: String): String {
        val clean = url.trim().trimEnd('/').removeSuffix(".git")
        val tail = clean.substringAfterLast('/').substringAfterLast(':')
        return sanitizeSlug(tail).ifBlank { "repo" }
    }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }

    fun projectDebianPath(slug: String): String {
        require(isValidSlug(slug)) { "Nombre de proyecto inválido: $slug" }
        return "$ROOT_WORKSPACE_DEBIAN/$slug"
    }

    fun displayNameForPath(projectPathDebian: String): String {
        val clean = projectPathDebian.trim().trimEnd('/')
        if (clean.isBlank() || clean == ROOT_WORKSPACE_DEBIAN) return "Workspace raíz"
        return clean.substringAfterLast('/').ifBlank { "Workspace raíz" }
    }

    fun resolveHostProjectDir(installer: DebianRootfsInstaller, projectPathDebian: String): File {
        val rootCanonical = installer.workspaceDir.canonicalFile
        val clean = projectPathDebian.trim().trimEnd('/')
        if (clean.isBlank() || clean == ROOT_WORKSPACE_DEBIAN) {
            return rootCanonical
        }
        if (clean.startsWith("$ROOT_WORKSPACE_DEBIAN/")) {
            val rel = clean.removePrefix("$ROOT_WORKSPACE_DEBIAN/")
            val candidate = File(rootCanonical, rel).canonicalFile
            if (candidate.path.startsWith(rootCanonical.path + File.separator)) {
                return candidate
            }
        }
        return rootCanonical
    }

    fun listProjects(
        installer: DebianRootfsInstaller,
        sessions: List<SessionEntity>,
        pinnedPaths: Set<String> = emptySet()
    ): List<WorkspaceProjectInfo> {
        val rootDir = installer.workspaceDir.apply { mkdirs() }
        val normalizedPins = pinnedPaths.map { normalizeProjectPath(it) }.toSet()
        val sessionsByPath = sessions.groupBy { normalizeProjectPath(it.projectPath) }
        val results = mutableListOf<WorkspaceProjectInfo>()

        val subDirs = rootDir.listFiles()
            ?.filter { it.isDirectory && it.name !in SKIP_DIR_NAMES && !it.name.startsWith(".") }
            .orEmpty()

        for (dir in subDirs) {
            val debianPath = "$ROOT_WORKSPACE_DEBIAN/${dir.name}"
            val (fileCount, sizeBytes) = countFilesAndSize(dir)
            val hasGit = File(dir, ".git").exists()
            val hasMemory = File(dir, ".opencode/memory.md").exists()
            val matchedSessions = sessionsByPath[debianPath].orEmpty()
            val lastMod = maxOf(dir.lastModified(), matchedSessions.maxOfOrNull { it.updatedAt } ?: 0L)
            results.add(
                WorkspaceProjectInfo(
                    name = dir.name,
                    slug = dir.name,
                    debianPath = debianPath,
                    fileCount = fileCount,
                    sessionCount = matchedSessions.size,
                    hasGit = hasGit,
                    hasMemory = hasMemory,
                    isRootWorkspace = false,
                    lastModifiedMillis = lastMod,
                    sizeBytes = sizeBytes,
                    isPinned = debianPath in normalizedPins
                )
            )
        }

        val discoveredPaths = results.map { it.debianPath }.toSet()
        for ((path, list) in sessionsByPath) {
            if (path == ROOT_WORKSPACE_DEBIAN || path in discoveredPaths) continue
            if (!path.startsWith("$ROOT_WORKSPACE_DEBIAN/")) continue
            val slug = path.removePrefix("$ROOT_WORKSPACE_DEBIAN/").substringBefore('/')
            if (!isValidSlug(slug)) continue
            val hostDir = resolveHostProjectDir(installer, path)
            val (fc, sz) = if (hostDir.exists()) countFilesAndSize(hostDir) else (0 to 0L)
            results.add(
                WorkspaceProjectInfo(
                    name = slug,
                    slug = slug,
                    debianPath = path,
                    fileCount = fc,
                    sessionCount = list.size,
                    hasGit = File(hostDir, ".git").exists(),
                    hasMemory = File(hostDir, ".opencode/memory.md").exists(),
                    isRootWorkspace = false,
                    lastModifiedMillis = list.maxOfOrNull { it.updatedAt } ?: 0L,
                    sizeBytes = sz,
                    isPinned = path in normalizedPins
                )
            )
        }

        val sortedSubs = results.sortedWith(
            compareByDescending<WorkspaceProjectInfo> { it.isPinned }
                .thenByDescending { it.lastModifiedMillis }
        )

        val rootSessions = sessionsByPath[ROOT_WORKSPACE_DEBIAN].orEmpty()
        val rootLoose = rootDir.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }.orEmpty()
        val includeRoot = rootLoose.isNotEmpty() || rootSessions.isNotEmpty() || File(rootDir, ".git").exists()
        val all = mutableListOf<WorkspaceProjectInfo>()
        all.addAll(sortedSubs)
        if (includeRoot) {
            all.add(
                WorkspaceProjectInfo(
                    name = "Workspace raíz",
                    slug = "workspace",
                    debianPath = ROOT_WORKSPACE_DEBIAN,
                    fileCount = rootLoose.size,
                    sessionCount = rootSessions.size,
                    hasGit = File(rootDir, ".git").exists(),
                    hasMemory = File(rootDir, ".opencode/memory.md").exists(),
                    isRootWorkspace = true,
                    lastModifiedMillis = maxOf(rootDir.lastModified(), rootSessions.maxOfOrNull { it.updatedAt } ?: 0L),
                    sizeBytes = rootLoose.sumOf { it.length() },
                    isPinned = ROOT_WORKSPACE_DEBIAN in normalizedPins
                )
            )
        }
        return all
    }

    fun createProject(
        installer: DebianRootfsInstaller,
        rawName: String,
        template: ProjectTemplate = ProjectTemplate.EMPTY,
        initMemoryFile: Boolean = true
    ): Result<WorkspaceProjectInfo> = runCatching {
        val displayName = rawName.trim()
        if (displayName.isEmpty()) throw IllegalArgumentException("Escribe un nombre para el proyecto.")
        val slug = sanitizeSlug(displayName)
        if (!isValidSlug(slug)) throw IllegalArgumentException("Usa letras, números, guiones o guiones bajos para el nombre.")
        val rootCanonical = installer.workspaceDir.apply { mkdirs() }.canonicalFile
        val projectDir = File(rootCanonical, slug).canonicalFile
        if (!projectDir.path.startsWith(rootCanonical.path + File.separator)) {
            throw SecurityException("Ruta de proyecto fuera del workspace.")
        }
        if (projectDir.exists()) {
            throw IllegalStateException("Ya existe una carpeta '$slug' en /root/workspace. Selecciónala o usa otro nombre.")
        }
        if (!projectDir.mkdirs()) throw IllegalStateException("No se pudo crear el directorio '$slug'.")

        writeTemplateFiles(projectDir, displayName, template)
        if (initMemoryFile) {
            val memoryFile = File(projectDir, ".opencode/memory.md")
            memoryFile.parentFile?.mkdirs()
            memoryFile.writeText(
                buildString {
                    appendLine("# Memoria del proyecto: $displayName")
                    appendLine()
                    appendLine("- Ruta: /root/workspace/$slug")
                    appendLine("- Plantilla: ${template.label}")
                    appendLine("- Notas y convenciones:")
                    appendLine("  - (El agente puede guardar aquí comandos de build, arquitectura y decisiones clave.)")
                }
            )
        }

        val (fc, sz) = countFilesAndSize(projectDir)
        WorkspaceProjectInfo(
            name = displayName,
            slug = slug,
            debianPath = "$ROOT_WORKSPACE_DEBIAN/$slug",
            fileCount = fc,
            sessionCount = 0,
            hasGit = false,
            hasMemory = initMemoryFile,
            isRootWorkspace = false,
            lastModifiedMillis = System.currentTimeMillis(),
            sizeBytes = sz
        )
    }

    fun renameProject(
        installer: DebianRootfsInstaller,
        oldDebianPath: String,
        rawNewName: String
    ): Result<WorkspaceProjectInfo> = runCatching {
        val cleanOld = normalizeProjectPath(oldDebianPath)
        if (cleanOld == ROOT_WORKSPACE_DEBIAN) {
            throw IllegalArgumentException("No se puede renombrar el workspace raíz.")
        }
        val newSlug = sanitizeSlug(rawNewName)
        if (!isValidSlug(newSlug)) {
            throw IllegalArgumentException("Nombre de proyecto inválido.")
        }
        val rootCanonical = installer.workspaceDir.canonicalFile
        val oldDir = resolveHostProjectDir(installer, cleanOld).canonicalFile
        if (!oldDir.path.startsWith(rootCanonical.path + File.separator) || !oldDir.exists()) {
            throw IllegalStateException("Proyecto origen no encontrado.")
        }
        val newDir = File(rootCanonical, newSlug).canonicalFile
        if (!newDir.path.startsWith(rootCanonical.path + File.separator)) {
            throw SecurityException("Ruta destino inválida.")
        }
        if (newDir.exists() && newDir != oldDir) {
            throw IllegalStateException("Ya existe un proyecto llamado '$newSlug'.")
        }
        if (oldDir != newDir && !oldDir.renameTo(newDir)) {
            oldDir.copyRecursively(newDir, overwrite = true)
            oldDir.deleteRecursively()
        }
        val (fc, sz) = countFilesAndSize(newDir)
        WorkspaceProjectInfo(
            name = newSlug,
            slug = newSlug,
            debianPath = "$ROOT_WORKSPACE_DEBIAN/$newSlug",
            fileCount = fc,
            sessionCount = 0,
            hasGit = File(newDir, ".git").exists(),
            hasMemory = File(newDir, ".opencode/memory.md").exists(),
            isRootWorkspace = false,
            lastModifiedMillis = System.currentTimeMillis(),
            sizeBytes = sz
        )
    }

    fun deleteProject(installer: DebianRootfsInstaller, debianPath: String): Result<Unit> = runCatching {
        val clean = normalizeProjectPath(debianPath)
        if (clean == ROOT_WORKSPACE_DEBIAN) {
            throw IllegalArgumentException("No se puede eliminar el workspace raíz.")
        }
        val rootCanonical = installer.workspaceDir.canonicalFile
        val dir = resolveHostProjectDir(installer, clean).canonicalFile
        if (!dir.path.startsWith(rootCanonical.path + File.separator)) {
            throw SecurityException("Ruta de proyecto fuera del workspace.")
        }
        if (dir.exists() && !dir.deleteRecursively()) {
            throw IllegalStateException("No se pudo eliminar la carpeta '${dir.name}'.")
        }
    }

    fun exportProjectToZip(
        installer: DebianRootfsInstaller,
        debianPath: String,
        targetZipFile: File
    ): Result<Int> = runCatching {
        val dir = resolveHostProjectDir(installer, debianPath).canonicalFile
        if (!dir.exists() || !dir.isDirectory) {
            throw IllegalStateException("Carpeta de proyecto no encontrada.")
        }
        targetZipFile.parentFile?.mkdirs()
        var count = 0
        ZipOutputStream(targetZipFile.outputStream()).use { zos ->
            dir.walkTopDown()
                .onEnter { sub -> sub == dir || sub.name !in SKIP_DIR_NAMES }
                .filter { it.isFile && it.canonicalFile != targetZipFile.canonicalFile }
                .forEach { file ->
                    val entryName = file.relativeTo(dir).path.replace("\\", "/")
                    zos.putNextEntry(ZipEntry(entryName))
                    file.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                    count++
                }
        }
        count
    }

    fun importProjectFromZip(
        installer: DebianRootfsInstaller,
        zipFile: File,
        rawName: String
    ): Result<WorkspaceProjectInfo> = runCatching {
        if (!zipFile.exists() || !zipFile.isFile) {
            throw IllegalStateException("Archivo ZIP no encontrado.")
        }
        val slug = sanitizeSlug(rawName)
        if (!isValidSlug(slug)) {
            throw IllegalArgumentException("Nombre de proyecto inválido.")
        }
        val rootCanonical = installer.workspaceDir.apply { mkdirs() }.canonicalFile
        val projectDir = File(rootCanonical, slug).canonicalFile
        if (!projectDir.path.startsWith(rootCanonical.path + File.separator)) {
            throw SecurityException("Ruta destino inválida.")
        }
        if (projectDir.exists()) {
            throw IllegalStateException("Ya existe un proyecto '$slug'.")
        }
        projectDir.mkdirs()

        val canonicalBase = projectDir.canonicalPath + File.separator
        ZipInputStream(zipFile.inputStream()).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            var filesExtracted = 0
            while (entry != null) {
                val outFile = File(projectDir, entry.name).canonicalFile
                if (!outFile.path.startsWith(canonicalBase)) {
                    projectDir.deleteRecursively()
                    throw SecurityException("Entrada ZIP insegura (Zip-Slip detectado): ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { zis.copyTo(it) }
                    filesExtracted++
                }
                if (filesExtracted > 2_000) break
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val (fc, sz) = countFilesAndSize(projectDir)
        WorkspaceProjectInfo(
            name = slug,
            slug = slug,
            debianPath = "$ROOT_WORKSPACE_DEBIAN/$slug",
            fileCount = fc,
            sessionCount = 0,
            hasGit = File(projectDir, ".git").exists(),
            hasMemory = File(projectDir, ".opencode/memory.md").exists(),
            isRootWorkspace = false,
            lastModifiedMillis = System.currentTimeMillis(),
            sizeBytes = sz
        )
    }

    private fun normalizeProjectPath(path: String): String {
        val clean = path.trim().trimEnd('/')
        return if (clean.isBlank()) ROOT_WORKSPACE_DEBIAN else clean
    }

    private fun countFilesAndSize(dir: File): Pair<Int, Long> {
        if (!dir.exists() || !dir.isDirectory) return 0 to 0L
        var count = 0
        var totalSize = 0L
        dir.walkTopDown()
            .onEnter { sub ->
                sub == dir || (sub.name !in SKIP_DIR_NAMES && !sub.name.startsWith("."))
            }
            .maxDepth(4)
            .forEach { f ->
                if (f.isFile && count < 5000) {
                    count++
                    totalSize += f.length()
                }
            }
        return count to totalSize
    }

    internal fun writeTemplateFiles(dir: File, displayName: String, template: ProjectTemplate) {
        val gitignore = "node_modules/\nbuild/\ndist/\n.venv/\n__pycache__/\n.env\n*.log\n"
        File(dir, ".gitignore").writeText(gitignore)
        val pkgName = sanitizeSlug(displayName).ifBlank { "app" }
        when (template) {
            ProjectTemplate.EMPTY -> {
                File(dir, "README.md").writeText("# $displayName\n\nProyecto creado en JinCoder.\n")
            }
            ProjectTemplate.WEB -> {
                File(dir, "README.md").writeText("# $displayName\n\nProyecto web estático (HTML/CSS/JS).\n")
                File(dir, "index.html").writeText(
                    """
                    <!DOCTYPE html>
                    <html lang="es">
                    <head>
                      <meta charset="UTF-8" />
                      <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                      <title>$displayName</title>
                      <link rel="stylesheet" href="styles.css" />
                    </head>
                    <body>
                      <main class="card">
                        <h1>$displayName</h1>
                        <p id="status">Listo para empezar.</p>
                        <button id="actionBtn" type="button">Probar interacción</button>
                      </main>
                      <script src="app.js"></script>
                    </body>
                    </html>
                    """.trimIndent() + "\n"
                )
                File(dir, "styles.css").writeText(
                    """
                    :root { color-scheme: dark; }
                    body {
                      margin: 0; min-height: 100vh; display: grid; place-items: center;
                      font-family: system-ui, sans-serif; background: #0d1117; color: #e6edf3;
                    }
                    .card { padding: 2rem; border: 1px solid #30363d; border-radius: 12px; max-width: 420px; }
                    button { margin-top: 1rem; padding: 0.6rem 1rem; border-radius: 8px; border: 0; cursor: pointer; }
                    """.trimIndent() + "\n"
                )
                File(dir, "app.js").writeText(
                    """
                    const btn = document.getElementById('actionBtn');
                    const status = document.getElementById('status');
                    let count = 0;
                    btn?.addEventListener('click', () => {
                      count += 1;
                      status.textContent = `Interacciones: ${'$'}{count}`;
                    });
                    """.trimIndent() + "\n"
                )
            }
            ProjectTemplate.NODE -> {
                File(dir, "README.md").writeText("# $displayName\n\nEjecuta `npm start` o `npm test`.\n")
                File(dir, "package.json").writeText(
                    """
                    {
                      "name": "$pkgName",
                      "version": "1.0.0",
                      "type": "module",
                      "scripts": {
                        "start": "node index.js",
                        "test": "node --test"
                      }
                    }
                    """.trimIndent() + "\n"
                )
                File(dir, "index.js").writeText("console.log('Hola desde $displayName');\n")
            }
            ProjectTemplate.EXPRESS -> {
                File(dir, "README.md").writeText("# $displayName\n\nEjecuta `npm install && npm start`.\n")
                File(dir, "package.json").writeText(
                    """
                    {
                      "name": "$pkgName",
                      "version": "1.0.0",
                      "type": "module",
                      "scripts": { "start": "node server.js" },
                      "dependencies": { "express": "^4.21.0" }
                    }
                    """.trimIndent() + "\n"
                )
                File(dir, "server.js").writeText(
                    """
                    import express from 'express';
                    const app = express();
                    const port = process.env.PORT || 3000;
                    app.use(express.json());
                    app.get('/health', (_req, res) => res.json({ status: 'ok', app: '$pkgName' }));
                    app.listen(port, '0.0.0.0', () => console.log(`Servidor en http://localhost:${'$'}{port}`));
                    """.trimIndent() + "\n"
                )
            }
            ProjectTemplate.REACT_VITE -> {
                File(dir, "README.md").writeText(
                    "# $displayName\n\nEjecuta `npm install && npm run dev`.\n\n" +
                        "Configurado con `esbuild-wasm` y `@rollup/wasm-node` (via `overrides` en `package.json`) para evitar `SIGBUS`/`SIGILL` en PRoot/Android arm64.\n"
                )
                File(dir, "package.json").writeText(
                    """
                    {
                      "name": "$pkgName",
                      "private": true,
                      "version": "0.1.0",
                      "type": "module",
                      "scripts": { "dev": "vite --host 0.0.0.0", "build": "vite build" },
                      "dependencies": { "react": "^18.3.1", "react-dom": "^18.3.1" },
                      "devDependencies": { "@vitejs/plugin-react": "^4.7.0", "vite": "^6.4.6" },
                      "overrides": {
                        "esbuild": "npm:esbuild-wasm@^0.25.12",
                        "rollup": "npm:@rollup/wasm-node@^4.71.1"
                      }
                    }
                    """.trimIndent() + "\n"
                )
                File(dir, "vite.config.js").writeText(
                    "import { defineConfig } from 'vite';\n" +
                        "import react from '@vitejs/plugin-react';\n\n" +
                        "export default defineConfig({\n  plugins: [react()]\n});\n"
                )
                File(dir, "index.html").writeText("<!doctype html><html><body><div id=\"root\"></div><script type=\"module\" src=\"/src/main.jsx\"></script></body></html>\n")
                File(dir, "src").mkdirs()
                File(dir, "src/main.jsx").writeText("import React from 'react';\nimport { createRoot } from 'react-dom/client';\nimport App from './App.jsx';\ncreateRoot(document.getElementById('root')).render(<App />);\n")
                File(dir, "src/App.jsx").writeText("import React from 'react';\nexport default function App() {\n  return <main><h1>$displayName</h1></main>;\n}\n")
            }
            ProjectTemplate.REACT_TAILWIND_VITE -> {
                File(dir, "README.md").writeText(
                    "# $displayName\n\nReact + Tailwind CSS + Vite 6 WASM (PRoot/arm64 safe).\nEjecuta `npm install && npm run dev`.\n"
                )
                File(dir, "package.json").writeText(
                    """
                    {
                      "name": "$pkgName",
                      "private": true,
                      "version": "0.1.0",
                      "type": "module",
                      "scripts": { "dev": "vite --host 0.0.0.0", "build": "vite build" },
                      "dependencies": { "react": "^18.3.1", "react-dom": "^18.3.1" },
                      "devDependencies": {
                        "@vitejs/plugin-react": "^4.7.0",
                        "autoprefixer": "^10.4.20",
                        "postcss": "^8.4.49",
                        "tailwindcss": "^3.4.17",
                        "vite": "^6.4.6"
                      },
                      "overrides": {
                        "esbuild": "npm:esbuild-wasm@^0.25.12",
                        "rollup": "npm:@rollup/wasm-node@^4.71.1"
                      }
                    }
                    """.trimIndent() + "\n"
                )
                File(dir, "vite.config.js").writeText("import { defineConfig } from 'vite';\nimport react from '@vitejs/plugin-react';\nexport default defineConfig({ plugins: [react()] });\n")
                File(dir, "tailwind.config.js").writeText("export default { content: ['./index.html', './src/**/*.{js,jsx,ts,tsx}'], theme: { extend: {} }, plugins: [] };\n")
                File(dir, "postcss.config.js").writeText("export default { plugins: { tailwindcss: {}, autoprefixer: {} } };\n")
                File(dir, "index.html").writeText("<!doctype html><html><body><div id=\"root\"></div><script type=\"module\" src=\"/src/main.jsx\"></script></body></html>\n")
                File(dir, "src").mkdirs()
                File(dir, "src/index.css").writeText("@tailwind base;\n@tailwind components;\n@tailwind utilities;\n")
                File(dir, "src/main.jsx").writeText("import React from 'react';\nimport { createRoot } from 'react-dom/client';\nimport './index.css';\nimport App from './App.jsx';\ncreateRoot(document.getElementById('root')).render(<App />);\n")
                File(dir, "src/App.jsx").writeText("import React from 'react';\nexport default function App() {\n  return <main className=\"min-h-screen bg-slate-950 text-slate-100 p-8\"><h1 className=\"text-3xl font-bold\">$displayName</h1></main>;\n}\n")
            }
            ProjectTemplate.VUE_VITE -> {
                File(dir, "README.md").writeText(
                    "# $displayName\n\nVue 3 + Vite 6 WASM (PRoot/arm64 safe).\nEjecuta `npm install && npm run dev`.\n"
                )
                File(dir, "package.json").writeText(
                    """
                    {
                      "name": "$pkgName",
                      "private": true,
                      "version": "0.1.0",
                      "type": "module",
                      "scripts": { "dev": "vite --host 0.0.0.0", "build": "vite build" },
                      "dependencies": { "vue": "^3.5.13" },
                      "devDependencies": { "@vitejs/plugin-vue": "^5.2.3", "vite": "^6.4.6" },
                      "overrides": {
                        "esbuild": "npm:esbuild-wasm@^0.25.12",
                        "rollup": "npm:@rollup/wasm-node@^4.71.1"
                      }
                    }
                    """.trimIndent() + "\n"
                )
                File(dir, "vite.config.js").writeText("import { defineConfig } from 'vite';\nimport vue from '@vitejs/plugin-vue';\nexport default defineConfig({ plugins: [vue()] });\n")
                File(dir, "index.html").writeText("<!doctype html><html><body><div id=\"app\"></div><script type=\"module\" src=\"/src/main.js\"></script></body></html>\n")
                File(dir, "src").mkdirs()
                File(dir, "src/main.js").writeText("import { createApp } from 'vue';\nimport App from './App.vue';\ncreateApp(App).mount('#app');\n")
                File(dir, "src/App.vue").writeText("<template><main><h1>$displayName</h1></main></template>\n")
            }
            ProjectTemplate.SVELTE_VITE -> {
                File(dir, "README.md").writeText(
                    "# $displayName\n\nSvelte + Vite 6 WASM (PRoot/arm64 safe).\nEjecuta `npm install && npm run dev`.\n"
                )
                File(dir, "package.json").writeText(
                    """
                    {
                      "name": "$pkgName",
                      "private": true,
                      "version": "0.1.0",
                      "type": "module",
                      "scripts": { "dev": "vite --host 0.0.0.0", "build": "vite build" },
                      "devDependencies": { "@sveltejs/vite-plugin-svelte": "^5.0.3", "svelte": "^5.19.0", "vite": "^6.4.6" },
                      "overrides": {
                        "esbuild": "npm:esbuild-wasm@^0.25.12",
                        "rollup": "npm:@rollup/wasm-node@^4.71.1"
                      }
                    }
                    """.trimIndent() + "\n"
                )
                File(dir, "vite.config.js").writeText("import { defineConfig } from 'vite';\nimport { svelte } from '@sveltejs/vite-plugin-svelte';\nexport default defineConfig({ plugins: [svelte()] });\n")
                File(dir, "index.html").writeText("<!doctype html><html><body><div id=\"app\"></div><script type=\"module\" src=\"/src/main.js\"></script></body></html>\n")
                File(dir, "src").mkdirs()
                File(dir, "src/main.js").writeText("import { mount } from 'svelte';\nimport App from './App.svelte';\nmount(App, { target: document.getElementById('app') });\n")
                File(dir, "src/App.svelte").writeText("<main><h1>$displayName</h1></main>\n")
            }
            ProjectTemplate.PYTHON -> {
                File(dir, "README.md").writeText("# $displayName\n\nEjecuta `python3 main.py`.\n")
                File(dir, "requirements.txt").writeText("# Añade dependencias aquí\n")
                File(dir, "main.py").writeText(
                    """
                    def main() -> None:
                        print("Hola desde $displayName")


                    if __name__ == "__main__":
                        main()
                    """.trimIndent() + "\n"
                )
            }
            ProjectTemplate.FASTAPI -> {
                File(dir, "README.md").writeText("# $displayName\n\nEjecuta `pip install -r requirements.txt && uvicorn main:app --reload --host 0.0.0.0`.\n")
                File(dir, "requirements.txt").writeText("fastapi>=0.115.0\nuvicorn>=0.30.0\n")
                File(dir, "main.py").writeText(
                    """
                    from fastapi import FastAPI

                    app = FastAPI(title="$displayName")


                    @app.get("/health")
                    def health() -> dict[str, str]:
                        return {"status": "ok", "app": "$pkgName"}
                    """.trimIndent() + "\n"
                )
            }
        }
    }

    data class ViteRepairResult(
        val updated: Boolean,
        val summary: String,
        val actions: List<String>
    )

    /**
     * Parchea un proyecto Vite existente para evitar SIGBUS/SIGILL en PRoot/Android arm64:
     * fija Vite ^6.4.6, @vitejs/plugin-react ^4.7.0 (si aplica), overrides WASM para esbuild/rollup
     * y limpia cachés/binarios nativos en node_modules/.vite.
     */
    fun repairViteProjectForProot(projectDir: File): ViteRepairResult {
        val pkgFile = File(projectDir, "package.json")
        if (!pkgFile.exists()) {
            return ViteRepairResult(false, "No se encontró package.json en ${projectDir.name}", emptyList())
        }
        val pkg = runCatching { org.json.JSONObject(pkgFile.readText()) }.getOrElse {
            return ViteRepairResult(false, "package.json inválido: ${it.message}", emptyList())
        }
        val actions = mutableListOf<String>()
        val deps = pkg.optJSONObject("dependencies")
        val devDeps = pkg.optJSONObject("devDependencies")
        val hasVite = (devDeps?.has("vite") == true) || (deps?.has("vite") == true)
        if (!hasVite) {
            return ViteRepairResult(false, "Este proyecto no declara 'vite' en package.json", emptyList())
        }

        if (devDeps != null && devDeps.has("vite") && devDeps.optString("vite") != "^6.4.6") {
            devDeps.put("vite", "^6.4.6")
            actions.add("vite -> ^6.4.6")
        }
        if (deps != null && deps.has("vite") && deps.optString("vite") != "^6.4.6") {
            deps.put("vite", "^6.4.6")
            actions.add("dependencies.vite -> ^6.4.6")
        }
        if (devDeps != null && devDeps.has("@vitejs/plugin-react")) {
            val cur = devDeps.optString("@vitejs/plugin-react")
            if (!cur.startsWith("^4.") && !cur.startsWith("4.")) {
                devDeps.put("@vitejs/plugin-react", "^4.7.0")
                actions.add("@vitejs/plugin-react -> ^4.7.0")
            }
        }
        val overrides = pkg.optJSONObject("overrides") ?: org.json.JSONObject().also { pkg.put("overrides", it) }
        val desiredEsbuild = "npm:esbuild-wasm@^0.25.12"
        val desiredRollup = "npm:@rollup/wasm-node@^4.71.1"
        if (overrides.optString("esbuild") != desiredEsbuild) {
            overrides.put("esbuild", desiredEsbuild)
            actions.add("overrides.esbuild -> esbuild-wasm@^0.25.12")
        }
        if (overrides.optString("rollup") != desiredRollup) {
            overrides.put("rollup", desiredRollup)
            actions.add("overrides.rollup -> @rollup/wasm-node@^4.71.1")
        }
        pkgFile.writeText(pkg.toString(2) + "\n")

        val cacheVite = File(projectDir, "node_modules/.vite")
        if (cacheVite.exists()) {
            cacheVite.deleteRecursively()
            actions.add("eliminado node_modules/.vite")
        }
        val summary = if (actions.isEmpty()) {
            "El proyecto ya tenía overrides WASM seguros para PRoot."
        } else {
            "Reparado (${actions.joinToString(", ")}). Ejecuta: rm -rf node_modules package-lock.json && npm install"
        }
        return ViteRepairResult(updated = actions.isNotEmpty(), summary = summary, actions = actions)
    }

    data class ViteHealthReport(
        val usesVite: Boolean,
        val isSafeForProot: Boolean,
        val issues: List<String>
    )

    fun detectUnsafeViteConfig(projectDir: File): ViteHealthReport {
        val pkgFile = File(projectDir, "package.json")
        if (!pkgFile.exists()) return ViteHealthReport(usesVite = false, isSafeForProot = true, issues = emptyList())
        val pkg = runCatching { org.json.JSONObject(pkgFile.readText()) }.getOrNull()
            ?: return ViteHealthReport(usesVite = false, isSafeForProot = true, issues = emptyList())
        val deps = pkg.optJSONObject("dependencies")
        val devDeps = pkg.optJSONObject("devDependencies")
        val viteVer = devDeps?.optString("vite")?.ifBlank { null } ?: deps?.optString("vite")?.ifBlank { null }
        val hasRolldown = (devDeps?.has("rolldown") == true) || (deps?.has("rolldown") == true)
        if (viteVer == null && !hasRolldown) {
            return ViteHealthReport(usesVite = false, isSafeForProot = true, issues = emptyList())
        }
        val issues = mutableListOf<String>()
        if (hasRolldown) issues.add("usa rolldown nativo")
        if (viteVer != null) {
            val major = Regex("(\\d+)").find(viteVer)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (major != null && major >= 7) {
                issues.add("vite $viteVer (usa Vite 6 WASM en PRoot)")
            }
        }
        val reactPluginVer = devDeps?.optString("@vitejs/plugin-react")?.ifBlank { null }
        if (reactPluginVer != null) {
            val major = Regex("(\\d+)").find(reactPluginVer)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (major != null && major >= 5) {
                issues.add("@vitejs/plugin-react $reactPluginVer (requiere ^4.7.0)")
            }
        }
        val overrides = pkg.optJSONObject("overrides")
        if (overrides?.optString("esbuild")?.contains("esbuild-wasm") != true) {
            issues.add("falta override esbuild-wasm")
        }
        if (overrides?.optString("rollup")?.contains("@rollup/wasm-node") != true) {
            issues.add("falta override @rollup/wasm-node")
        }
        return ViteHealthReport(
            usesVite = true,
            isSafeForProot = issues.isEmpty(),
            issues = issues
        )
    }
}
