package com.example.proot

/**
 * JNI bridge for prebuilt libopencode_pty.so binaries (arm64-v8a / x86_64).
 *
 * IMPORTANT: This object MUST remain in package `com.example.proot` and be kept
 * unobfuscated in `proguard-rules.pro` because the compiled `.so` libraries and
 * `app/src/main/cpp/opencode_pty.c` export `Java_com_example_proot_NativePtyBridge_*`.
 * The app's Android applicationId and namespace remain `dev.jin.coder`.
 */
object NativePtyBridge {
    val isLoaded: Boolean = runCatching {
        System.loadLibrary("opencode_pty")
        true
    }.getOrDefault(false)

    external fun createSubprocess(
        cmd: String,
        args: Array<String>,
        envVars: Array<String>,
        workDir: String,
        rows: Int,
        cols: Int
    ): IntArray?

    external fun readFromPty(fd: Int, buffer: ByteArray): Int

    external fun writeToPty(fd: Int, data: ByteArray, length: Int): Int

    external fun resizePty(fd: Int, rows: Int, cols: Int)

    external fun waitForProcess(pid: Int): Int

    external fun killProcess(pid: Int, signalNum: Int)

    external fun closeFd(fd: Int)
}
