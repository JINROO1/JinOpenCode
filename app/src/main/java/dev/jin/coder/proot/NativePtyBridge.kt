package dev.jin.coder.proot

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
