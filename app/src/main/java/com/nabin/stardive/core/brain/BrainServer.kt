package com.nabin.stardive.core.brain

import android.content.Context
import com.nabin.stardive.core.agentloop.AgentController
import com.nabin.stardive.shared.AgentState
import com.nabin.stardive.shared.DiagnosticsLog
import com.nabin.stardive.shared.SessionLog
import com.nabin.stardive.shared.SettingsStore
import com.nabin.stardive.shared.RateLimiter
import com.nabin.stardive.shared.SecurityChecks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Android equivalent of Freefall's MCP/brain server: a localhost-only
 * HTTP interface so other agents/apps on this phone can send commands
 * through the same safety gate. Off by default; when enabled it binds
 * 127.0.0.1 only and requires a bearer token (Keystore-stored, shown in
 * Settings). It is NOT the MCP protocol — labelled honestly in the UI.
 *
 *   POST /command  {"command":"scroll down"}   Authorization: Bearer <token>
 *   GET  /status
 *   GET  /log      (JSONL session log)
 */
object BrainServer {
    const val PORT = 8791
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var serverSocket: ServerSocket? = null
    private val limiter = RateLimiter(30, 60_000)
    private val authLimiter = RateLimiter(10, 60_000)
    @Volatile var running: Boolean = false
        private set

    fun start(context: Context) {
        if (running) return
        val appContext = context.applicationContext
        job = scope.launch {
            runCatching {
                ServerSocket(PORT, 5, InetAddress.getByName("127.0.0.1")).also { serverSocket = it }.use { server ->
                    running = true
                    DiagnosticsLog.log("Brain server on 127.0.0.1:$PORT (token required)")
                    while (true) {
                        val socket = server.accept()
                        launch { handle(appContext, socket) }
                    }
                }
            }.onFailure {
                running = false
                DiagnosticsLog.log("Brain server stopped: ${it.message}", isError = true)
            }
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        job?.cancel()
        job = null
        running = false
    }

    private fun handle(context: Context, socket: Socket) {
        socket.use { s ->
            s.soTimeout = 5_000
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0).orEmpty()
            val path = parts.getOrNull(1).orEmpty()
            var auth = ""
            var length = 0
            var headerLines = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (++headerLines > 64 || line.length > 8192) return
                if (line.isBlank()) break
                val lower = line.lowercase()
                if (lower.startsWith("authorization:")) auth = line.substringAfter(':').trim()
                if (lower.startsWith("content-length:")) {
                    length = line.substringAfter(':').trim().toIntOrNull() ?: 0
                }
            }
            if (length < 0 || length > 16_384) return
            val body = if (length > 0) {
                val buf = CharArray(length)
                var read = 0
                while (read < length) {
                    val n = reader.read(buf, read, length - read)
                    if (n < 0) break
                    read += n
                }
                String(buf, 0, read)
            } else ""

            val store = SettingsStore(context)
            val expected = "Bearer " + store.brainToken()
            val out = s.getOutputStream()
            fun respond(code: Int, text: String, type: String = "application/json") {
                val bytes = text.toByteArray(Charsets.UTF_8)
                out.write(
                    ("HTTP/1.1 $code\r\nContent-Type: $type\r\nX-Content-Type-Options: nosniff\r\nCache-Control: no-store\r\n" +
                        "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
                        .toByteArray(Charsets.UTF_8)
                )
                out.write(bytes)
                out.flush()
            }
            if (!SecurityChecks.constantTimeEquals(auth, expected)) {
                if (!authLimiter.allow(System.currentTimeMillis())) {
                    respond(429, """{"error":"too many attempts"}""")
                } else respond(401, """{"error":"unauthorized"}""")
                return
            }
            if (!limiter.allow(System.currentTimeMillis())) {
                respond(429, """{"error":"rate limited"}""")
                return
            }
            when {
                method == "GET" && path == "/status" -> {
                    val st = AgentState.state.value
                    respond(200, JSONObject()
                        .put("running", st.running)
                        .put("listening", st.listening)
                        .put("doing", st.doing)
                        .put("status", st.status).toString())
                }
                method == "GET" && path == "/log" ->
                    respond(200, SessionLog.exportJsonl(), "application/x-ndjson")
                method == "POST" && path == "/command" -> {
                    val command = runCatching {
                        JSONObject(body).optString("command")
                    }.getOrDefault("")
                    if (SecurityChecks.validExternalCommand(command) == null) {
                        respond(400, """{"error":"missing command"}""")
                    } else {
                        // Same entry point as voice/typed: login gate,
                        // instant commands, safety gate and mode apply.
                        AgentController.run(context, command)
                        respond(202, JSONObject().put("accepted", command).toString())
                    }
                }
                method == "POST" && path == "/stop" -> {
                    AgentController.stop(context, "Stopped via brain server")
                    respond(200, """{"stopped":true}""")
                }
                else -> respond(404, """{"error":"not found"}""")
            }
        }
    }
}
