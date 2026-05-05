package com.saintorphan.switchboard

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session

/**
 * SSH command runner with two auth modes:
 *   - TAILSCALE: PreferredAuthentications=none, host's tailscaled grants based on tailnet ACL
 *     (host must be `tailscale up --ssh`).
 *   - KEY: PreferredAuthentications=publickey, JSch presents the configured private key.
 */
object SshRunner {
    interface Listener {
        fun onLine(text: String, isErr: Boolean)
        fun onDone(exitCode: Int)
        fun onFatal(message: String)
        fun onAuthUrl(url: String) {}
    }

    private val authUrlRegex = Regex("""https://login\.tailscale\.com/[A-Za-z0-9/_\-]+""")

    fun run(
        host: String, port: Int, user: String, os: HostOS,
        authMode: AuthMode, privateKey: String, passphrase: String,
        command: String, listener: Listener
    ) {
        Thread { execute(host, port, user, os, authMode, privateKey, passphrase, command, listener) }.start()
    }

    private fun execute(
        host: String, port: Int, user: String, os: HostOS,
        authMode: AuthMode, privateKey: String, passphrase: String,
        command: String, l: Listener
    ) {
        if (user.isBlank() || host.isBlank()) {
            l.onFatal("Host and user are required.")
            return
        }
        val jsch = JSch()
        if (authMode == AuthMode.KEY) {
            if (privateKey.isBlank()) {
                l.onFatal("Auth mode is KEY but no private key is configured.")
                return
            }
            try {
                val keyBytes = privateKey.trim().toByteArray()
                val passBytes = if (passphrase.isEmpty()) null else passphrase.toByteArray()
                jsch.addIdentity("switchboard-key", keyBytes, null, passBytes)
            } catch (e: Exception) {
                l.onFatal("Failed to load private key: ${e.message}")
                return
            }
        }

        var session: Session? = null
        var channel: ChannelExec? = null
        try {
            session = jsch.getSession(user, host, port)
            session.setConfig("StrictHostKeyChecking", "no")
            session.setConfig(
                "PreferredAuthentications",
                if (authMode == AuthMode.KEY) "publickey" else "none"
            )
            session.connect(15_000)

            channel = session.openChannel("exec") as ChannelExec
            channel.setCommand(wrapForOs(os, command))
            channel.inputStream = null

            val out = channel.inputStream
            val err = channel.errStream
            channel.connect()

            val outBuf = ByteArray(4096)
            val errBuf = ByteArray(4096)
            val outAcc = StringBuilder()
            val errAcc = StringBuilder()

            while (true) {
                while (out.available() > 0) {
                    val n = out.read(outBuf, 0, outBuf.size)
                    if (n < 0) break
                    outAcc.append(String(outBuf, 0, n))
                    flushLines(outAcc, false, l)
                }
                while (err.available() > 0) {
                    val n = err.read(errBuf, 0, errBuf.size)
                    if (n < 0) break
                    errAcc.append(String(errBuf, 0, n))
                    flushLines(errAcc, true, l)
                }
                if (channel.isClosed) {
                    if (out.available() > 0 || err.available() > 0) continue
                    break
                }
                Thread.sleep(50)
            }
            if (outAcc.isNotEmpty()) l.onLine(outAcc.toString(), false)
            if (errAcc.isNotEmpty()) l.onLine(errAcc.toString(), true)
            l.onDone(channel.exitStatus)
        } catch (e: Exception) {
            val msg = e.message ?: e.toString()
            authUrlRegex.find(msg)?.let { l.onAuthUrl(it.value) }
            l.onFatal(msg)
        } finally {
            try { channel?.disconnect() } catch (_: Exception) {}
            try { session?.disconnect() } catch (_: Exception) {}
        }
    }

    private fun wrapForOs(os: HostOS, cmd: String): String = when (os) {
        HostOS.LINUX, HostOS.MACOS -> "bash -lc " + shellQuote(cmd)
        HostOS.WINDOWS -> cmd
    }

    private fun flushLines(acc: StringBuilder, isErr: Boolean, l: Listener) {
        while (true) {
            val idx = acc.indexOf('\n')
            if (idx < 0) break
            val line = acc.substring(0, idx)
            l.onLine(line, isErr)
            authUrlRegex.find(line)?.let { l.onAuthUrl(it.value) }
            acc.delete(0, idx + 1)
        }
    }

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}
