package com.aljin.whatsapp.runtime

object PtyBridge {
    init {
        System.loadLibrary("pty_bridge")
    }

    external fun createSubprocess(
        cmd: String,
        cwd: String,
        argv: Array<String>,
        envp: Array<String>,
        rows: Int,
        cols: Int
    ): IntArray?

    external fun setPtyWindowSize(fd: Int, rows: Int, cols: Int)

    external fun waitFor(pid: Int): Int

    external fun killProcessGroup(pid: Int, sig: Int)

    external fun closeFd(fd: Int)
}
