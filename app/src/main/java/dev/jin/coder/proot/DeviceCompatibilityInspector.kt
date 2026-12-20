package dev.jin.coder.proot

import android.content.Context
import android.os.Build
import android.system.Os
import android.system.OsConstants
import com.example.proot.NativePtyBridge
import java.io.File

data class DeviceCompatibilityReport(
    val androidVersion: String,
    val apiLevel: Int,
    val primaryAbi: String,
    val supportedAbis: List<String>,
    val debianArch: String,
    val pageSizeBytes: Long,
    val is16KbPageSize: Boolean,
    val prootBinaryFile: File?,
    val prootLoaderFile: File?,
    val prootLoader32File: File?,
    val ptyBridgeLoaded: Boolean,
    val nativeLibDir: String,
    val phantomProcessKillerRisk: Boolean,
    val wXorXEnforced: Boolean
) {
    val hasProotBinary: Boolean
        get() = prootBinaryFile != null && prootBinaryFile.exists() && prootBinaryFile.canExecute()

    val executionModeLabel: String
        get() = when {
            hasProotBinary && ptyBridgeLoaded -> "PRoot + PTY Nativo ($primaryAbi)"
            hasProotBinary -> "PRoot Nativo ($primaryAbi)"
            else -> "Host Shell Bridge ($primaryAbi)"
        }
}

object DeviceCompatibilityInspector {

    fun inspect(context: Context): DeviceCompatibilityReport {
        val supportedAbis = Build.SUPPORTED_ABIS.toList()
        val primaryAbi = supportedAbis.firstOrNull() ?: "arm64-v8a"
        val debianArch = mapAbiToDebianArch(primaryAbi)
        val pageSize = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(4096L)
        val nativeDirPath = context.applicationInfo?.nativeLibraryDir ?: context.filesDir.absolutePath
        val nativeDir = File(nativeDirPath)

        val prootCandidates = listOf(
            File(nativeDir, "libproot.so"),
            File("/data/data/com.termux/files/usr/bin/proot")
        )
        val prootFile = prootCandidates.firstOrNull { it.exists() && it.canExecute() }

        val loaderFile = File(nativeDir, "libproot-loader.so").takeIf { it.exists() && it.canExecute() }
        val loader32File = File(nativeDir, "libproot-loader32.so").takeIf { it.exists() && it.canExecute() }

        val api = Build.VERSION.SDK_INT
        return DeviceCompatibilityReport(
            androidVersion = Build.VERSION.RELEASE ?: "14+",
            apiLevel = api,
            primaryAbi = primaryAbi,
            supportedAbis = supportedAbis,
            debianArch = debianArch,
            pageSizeBytes = pageSize,
            is16KbPageSize = pageSize >= 16384L,
            prootBinaryFile = prootFile,
            prootLoaderFile = loaderFile,
            prootLoader32File = loader32File,
            ptyBridgeLoaded = NativePtyBridge.isLoaded,
            nativeLibDir = nativeDir.absolutePath,
            phantomProcessKillerRisk = api >= Build.VERSION_CODES.S_V2,
            wXorXEnforced = api >= Build.VERSION_CODES.Q
        )
    }

    fun mapAbiToDebianArch(abi: String): String = when (abi) {
        "arm64-v8a" -> "arm64"
        "armeabi-v7a" -> "armhf"
        "x86_64" -> "amd64"
        "x86" -> "i386"
        else -> "arm64"
    }
}
