package dev.jin.coder.proot

enum class ToolchainItemId(val id: String) {
    BASE("base"),
    GIT("git"),
    NODE_LTS("node_lts"),
    PYTHON("python"),
    BUILD_ESSENTIAL("build_essential"),
    GO("go"),
    RUST("rust"),
    PHP("php"),
    RUST_CLI("rust_cli"),
    JS_PKG("js_pkg")
}

data class ToolchainToolSpec(
    val id: ToolchainItemId,
    val title: String,
    val subtitle: String,
    val sizeHint: String,
    val defaultSelected: Boolean,
    val aptPackages: List<String> = emptyList(),
    val isNodeLts: Boolean = false
)

data class ToolchainInstallState(
    val isRunning: Boolean = false,
    val isInspecting: Boolean = false,
    val currentStepLabel: String = "",
    val completedSteps: Int = 0,
    val totalSteps: Int = 0,
    val progress: Float = 0f,
    val logLines: List<String> = emptyList(),
    val installedVersions: Map<ToolchainItemId, String> = emptyMap(),
    val failedTools: Set<ToolchainItemId> = emptySet(),
    val stepStatuses: Map<ToolchainItemId, String> = emptyMap(),
    val summaryMessage: String? = null,
    val isError: Boolean = false
)

object ToolchainCatalog {
    val items: List<ToolchainToolSpec> = listOf(
        ToolchainToolSpec(
            id = ToolchainItemId.BASE,
            title = "Utilidades base",
            subtitle = "ca-certificates, curl, wget, tar, zip, unzip, jq, ripgrep, sqlite3, ssh",
            sizeHint = "~25 MB",
            defaultSelected = true,
            aptPackages = listOf(
                "ca-certificates",
                "curl",
                "wget",
                "tar",
                "gzip",
                "unzip",
                "zip",
                "jq",
                "ripgrep",
                "sqlite3",
                "openssh-client"
            )
        ),
        ToolchainToolSpec(
            id = ToolchainItemId.GIT,
            title = "Git",
            subtitle = "Control de versiones, ramas, panel Git, worktrees y checkpoints",
            sizeHint = "~15 MB",
            defaultSelected = true,
            aptPackages = listOf("git")
        ),
        ToolchainToolSpec(
            id = ToolchainItemId.NODE_LTS,
            title = "Node.js LTS (última versión)",
            subtitle = "Binario oficial desde nodejs.org con SHA-256 (node, npm, npx, corepack)",
            sizeHint = "~63 MB",
            defaultSelected = true,
            isNodeLts = true
        ),
        ToolchainToolSpec(
            id = ToolchainItemId.PYTHON,
            title = "Python 3 + pip + venv",
            subtitle = "Entornos virtuales y ejecución para plantillas Python y FastAPI",
            sizeHint = "~55 MB",
            defaultSelected = true,
            aptPackages = listOf("python3", "python3-pip", "python3-venv")
        ),
        ToolchainToolSpec(
            id = ToolchainItemId.BUILD_ESSENTIAL,
            title = "C/C++ (build-essential)",
            subtitle = "gcc, g++, make y pkg-config para módulos nativos de npm y pip",
            sizeHint = "~130 MB",
            defaultSelected = true,
            aptPackages = listOf("build-essential", "pkg-config")
        ),
        ToolchainToolSpec(
            id = ToolchainItemId.GO,
            title = "Go (golang)",
            subtitle = "Compilador Go y gestión de módulos para servicios y CLIs",
            sizeHint = "~200 MB",
            defaultSelected = false,
            aptPackages = listOf("golang")
        ),
        ToolchainToolSpec(
            id = ToolchainItemId.RUST,
            title = "Rust (rustc + cargo)",
            subtitle = "Compilador Rust y Cargo desde los repositorios de Debian",
            sizeHint = "~260 MB",
            defaultSelected = false,
            aptPackages = listOf("rustc", "cargo")
        ),
        ToolchainToolSpec(
            id = ToolchainItemId.PHP,
            title = "PHP CLI + Composer",
            subtitle = "Runtime PHP por línea de comandos y gestor de paquetes Composer",
            sizeHint = "~45 MB",
            defaultSelected = false,
            aptPackages = listOf("php-cli", "composer")
        ),
        ToolchainToolSpec(
            id = ToolchainItemId.RUST_CLI,
            title = "Rust CLI (fd, uv, ruff)",
            subtitle = "Herramientas rápidas en Rust sin instalar rustc: búsqueda fd, Python uv y linter ruff",
            sizeHint = "~22 MB",
            defaultSelected = false,
            aptPackages = listOf("fd-find")
        ),
        ToolchainToolSpec(
            id = ToolchainItemId.JS_PKG,
            title = "Gestores JS (pnpm / corepack / bun)",
            subtitle = "Activa corepack + pnpm y opcionalmente instala bun (arm64/x64) para proyectos rápidos",
            sizeHint = "~45 MB",
            defaultSelected = false
        )
    )

    val defaultSelectedIds: Set<ToolchainItemId> =
        items.filter { it.defaultSelected }.map { it.id }.toSet()

    val allIds: Set<ToolchainItemId> =
        items.map { it.id }.toSet()

    fun byId(id: ToolchainItemId): ToolchainToolSpec =
        items.first { it.id == id }

    /**
     * Parses `https://nodejs.org/dist/index.tab` (TSV with columns:
     * version, date, files, npm, v8, uv, zlib, openssl, modules, lts, security)
     * and returns the newest stable LTS release tag (e.g. "v26.15.1").
     */
    fun parseLatestNodeLtsVersionFromIndexTab(indexTab: String): String? {
        val semverRegex = Regex("""^v\d+\.\d+\.\d+$""")
        for (rawLine in indexTab.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("version\t")) continue
            val cols = line.split('\t')
            if (cols.size >= 10) {
                val version = cols[0].trim()
                val lts = cols[9].trim()
                if (lts.isNotEmpty() && lts != "-" && semverRegex.matches(version)) {
                    return version
                }
            }
        }
        return null
    }

    /**
     * Single fast command that detects installed versions of all supported toolchain items.
     */
    fun buildProbeCommand(): String {
        return """
            export PATH="/usr/local/bin:${'$'}PATH"
            if command -v curl >/dev/null 2>&1 && command -v jq >/dev/null 2>&1 && command -v rg >/dev/null 2>&1 && command -v sqlite3 >/dev/null 2>&1 && command -v unzip >/dev/null 2>&1 && command -v zip >/dev/null 2>&1 && command -v ssh >/dev/null 2>&1; then
              echo "TC:base=OK"
            fi
            if command -v git >/dev/null 2>&1; then
              echo "TC:git=${'$'}(git --version 2>/dev/null | awk '{print ${'$'}3}' | head -n1)"
            fi
            if command -v node >/dev/null 2>&1; then
              echo "TC:node_lts=${'$'}(node -v 2>/dev/null | head -n1)"
            fi
            if command -v python3 >/dev/null 2>&1 && python3 -m pip --version >/dev/null 2>&1 && python3 -c "import venv" >/dev/null 2>&1; then
              echo "TC:python=${'$'}(python3 --version 2>/dev/null | awk '{print ${'$'}2}' | head -n1)"
            fi
            if command -v gcc >/dev/null 2>&1 && command -v g++ >/dev/null 2>&1 && command -v make >/dev/null 2>&1; then
              echo "TC:build_essential=${'$'}(gcc -dumpversion 2>/dev/null | head -n1)"
            fi
            if command -v go >/dev/null 2>&1; then
              echo "TC:go=${'$'}(go version 2>/dev/null | awk '{print ${'$'}3}' | head -n1)"
            fi
            if command -v rustc >/dev/null 2>&1 && command -v cargo >/dev/null 2>&1; then
              echo "TC:rust=${'$'}(rustc --version 2>/dev/null | awk '{print ${'$'}2}' | head -n1)"
            fi
            if command -v php >/dev/null 2>&1 && command -v composer >/dev/null 2>&1; then
              echo "TC:php=${'$'}(php -r 'echo PHP_VERSION;' 2>/dev/null | head -n1)"
            fi
            if command -v fd >/dev/null 2>&1 || command -v fdfind >/dev/null 2>&1 || command -v uv >/dev/null 2>&1 || command -v ruff >/dev/null 2>&1; then
              RC=""
              (command -v fd >/dev/null 2>&1 || command -v fdfind >/dev/null 2>&1) && RC="${'$'}RC fd"
              command -v uv >/dev/null 2>&1 && RC="${'$'}RC uv"
              command -v ruff >/dev/null 2>&1 && RC="${'$'}RC ruff"
              echo "TC:rust_cli=${'$'}(echo ${'$'}RC | xargs)"
            fi
            if command -v pnpm >/dev/null 2>&1 || command -v bun >/dev/null 2>&1; then
              JP=""
              command -v pnpm >/dev/null 2>&1 && JP="${'$'}JP pnpm"
              command -v bun >/dev/null 2>&1 && JP="${'$'}JP bun"
              echo "TC:js_pkg=${'$'}(echo ${'$'}JP | xargs)"
            fi
        """.trimIndent()
    }

    fun parseProbeOutput(output: String): Map<ToolchainItemId, String> {
        val result = linkedMapOf<ToolchainItemId, String>()
        val byKey = ToolchainItemId.entries.associateBy { it.id }
        output.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (!line.startsWith("TC:")) return@forEach
            val body = line.removePrefix("TC:")
            val sep = body.indexOf('=')
            if (sep <= 0) return@forEach
            val key = body.substring(0, sep).trim()
            val value = body.substring(sep + 1).trim()
            val itemId = byKey[key] ?: return@forEach
            if (value.isNotEmpty()) {
                result[itemId] = value
            }
        }
        return result
    }

    fun buildAptPrepareCommand(): String {
        return """
            set -e
            mkdir -p /etc/apt/apt.conf.d
            echo 'Acquire::Check-Valid-Until "false";' > /etc/apt/apt.conf.d/99no-check-valid-until
            echo "[toolchain] Actualizando índices de paquetes (apt-get update)..."
            apt-get -o Dpkg::Use-Pty=0 -o Acquire::Check-Valid-Until=false update
        """.trimIndent()
    }

    fun buildInstallScriptForItem(id: ToolchainItemId): String {
        val spec = byId(id)
        if (id == ToolchainItemId.JS_PKG) {
            return """
                set -e
                export PATH="/usr/local/bin:/root/.bun/bin:${'$'}PATH"
                if command -v corepack >/dev/null 2>&1; then
                  echo "[js-pkg] Activando corepack y pnpm..."
                  corepack enable || true
                  corepack prepare pnpm@latest --activate || true
                elif command -v npm >/dev/null 2>&1; then
                  echo "[js-pkg] Instalando pnpm vía npm..."
                  npm install -g pnpm || true
                fi
                if ! command -v bun >/dev/null 2>&1; then
                  echo "[js-pkg] Instalando bun..."
                  curl -fsSL https://bun.sh/install | bash || true
                  [ -x /root/.bun/bin/bun ] && ln -sf /root/.bun/bin/bun /usr/local/bin/bun || true
                fi
                echo "[js-pkg] Listo: pnpm=${'$'}(pnpm -v 2>/dev/null || echo no), bun=${'$'}(bun -v 2>/dev/null || echo no)"
            """.trimIndent()
        }
        if (id == ToolchainItemId.RUST_CLI) {
            return """
                set -e
                export DEBIAN_FRONTEND=noninteractive
                export PATH="/usr/local/bin:/root/.local/bin:${'$'}PATH"
                echo "[rust-cli] Instalando fd-find desde Debian apt..."
                apt-get -o Dpkg::Use-Pty=0 -o Acquire::Check-Valid-Until=false install -y --no-install-recommends fd-find curl python3-pip
                if command -v fdfind >/dev/null 2>&1 && [ ! -e /usr/local/bin/fd ]; then
                  ln -sf "${'$'}(command -v fdfind)" /usr/local/bin/fd
                fi
                echo "[rust-cli] Instalando uv (gestor Python ultra rápido en Rust)..."
                if ! command -v uv >/dev/null 2>&1; then
                  curl -LsSf https://astral.sh/uv/install.sh | sh || python3 -m pip install --break-system-packages -U uv || true
                  [ -x /root/.local/bin/uv ] && ln -sf /root/.local/bin/uv /usr/local/bin/uv || true
                fi
                echo "[rust-cli] Instalando ruff (linter/formatter Python en Rust)..."
                if ! command -v ruff >/dev/null 2>&1; then
                  python3 -m pip install --break-system-packages -U ruff || true
                fi
                echo "[rust-cli] Listo: fd=${'$'}(command -v fd || command -v fdfind || echo no), uv=${'$'}(uv --version 2>/dev/null || echo no), ruff=${'$'}(ruff --version 2>/dev/null || echo no)"
            """.trimIndent()
        }
        if (!spec.isNodeLts) {
            val pkgs = spec.aptPackages.joinToString(" ")
            return """
                set -e
                export DEBIAN_FRONTEND=noninteractive
                echo "[toolchain] Instalando ${spec.title} ($pkgs)..."
                apt-get -o Dpkg::Use-Pty=0 -o Acquire::Check-Valid-Until=false install -y --no-install-recommends $pkgs
                echo "[toolchain] ${spec.title} instalado correctamente."
            """.trimIndent()
        }

        return """
            set -euo pipefail
            export DEBIAN_FRONTEND=noninteractive
            export PATH="/usr/local/bin:${'$'}PATH"

            if ! command -v curl >/dev/null 2>&1 || ! command -v tar >/dev/null 2>&1 || ! command -v gzip >/dev/null 2>&1 || ! command -v sha256sum >/dev/null 2>&1; then
              echo "[node-lts] Instalando dependencias previas (ca-certificates, curl, tar, gzip, coreutils)..."
              apt-get -o Dpkg::Use-Pty=0 -o Acquire::Check-Valid-Until=false install -y --no-install-recommends ca-certificates curl tar gzip coreutils
            fi

            MACHINE="${'$'}(uname -m)"
            case "${'$'}MACHINE" in
              aarch64|arm64) NODE_ARCH="arm64" ;;
              x86_64|amd64) NODE_ARCH="x64" ;;
              armv7l|armv7) NODE_ARCH="armv7l" ;;
              *)
                echo "[node-lts] Arquitectura no soportada para binario oficial: ${'$'}MACHINE" >&2
                exit 1
                ;;
            esac

            WORK_DIR="${'$'}(mktemp -d /tmp/jincoder-node-lts.XXXXXX)"
            trap 'rm -rf "${'$'}WORK_DIR"' EXIT

            echo "[node-lts] Consultando la última versión LTS en nodejs.org..."
            curl -fsSL --retry 2 --connect-timeout 20 https://nodejs.org/dist/index.tab -o "${'$'}WORK_DIR/index.tab"
            NODE_LINE="${'$'}(awk -F'\t' 'NR>1 && ${'$'}10!="-" && ${'$'}1 ~ /^v[0-9]+\.[0-9]+\.[0-9]+$/ {print ${'$'}1 "\t" ${'$'}10; exit}' "${'$'}WORK_DIR/index.tab")"
            NODE_VER="${'$'}(awk -F'\t' '{print ${'$'}1}' <<< "${'$'}NODE_LINE")"
            NODE_CODENAME="${'$'}(awk -F'\t' '{print ${'$'}2}' <<< "${'$'}NODE_LINE")"

            if [ -z "${'$'}NODE_VER" ]; then
              echo "[node-lts] No se pudo determinar la última versión LTS de nodejs.org." >&2
              exit 1
            fi

            if command -v node >/dev/null 2>&1 && [ "${'$'}(node -v 2>/dev/null || true)" = "${'$'}NODE_VER" ]; then
              echo "[node-lts] Ya tienes instalada la última LTS: ${'$'}NODE_VER (${'$'}NODE_CODENAME)."
              echo "[node-lts] npm ${'$'}(npm -v 2>/dev/null || echo 'no disponible')"
              exit 0
            fi

            TARBALL="node-${'$'}NODE_VER-linux-${'$'}NODE_ARCH.tar.gz"

            echo "[node-lts] Descargando Node.js ${'$'}NODE_VER (${'$'}NODE_CODENAME) para linux-${'$'}NODE_ARCH..."
            curl -fsSL --retry 2 --connect-timeout 20 "https://nodejs.org/dist/${'$'}NODE_VER/${'$'}TARBALL" -o "${'$'}WORK_DIR/${'$'}TARBALL"
            curl -fsSL --retry 2 --connect-timeout 20 "https://nodejs.org/dist/${'$'}NODE_VER/SHASUMS256.txt" -o "${'$'}WORK_DIR/SHASUMS256.txt"

            echo "[node-lts] Verificando checksum SHA-256..."
            HASH_LINE="${'$'}(awk -v f="${'$'}TARBALL" '${'$'}2 == f {print; exit}' "${'$'}WORK_DIR/SHASUMS256.txt")"
            if [ -z "${'$'}HASH_LINE" ]; then
              echo "[node-lts] No se encontró checksum SHA-256 para ${'$'}TARBALL." >&2
              exit 1
            fi
            (cd "${'$'}WORK_DIR" && sha256sum -c - <<< "${'$'}HASH_LINE")

            echo "[node-lts] Extrayendo en /usr/local/lib/node-lts..."
            rm -rf /usr/local/lib/node-lts
            mkdir -p /usr/local/lib/node-lts /usr/local/bin
            tar -xzf "${'$'}WORK_DIR/${'$'}TARBALL" -C /usr/local/lib/node-lts --strip-components=1

            ln -sf /usr/local/lib/node-lts/bin/node /usr/local/bin/node
            ln -sf /usr/local/lib/node-lts/bin/npm /usr/local/bin/npm
            ln -sf /usr/local/lib/node-lts/bin/npx /usr/local/bin/npx
            if [ -x /usr/local/lib/node-lts/bin/corepack ]; then
              ln -sf /usr/local/lib/node-lts/bin/corepack /usr/local/bin/corepack
            fi

            echo "[node-lts] Listo: node ${'$'}(/usr/local/bin/node -v), npm ${'$'}(/usr/local/bin/npm -v)"
        """.trimIndent()
    }

    fun buildDiskUsageCommand(): String {
        return """
            echo "=== Uso de espacio en Debian ==="
            du -sh / /root/workspace /var/cache/apt/archives /root/.npm /root/.cache 2>/dev/null || true
            df -h / 2>/dev/null | tail -n 1 || true
        """.trimIndent()
    }

    fun buildCacheCleanCommand(): String {
        return """
            set -e
            echo "[clean] Limpiando caché de apt..."
            apt-get clean || true
            rm -rf /var/lib/apt/lists/* /tmp/jincoder-node-lts.* || true
            echo "[clean] Limpiando caché de npm/pip..."
            rm -rf /root/.npm/_cacache /root/.cache/pip || true
            echo "[clean] Limpieza completada."
            du -sh /root/workspace /var/cache/apt/archives /root/.npm /root/.cache 2>/dev/null || true
        """.trimIndent()
    }

    data class DoctorCheckItem(
        val key: String,
        val label: String,
        val ok: Boolean,
        val detail: String
    )

    fun buildProotDoctorCommand(): String = """
        export PATH="/usr/local/bin:/root/.local/bin:/root/.bun/bin:${'$'}PATH"
        SHM_OK="NO"; [ -d /dev/shm ] && [ -w /dev/shm ] && SHM_OK="OK"
        echo "DOC:dev_shm=${'$'}SHM_OK|/dev/shm"
        echo "DOC:io_uring=${'$'}{UV_USE_IO_URING:-unset}|UV_USE_IO_URING"
        DISK="${'$'}(df -h / 2>/dev/null | awk 'NR==2{print ${'$'}4}' || echo '?')"
        echo "DOC:disk=OK|libre ${'$'}DISK"
        for tool in node npm pnpm bun python3 uv ruff fd rg git; do
          if command -v "${'$'}tool" >/dev/null 2>&1; then
            VER="${'$'}(${'$'}tool --version 2>/dev/null | head -n1 | cut -c1-40 || echo 'ok')"
            echo "DOC:${'$'}tool=OK|${'$'}VER"
          else
            echo "DOC:${'$'}tool=MISSING|no instalado"
          fi
        done
    """.trimIndent()

    fun parseDoctorOutput(output: String): List<DoctorCheckItem> {
        val labels = mapOf(
            "dev_shm" to "/dev/shm escribible",
            "io_uring" to "UV_USE_IO_URING=0",
            "disk" to "Espacio en disco",
            "node" to "Node.js",
            "npm" to "npm",
            "pnpm" to "pnpm",
            "bun" to "bun",
            "python3" to "Python 3",
            "uv" to "uv (Rust)",
            "ruff" to "ruff (Rust)",
            "fd" to "fd (Rust)",
            "rg" to "ripgrep (Rust)",
            "git" to "Git"
        )
        return output.lineSequence().mapNotNull { raw ->
            val line = raw.trim()
            if (!line.startsWith("DOC:")) return@mapNotNull null
            val body = line.removePrefix("DOC:")
            val eq = body.indexOf('=')
            val bar = body.indexOf('|')
            if (eq <= 0 || bar <= eq) return@mapNotNull null
            val key = body.substring(0, eq).trim()
            val status = body.substring(eq + 1, bar).trim()
            val detail = body.substring(bar + 1).trim()
            val ok = when (key) {
                "io_uring" -> status == "0"
                else -> status == "OK"
            }
            DoctorCheckItem(key = key, label = labels[key] ?: key, ok = ok, detail = if (status == "unset") "sin definir" else detail)
        }.toList()
    }
}
