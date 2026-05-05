package com.saintorphan.switchboard

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import java.util.concurrent.ConcurrentHashMap

/**
 * Singleton that owns persistent SSH sessions running long-lived commands
 * (typically `tail -f some-log.log`) per service. Each stream maintains a
 * bounded in-memory buffer. UI subscribes for live updates.
 *
 * Streams survive Activity recreation but die when the process dies.
 */
object LogStreamManager {
    data class StreamConfig(
        val serviceId: String,
        val displayName: String,
        val command: String,
        val host: String,
        val sshUser: String,
        val sshPort: Int,
        val os: HostOS,
        val authMode: AuthMode,
        val privateKey: String,
        val passphrase: String
    )

    private const val MAX_BUFFER_CHARS = 200_000  // ~200KB of log per stream

    private class Active(val cfg: StreamConfig) {
        @Volatile var alive: Boolean = true
        val buffer = StringBuilder()
        val listeners = mutableListOf<(String) -> Unit>()
        var session: Session? = null
        var channel: ChannelExec? = null
        var thread: Thread? = null

        fun appendChunk(chunk: String) {
            synchronized(buffer) {
                buffer.append(chunk)
                if (buffer.length > MAX_BUFFER_CHARS) {
                    val drop = buffer.length - MAX_BUFFER_CHARS
                    buffer.delete(0, drop)
                }
            }
            val snapshot = synchronized(buffer) { buffer.toString() }
            synchronized(listeners) {
                listeners.toList()
            }.forEach {
                try { it(snapshot) } catch (_: Exception) {}
            }
        }
    }

    private val streams = ConcurrentHashMap<String, Active>()

    /** Start a stream if not already running. Returns true if it started, false if already active. */
    fun start(cfg: StreamConfig): Boolean {
        if (streams.containsKey(cfg.serviceId)) return false
        val a = Active(cfg)
        streams[cfg.serviceId] = a
        a.thread = Thread { runStream(a) }.apply { isDaemon = true; start() }
        return true
    }

    fun stop(serviceId: String) {
        val a = streams.remove(serviceId) ?: return
        a.alive = false
        try { a.channel?.disconnect() } catch (_: Exception) {}
        try { a.session?.disconnect() } catch (_: Exception) {}
    }

    fun isActive(serviceId: String): Boolean = streams.containsKey(serviceId)

    fun activeStreams(): List<StreamConfig> = streams.values.map { it.cfg }

    fun snapshot(serviceId: String): String {
        val a = streams[serviceId] ?: return ""
        return synchronized(a.buffer) { a.buffer.toString() }
    }

    /** Subscribe to live updates. Returns an unsubscribe function. */
    fun subscribe(serviceId: String, listener: (String) -> Unit): () -> Unit {
        val a = streams[serviceId] ?: return {}
        synchronized(a.listeners) { a.listeners.add(listener) }
        return {
            synchronized(a.listeners) { a.listeners.remove(listener) }
        }
    }

    private fun runStream(a: Active) {
        val cfg = a.cfg
        val jsch = JSch()
        try {
            if (cfg.authMode == AuthMode.KEY) {
                if (cfg.privateKey.isBlank()) {
                    a.appendChunk("ERROR: KEY auth mode but no private key configured.\n")
                    return
                }
                val keyBytes = cfg.privateKey.trim().toByteArray()
                val passBytes = if (cfg.passphrase.isEmpty()) null else cfg.passphrase.toByteArray()
                jsch.addIdentity("switchboard-key", keyBytes, null, passBytes)
            }
            val session = jsch.getSession(cfg.sshUser, cfg.host, cfg.sshPort).also { a.session = it }
            session.setConfig("StrictHostKeyChecking", "no")
            session.setConfig(
                "PreferredAuthentications",
                if (cfg.authMode == AuthMode.KEY) "publickey" else "none"
            )
            session.connect(15_000)

            val channel = session.openChannel("exec") as ChannelExec
            a.channel = channel
            channel.setCommand(wrapForOs(cfg.os, cfg.command))
            channel.inputStream = null
            val out = channel.inputStream
            val err = channel.errStream
            channel.connect()

            val buf = ByteArray(4096)
            while (a.alive) {
                while (out.available() > 0) {
                    val n = out.read(buf, 0, buf.size)
                    if (n < 0) break
                    a.appendChunk(String(buf, 0, n))
                }
                while (err.available() > 0) {
                    val n = err.read(buf, 0, buf.size)
                    if (n < 0) break
                    a.appendChunk(String(buf, 0, n))
                }
                if (channel.isClosed) {
                    if (out.available() > 0 || err.available() > 0) continue
                    a.appendChunk("\n[stream ended; exit ${channel.exitStatus}]\n")
                    break
                }
                Thread.sleep(80)
            }
        } catch (e: Exception) {
            a.appendChunk("\n[stream error: ${e.message}]\n")
        } finally {
            try { a.channel?.disconnect() } catch (_: Exception) {}
            try { a.session?.disconnect() } catch (_: Exception) {}
            streams.remove(cfg.serviceId, a)
        }
    }

    private fun wrapForOs(os: HostOS, cmd: String): String = when (os) {
        HostOS.LINUX, HostOS.MACOS -> "bash -lc " + shellQuote(cmd)
        HostOS.WINDOWS -> cmd
    }

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}
