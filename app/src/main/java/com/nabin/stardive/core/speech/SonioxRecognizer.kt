package com.nabin.stardive.core.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.nabin.stardive.shared.DiagnosticsLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * Streaming speech recognition with Soniox's real-time API — the Android
 * port of the original's Core/SonioxSpeech. Microphone audio (16 kHz mono
 * PCM16, like the original's PCM16Converter output) streams over one
 * WebSocket that stays open across utterances; Soniox's endpoint marker
 * (or the 2 s local fallback) splits commands. Pings every 5 s keep the
 * stream inside Soniox's 20 s idle timeout and detect a dead connection;
 * a dropped stream is replaced with backoff and buffered audio is resent,
 * so a session can run through long silences. Only refusals retrying
 * cannot fix (bad key, exhausted balance, invalid settings) are fatal.
 *
 * The key is sent only in the handshake's Authorization header.
 */
class SonioxRecognizer(
    private val apiKey: String,
    private val languageHints: List<String>,
    private val listener: SpeechListener
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val assembler = UtteranceAssembler(SonioxRequest.FALLBACK_DELAY_MS)
    private val lock = Any()

    @Volatile private var stopped = false
    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var socketOpen = false
    private var generation = 0
    private var failedAttempts = 0
    private var pingId = 0
    private var lastPongId = 0
    private var audioRecord: AudioRecord? = null
    private var reconnectJob: Job? = null

    /** Audio captured while no stream is open, resent in order. */
    private val backlog = ArrayDeque<ByteArray>()
    private var backlogBytes = 0

    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // streaming socket
        .build()

    fun start() {
        if (!startMicrophone()) {
            listener.onFatal(
                "Couldn't open the microphone for Soniox. Check the microphone permission."
            )
            return
        }
        connect()
        startFallbackTimer()
    }

    fun stop() {
        stopped = true
        reconnectJob?.cancel()
        stopMicrophone()
        synchronized(lock) {
            webSocket?.let { socket ->
                runCatching { socket.send(SonioxRequest.END_OF_STREAM) }
                runCatching { socket.close(1000, "stop") }
            }
            webSocket = null
            socketOpen = false
            backlog.clear()
            backlogBytes = 0
        }
        scope.cancel()
    }

    // MARK: - Connection

    private fun connect() {
        if (stopped) return
        val gen = synchronized(lock) { ++generation }
        val request = Request.Builder()
            .url(SonioxRequest.URL)
            .header("Authorization", "Bearer $apiKey")
            .build()
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (stopped || gen != generation) return
                synchronized(lock) {
                    this@SonioxRecognizer.webSocket = webSocket
                    socketOpen = true
                    pingId = 0
                    lastPongId = 0
                }
                webSocket.send(
                    SonioxRequest.start(languageHints = languageHints)
                )
                sendPing(webSocket)
                flushBacklog(webSocket)
                if (gen > 1) {
                    synchronized(lock) { assembler.streamRestarted(nowMs()) }
                    listener.onStatus("Listening… speak now")
                }
                startPinger(gen)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (stopped || gen != generation) return
                val message = runCatching { SonioxServerMessage.parse(text) }
                    .getOrElse {
                        DiagnosticsLog.log(
                            "Soniox sent a message this client cannot read",
                            isError = true
                        )
                        return
                    } ?: return
                when (message) {
                    is SonioxServerMessage.Pong -> {
                        failedAttempts = 0
                        message.id?.let { lastPongId = maxOf(lastPongId, it) }
                    }
                    is SonioxServerMessage.ServiceError -> {
                        if (message.isRetryable) {
                            DiagnosticsLog.log(
                                "Soniox stream error ${message.code}: ${message.message}",
                                isError = true
                            )
                            scheduleReconnect(gen)
                        } else {
                            DiagnosticsLog.log(
                                "Soniox refused: ${message.code} ${message.message}",
                                isError = true)
                            fatal(
                                com.nabin.stardive.shared.ProviderFailover
                                    .plainMessage("Soniox", message.code,
                                        message.message) +
                                    " — switched to Android Speech."
                            )
                        }
                    }
                    is SonioxServerMessage.Transcript -> {
                        if (message.finished) return
                        val events = synchronized(lock) {
                            assembler.consume(message.tokens, nowMs())
                        }
                        emit(events)
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (stopped || gen != generation) return
                // A 401/403 handshake refusal will not fix itself.
                val code = response?.code
                if (code != null && code in 400..403) {
                    fatal("Soniox refused the session ($code). Check the Soniox key.")
                } else {
                    scheduleReconnect(gen)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (stopped || gen != generation) return
                scheduleReconnect(gen)
            }
        })
        synchronized(lock) { webSocket = socket }
    }

    private fun scheduleReconnect(gen: Int) {
        if (stopped || gen != generation) return
        synchronized(lock) {
            socketOpen = false
            webSocket = null
        }
        if (reconnectJob?.isActive == true) return
        val waitMs = SpeechBackoff.sonioxReconnectDelayMs(failedAttempts)
        failedAttempts++
        listener.onStatus("Soniox connection lost — reconnecting…")
        DiagnosticsLog.log("Soniox reconnect in ${waitMs}ms (attempt $failedAttempts)")
        reconnectJob = scope.launch {
            if (waitMs > 0) delay(waitMs)
            if (!stopped) connect()
        }
    }

    private fun fatal(message: String) {
        if (stopped) return
        DiagnosticsLog.log(message, isError = true)
        stop()
        listener.onFatal(message)
    }

    private fun sendPing(socket: WebSocket) {
        pingId++
        socket.send(SonioxRequest.ping(pingId))
    }

    private fun startPinger(gen: Int) {
        scope.launch {
            while (isActive && !stopped && gen == generation) {
                delay(PING_INTERVAL_MS)
                if (stopped || gen != generation) break
                val socket = webSocket ?: break
                if (!socketOpen) break
                // A ping still unanswered when the next is due means the
                // connection is lost, as Soniox advises.
                if (pingId > 0 && lastPongId < pingId) {
                    runCatching { socket.cancel() }
                    scheduleReconnect(gen)
                    break
                }
                sendPing(socket)
            }
        }
    }

    private fun startFallbackTimer() {
        scope.launch {
            while (isActive && !stopped) {
                delay(250)
                if (stopped) break
                val utterance = synchronized(lock) { assembler.expireFallback(nowMs()) }
                if (utterance != null) {
                    webSocket?.takeIf { socketOpen }?.send(SonioxRequest.FINALIZE)
                    emit(listOf(utterance))
                }
            }
        }
    }

    private fun emit(events: List<SpeechEvent>) {
        for (event in events) {
            if (stopped) return
            when (event) {
                is SpeechEvent.Partial -> listener.onPartial(event.text)
                is SpeechEvent.Utterance -> listener.onUtterance(event.text)
            }
        }
    }

    // MARK: - Microphone

    @SuppressLint("MissingPermission") // Talk checks RECORD_AUDIO first.
    private fun startMicrophone(): Boolean {
        val minBuffer = AudioRecord.getMinBufferSize(
            SonioxRequest.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) return false
        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SonioxRequest.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, CHUNK_BYTES * 4)
            )
        }.getOrNull() ?: return false
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return false
        }
        audioRecord = record
        record.startRecording()
        scope.launch {
            val buffer = ByteArray(CHUNK_BYTES)
            while (isActive && !stopped) {
                val read = record.read(buffer, 0, buffer.size)
                if (read <= 0) {
                    if (!stopped) delay(50)
                    continue
                }
                val chunk = buffer.copyOf(read)
                listener.onLevel(levelOf(chunk))
                sendAudio(chunk)
            }
        }
        return true
    }

    private fun stopMicrophone() {
        audioRecord?.let { record ->
            runCatching { record.stop() }
            runCatching { record.release() }
        }
        audioRecord = null
        listener.onLevel(0f)
    }

    private fun sendAudio(chunk: ByteArray) {
        val socket = webSocket
        if (socket != null && socketOpen) {
            if (!socket.send(chunk.toByteString())) bufferAudio(chunk)
        } else {
            bufferAudio(chunk)
        }
    }

    private fun bufferAudio(chunk: ByteArray) {
        var overflow = false
        synchronized(lock) {
            backlog.addLast(chunk)
            backlogBytes += chunk.size
            while (backlogBytes > MAX_BACKLOG_BYTES && backlog.isNotEmpty()) {
                backlogBytes -= backlog.removeFirst().size
                overflow = true
            }
        }
        if (overflow && !socketOpen) {
            fatal(
                "Soniox has been unreachable for over ${MAX_BACKLOG_SECONDS} s of " +
                    "audio; speech recognition stopped."
            )
        }
    }

    private fun flushBacklog(socket: WebSocket) {
        val pending = synchronized(lock) {
            val copy = backlog.toList()
            backlog.clear()
            backlogBytes = 0
            copy
        }
        for (chunk in pending) socket.send(chunk.toByteString())
    }

    /** RMS amplitude of PCM16LE audio, scaled for the level bar. */
    private fun levelOf(pcm: ByteArray): Float {
        if (pcm.size < 2) return 0f
        var sumSquares = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val sample = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            val signed = if (sample >= 32768) sample - 65536 else sample
            sumSquares += signed.toDouble() * signed
            samples++
            i += 2
        }
        if (samples == 0) return 0f
        val rms = sqrt(sumSquares / samples) / 32768.0
        return (rms * 4).toFloat().coerceIn(0f, 1f)
    }

    private fun nowMs(): Long = System.currentTimeMillis()

    companion object {
        private const val PING_INTERVAL_MS = 5_000L
        /** 100 ms of 16 kHz mono PCM16 per WebSocket binary frame. */
        private const val CHUNK_BYTES = 3_200
        private const val MAX_BACKLOG_SECONDS = 60
        private const val MAX_BACKLOG_BYTES =
            SonioxRequest.SAMPLE_RATE * 2 * MAX_BACKLOG_SECONDS

        /**
         * Genuinely validates a key (GET /v1/models with the key as a
         * bearer token, no redirects), like the original's KeyProvider.
         * Sends no audio; the key never appears in logs or results.
         */
        suspend fun testConnection(apiKey: String): SonioxKeyCheck.Result =
            withContext(Dispatchers.IO) {
                runCatching {
                    val connection = (URL(SonioxKeyCheck.MODELS_URL)
                        .openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 10_000
                        readTimeout = 10_000
                        instanceFollowRedirects = false
                        setRequestProperty("Authorization", "Bearer $apiKey")
                    }
                    try {
                        val status = connection.responseCode
                        val body = runCatching {
                            (if (status in 200..299) connection.inputStream
                            else connection.errorStream)
                                ?.bufferedReader()?.readText().orEmpty()
                        }.getOrDefault("")
                        SonioxKeyCheck.evaluate(status, body)
                    } finally {
                        connection.disconnect()
                    }
                }.getOrElse { SonioxKeyCheck.offline }
            }
    }
}
