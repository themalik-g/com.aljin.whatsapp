package com.aljin.whatsapp.runtime

import android.content.Context
import android.system.Os
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

class RuntimeManager(private val context: Context) {

    companion object {
        private const val TAG = "AlJinRuntime"
        private const val BUNDLE_VERSION = "1.0.0-lite-4"
        private const val MAX_LOG_LINES = 400
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val bridgePort: Int = 18765
    val bridgeToken: String = UUID.randomUUID().toString().replace("-", "")
    val imageBridge = LocalImageBridgeServer(bridgeToken)

    private val usrDir = File(context.filesDir, "usr")
    private val binDir = File(usrDir, "bin")
    private val etcDir = File(usrDir, "etc")
    private val tlsDir = File(etcDir, "tls")
    private val homeDir = File(context.filesDir, "home")
    private val tmpDir = File(context.cacheDir, "tmp")
    val botDir = File(context.filesDir, "bot")

    private val nativeLibDir = File(context.applicationInfo.nativeLibraryDir)
    private val nodeBin = File(nativeLibDir, "libnode_bin.so")
    private val bashBin = File(nativeLibDir, "libbash_bin.so")
    private val busyboxBin = File(nativeLibDir, "libbusybox_bin.so")

    private val _botRunning = MutableStateFlow(false)
    val botRunning: StateFlow<Boolean> = _botRunning.asStateFlow()

    private val _botLogs = MutableStateFlow<List<String>>(emptyList())
    val botLogs: StateFlow<List<String>> = _botLogs.asStateFlow()

    private val _shellOutput = MutableStateFlow("Al-Jin Termux-style Shell ready.\nType 'node -v', 'ls', 'cat state/ghost.json', or any command.\n")
    val shellOutput: StateFlow<String> = _shellOutput.asStateFlow()

    private val _shellRunning = MutableStateFlow(false)
    val shellRunning: StateFlow<Boolean> = _shellRunning.asStateFlow()

    @Volatile private var botPid = -1
    @Volatile private var botMasterFd = -1
    @Volatile private var shouldKeepBotAlive = false
    @Volatile private var botLoopJob: kotlinx.coroutines.Job? = null

    @Volatile private var shellPid = -1
    @Volatile private var shellMasterFd = -1
    @Volatile private var shellOutStream: FileOutputStream? = null

    private val ansiRegex = Regex("\u001B\\[[0-9;?]*[A-Za-z]")

    fun prepareEnvironment(): Boolean {
        return try {
            usrDir.mkdirs()
            binDir.mkdirs()
            etcDir.mkdirs()
            tlsDir.mkdirs()
            homeDir.mkdirs()
            tmpDir.mkdirs()
            botDir.mkdirs()

            // Copy CA certs
            val certFile = File(tlsDir, "cert.pem")
            if (!certFile.exists()) {
                context.assets.open("usr/etc/tls/cert.pem").use { input ->
                    FileOutputStream(certFile).use { output -> input.copyTo(output) }
                }
            }

            // Write fallback resolv.conf for c-ares
            val resolv = File(etcDir, "resolv.conf")
            if (!resolv.exists()) {
                resolv.writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
            }

            // Write .bashrc for interactive Termux-like shell
            val bashrc = File(homeDir, ".bashrc")
            bashrc.writeText(
                """
                export PREFIX="${usrDir.absolutePath}"
                export HOME="${homeDir.absolutePath}"
                export TMPDIR="${tmpDir.absolutePath}"
                export PATH="${binDir.absolutePath}:/system/bin:/system/xbin"
                export SSL_CERT_FILE="${certFile.absolutePath}"
                export NODE_EXTRA_CA_CERTS="${certFile.absolutePath}"
                export WRAITH_DATA_DIR="${botDir.absolutePath}"
                export ALJIN_BRIDGE_PORT="$bridgePort"
                export ALJIN_BRIDGE_TOKEN="$bridgeToken"
                export TERM="xterm-256color"
                PS1='aljin@android:\w\$ '
                cd "${botDir.absolutePath}"
                """.trimIndent() + "\n"
            )

            // Symlink binaries into usr/bin
            createSymlink(nodeBin, File(binDir, "node"))
            createSymlink(bashBin, File(binDir, "bash"))
            createSymlink(busyboxBin, File(binDir, "busybox"))
            createSymlink(bashBin, File(binDir, "sh"))
            val applets = listOf(
                "ls", "cat", "grep", "ps", "kill", "tar", "gzip", "gunzip",
                "mkdir", "rm", "cp", "mv", "head", "tail", "chmod", "env",
                "pwd", "which", "whoami", "uname", "clear", "df", "free",
                "sed", "awk", "sleep", "echo", "printf", "touch", "wc", "find"
            )
            for (applet in applets) {
                createSymlink(busyboxBin, File(binDir, applet))
            }

            // Unpack bot_bundle.tgz if version changed
            val versionStamp = File(botDir, ".aljin-bundle-version")
            val currentStamp = if (versionStamp.exists()) versionStamp.readText().trim() else ""
            if (currentStamp != BUNDLE_VERSION || !File(botDir, "start.js").exists()) {
                appendBotLog("[runtime] Unpacking Al-Jin Lite engine ($BUNDLE_VERSION)...")
                val (assetName, isGzipped) = try {
                    context.assets.open("bot_bundle.tgz").close()
                    "bot_bundle.tgz" to true
                } catch (_: Exception) {
                    "bot_bundle.tar" to false
                }
                val tarTmp = File(tmpDir, assetName)
                context.assets.open(assetName).use { input ->
                    FileOutputStream(tarTmp).use { output -> input.copyTo(output) }
                }
                val tarFlags = if (isGzipped) "-xzf" else "-xf"
                val rc = runOneShot(
                    busyboxBin.absolutePath,
                    arrayOf("tar", tarFlags, tarTmp.absolutePath, "-C", botDir.absolutePath),
                    botDir
                )
                tarTmp.delete()
                if (rc != 0) {
                    appendBotLog("[runtime] tar extraction returned $rc")
                    return false
                }
                versionStamp.writeText(BUNDLE_VERSION)
                appendBotLog("[runtime] Engine unpacked cleanly.")
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "prepareEnvironment failed", e)
            appendBotLog("[runtime] Setup error: ${e.message}")
            false
        }
    }

    fun startBotDaemon() {
        if (shouldKeepBotAlive && botLoopJob?.isActive == true) return
        shouldKeepBotAlive = true
        botLoopJob = scope.launch {
            if (!prepareEnvironment()) {
                shouldKeepBotAlive = false
                return@launch
            }
            val imgPort = imageBridge.start()
            var backoffMs = 2000L
            while (shouldKeepBotAlive) {
                val startedAt = System.currentTimeMillis()
                appendBotLog("[runtime] Starting Node.js Al-Jin Lite (bridge=$bridgePort, img=$imgPort)...")
                val res = PtyBridge.createSubprocess(
                    nodeBin.absolutePath,
                    botDir.absolutePath,
                    arrayOf(
                        "node",
                        "--max-old-space-size=160",
                        "--preserve-symlinks",
                        "--preserve-symlinks-main",
                        "start.js",
                        "--session",
                        "main"
                    ),
                    buildEnv(imgPort),
                    32,
                    90
                )
                if (res == null || res.size < 2) {
                    appendBotLog("[runtime] Failed to spawn node PTY")
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(30000L)
                    continue
                }
                botPid = res[0]
                botMasterFd = res[1]
                _botRunning.value = true

                val pfd = android.os.ParcelFileDescriptor.adoptFd(botMasterFd)
                val readerJob = scope.launch {
                    try {
                        FileInputStream(pfd.fileDescriptor).bufferedReader().useLines { lines ->
                            lines.forEach { raw ->
                                val clean = ansiRegex.replace(raw, "").trimEnd()
                                if (clean.isNotEmpty()) appendBotLog(clean)
                            }
                        }
                    } catch (_: Exception) {}
                }

                val code = PtyBridge.waitFor(botPid)
                _botRunning.value = false
                botPid = -1
                readerJob.cancel()
                try { pfd.close() } catch (_: Exception) {}
                botMasterFd = -1

                appendBotLog("[runtime] Bot process exited with code $code")
                if (!shouldKeepBotAlive) break
                val uptime = System.currentTimeMillis() - startedAt
                backoffMs = if (uptime > 30_000L) 2000L else (backoffMs * 2).coerceAtMost(30_000L)
                delay(backoffMs)
            }
        }
    }

    fun stopBotDaemon() {
        shouldKeepBotAlive = false
        val pid = botPid
        if (pid > 0) {
            PtyBridge.killProcessGroup(pid, 15)
        }
        _botRunning.value = false
        imageBridge.stop()
    }

    fun restartBotDaemon() {
        scope.launch {
            val pid = botPid
            if (pid > 0) {
                PtyBridge.killProcessGroup(pid, 15)
            } else {
                startBotDaemon()
            }
        }
    }

    fun startInteractiveShell() {
        if (_shellRunning.value && shellPid > 0) return
        scope.launch {
            prepareEnvironment()
            val imgPort = imageBridge.start()
            val rcFile = File(homeDir, ".bashrc").absolutePath
            val res = PtyBridge.createSubprocess(
                bashBin.absolutePath,
                botDir.absolutePath,
                arrayOf("bash", "--rcfile", rcFile, "-i"),
                buildEnv(imgPort),
                32,
                88
            )
            if (res == null || res.size < 2) {
                appendShellOutput("\n[shell] Failed to start bash PTY\n")
                return@launch
            }
            shellPid = res[0]
            shellMasterFd = res[1]
            _shellRunning.value = true

            val pfd = android.os.ParcelFileDescriptor.adoptFd(shellMasterFd)
            shellOutStream = FileOutputStream(pfd.fileDescriptor)

            val reader = scope.launch {
                val buf = ByteArray(4096)
                val fis = FileInputStream(pfd.fileDescriptor)
                try {
                    while (true) {
                        val n = fis.read(buf)
                        if (n <= 0) break
                        val txt = ansiRegex.replace(String(buf, 0, n, Charsets.UTF_8), "")
                        appendShellOutput(txt)
                    }
                } catch (_: Exception) {}
            }

            val exitCode = PtyBridge.waitFor(shellPid)
            _shellRunning.value = false
            shellOutStream = null
            shellPid = -1
            reader.cancel()
            try { pfd.close() } catch (_: Exception) {}
            shellMasterFd = -1
            appendShellOutput("\n[shell exited ($exitCode)]\n")
        }
    }

    fun sendShellCommand(line: String) {
        scope.launch {
            if (!_shellRunning.value) startInteractiveShell()
            var waited = 0
            while (shellOutStream == null && waited < 2000) {
                delay(50)
                waited += 50
            }
            val out = shellOutStream
            if (out == null) {
                appendShellOutput("\n[write error: shell not ready]\n")
                return@launch
            }
            try {
                out.write((line + "\n").toByteArray(Charsets.UTF_8))
                out.flush()
            } catch (e: Exception) {
                appendShellOutput("\n[write error: ${e.message}]\n")
            }
        }
    }

    fun sendShellRawBytes(bytes: ByteArray) {
        scope.launch {
            try {
                shellOutStream?.write(bytes)
                shellOutStream?.flush()
            } catch (_: Exception) {}
        }
    }

    fun clearShellOutput() {
        _shellOutput.value = ""
    }

    fun clearBotLogs() {
        _botLogs.value = emptyList()
    }

    private fun runOneShot(cmd: String, argv: Array<String>, cwd: File): Int {
        val res = PtyBridge.createSubprocess(cmd, cwd.absolutePath, argv, buildEnv(0), 24, 80) ?: return -1
        val pid = res[0]
        val fd = res[1]
        val code = PtyBridge.waitFor(pid)
        PtyBridge.closeFd(fd)
        return code
    }

    private fun buildEnv(imgPort: Int): Array<String> {
        val certPath = File(tlsDir, "cert.pem").absolutePath
        val env = mutableListOf(
            "PREFIX=${usrDir.absolutePath}",
            "HOME=${homeDir.absolutePath}",
            "TMPDIR=${tmpDir.absolutePath}",
            "PATH=${binDir.absolutePath}:/system/bin:/system/xbin",
            "LD_LIBRARY_PATH=${nativeLibDir.absolutePath}",
            "SSL_CERT_FILE=$certPath",
            "NODE_EXTRA_CA_CERTS=$certPath",
            "TERM=xterm-256color",
            "LANG=C.UTF-8",
            "WRAITH_DATA_DIR=${botDir.absolutePath}",
            "ALJIN_BRIDGE_PORT=$bridgePort",
            "ALJIN_BRIDGE_TOKEN=$bridgeToken",
            "NODE_NO_WARNINGS=1",
            "WA_UA_ANDROID=1"
        )
        if (imgPort > 0) env.add("ALJIN_ANDROID_IMG_PORT=$imgPort")
        return env.toTypedArray()
    }

    private fun createSymlink(target: File, link: File) {
        try {
            if (link.exists()) link.delete()
            Os.symlink(target.absolutePath, link.absolutePath)
        } catch (e: Exception) {
            Log.w(TAG, "symlink ${link.name} -> ${target.name} failed: ${e.message}")
        }
    }

    private fun appendBotLog(line: String) {
        val next = (_botLogs.value + line).takeLast(MAX_LOG_LINES)
        _botLogs.value = next
    }

    private fun appendShellOutput(chunk: String) {
        val combined = _shellOutput.value + chunk
        _shellOutput.value = if (combined.length > 24_000) combined.takeLast(20_000) else combined
    }
}
