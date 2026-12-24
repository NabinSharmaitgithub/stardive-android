package com.nabin.stardive.core.speech

/**
 * What this client sends to Soniox's real-time API
 * (https://soniox.com/docs/stt/api-reference/websocket-api), mirroring the
 * original's Core/SonioxSpeech/SonioxMessages.swift. The key travels in the
 * Authorization header of the WebSocket handshake, never in a message body.
 */
object SonioxRequest {
    const val URL = "wss://stt-rt.soniox.com/transcribe-websocket"

    /** Soniox Realtime v6, its model for live dictation (original default). */
    const val MODEL = "stt-rt-v6"
    const val SAMPLE_RATE = 16_000

    // Endpoint tuning: the original's low-latency defaults
    // (SonioxEndpointSettings: level 2, sensitivity 0.3, max delay 1.5 s,
    // local fallback endpoint after 2 s of unchanged transcript).
    const val ENDPOINT_LATENCY_ADJUSTMENT_LEVEL = 2
    const val ENDPOINT_SENSITIVITY = 0.3
    const val MAX_ENDPOINT_DELAY_MS = 1500
    const val FALLBACK_DELAY_MS = 2000L

    /** The first message of every stream: raw mono 16-bit LE PCM + endpointing. */
    fun start(
        model: String = MODEL,
        languageHints: List<String>,
        sampleRate: Int = SAMPLE_RATE
    ): String {
        val hints = if (languageHints.isEmpty()) "" else
            ""","language_hints":[${languageHints.joinToString(",") { "\"${escape(it)}\"" }}]"""
        return """{"model":"${escape(model)}","audio_format":"pcm_s16le","sample_rate":$sampleRate,""" +
            """"num_channels":1$hints,"enable_endpoint_detection":true,""" +
            """"max_endpoint_delay_ms":$MAX_ENDPOINT_DELAY_MS,""" +
            """"endpoint_sensitivity":$ENDPOINT_SENSITIVITY,""" +
            """"endpoint_latency_adjustment_level":$ENDPOINT_LATENCY_ADJUSTMENT_LEVEL}"""
    }

    /** Asks for a pong; any message also resets Soniox's 20 s idle timeout. */
    fun ping(id: Int): String = """{"type":"ping","id":$id}"""

    /** Asks Soniox to finalize all audio sent so far; answered with `<fin>`. */
    const val FINALIZE = """{"type":"finalize"}"""

    /** An empty text frame ends the stream; Soniox replies `finished`. */
    const val END_OF_STREAM = ""

    private fun escape(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")
}

/**
 * One recognized piece of text. Soniox sends each final token once and
 * resends every non-final token until it becomes final or is replaced.
 */
data class SonioxToken(val text: String, val isFinal: Boolean) {
    val isMarker: Boolean get() = text == ENDPOINT_MARKER || text == FINALIZE_MARKER

    companion object {
        const val ENDPOINT_MARKER = "<end>"
        const val FINALIZE_MARKER = "<fin>"
    }
}

sealed interface SonioxServerMessage {
    data class Transcript(
        val tokens: List<SonioxToken>,
        val finalAudioMs: Double,
        val totalAudioMs: Double,
        val finished: Boolean
    ) : SonioxServerMessage

    data class Pong(val id: Int?) : SonioxServerMessage

    /**
     * An error Soniox reported; it closes the connection after sending one.
     * 400–403 (bad request/key/balance/permission) will not fix themselves
     * on retry; the rest end this stream but not the next one.
     */
    data class ServiceError(val code: Int, val message: String) : SonioxServerMessage {
        val isRetryable: Boolean get() = code !in 400..403
    }

    companion object {
        /**
         * Reads one text frame from Soniox. Returns null for message types
         * this client does not use; throws when the frame is not JSON.
         */
        fun parse(text: String): SonioxServerMessage? {
            val root = JsonMini.parse(text) as? Map<*, *>
                ?: throw IllegalArgumentException("Not a Soniox message")
            (root["error_code"] as? Number)?.let { code ->
                return ServiceError(
                    code = code.toInt(),
                    message = root["error_message"] as? String ?: ""
                )
            }
            (root["type"] as? String)?.let { type ->
                return if (type == "pong") {
                    Pong((root["id"] as? Number)?.toInt())
                } else null
            }
            val tokens = (root["tokens"] as? List<*>).orEmpty().mapNotNull { raw ->
                val token = raw as? Map<*, *> ?: return@mapNotNull null
                val tokenText = token["text"] as? String ?: return@mapNotNull null
                SonioxToken(tokenText, token["is_final"] as? Boolean ?: false)
            }
            val finalMs = (root["final_audio_proc_ms"] as? Number)?.toDouble() ?: 0.0
            return Transcript(
                tokens = tokens,
                finalAudioMs = finalMs,
                totalAudioMs = (root["total_audio_proc_ms"] as? Number)?.toDouble() ?: finalMs,
                finished = root["finished"] as? Boolean ?: false
            )
        }
    }
}

/**
 * Result of checking a Soniox key against GET https://api.soniox.com/v1/models,
 * mirroring the original's KeyProvider.Check messages.
 */
object SonioxKeyCheck {
    const val MODELS_URL = "https://api.soniox.com/v1/models"

    data class Result(val accepted: Boolean, val message: String)

    fun evaluate(status: Int, body: String): Result = when (status) {
        401, 403 -> Result(false, "Access denied. Check the key and its permissions.")
        429 -> Result(false, "Too many requests. Try again later.")
        200 -> {
            val root = runCatching { JsonMini.parse(body) as? Map<*, *> }.getOrNull()
            if (root?.get("models") is List<*>) {
                Result(true, "Connection successful. Key accepted.")
            } else {
                Result(false, "Couldn’t verify this key. Try again later.")
            }
        }
        else -> Result(false, "Couldn’t verify this key. Try again later.")
    }

    val offline = Result(false, "Couldn’t connect. Check your internet connection.")
}

/**
 * Minimal JSON parser (objects, arrays, strings, numbers, booleans, null)
 * so the Soniox protocol stays pure Kotlin and unit-testable on the JVM,
 * where android's org.json is only a stub.
 */
object JsonMini {
    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.value()
        parser.skipWhitespace()
        require(parser.atEnd()) { "Trailing characters after JSON value" }
        return value
    }

    private class Parser(private val text: String) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        fun value(): Any? {
            skipWhitespace()
            require(pos < text.length) { "Unexpected end of JSON" }
            return when (text[pos]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> number()
            }
        }

        private fun obj(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            pos++ // {
            skipWhitespace()
            if (pos < text.length && text[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = string()
                skipWhitespace()
                require(pos < text.length && text[pos] == ':') { "Expected ':' in object" }
                pos++
                map[key] = value()
                skipWhitespace()
                require(pos < text.length) { "Unterminated object" }
                when (text[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' in object")
                }
            }
        }

        private fun array(): List<Any?> {
            val list = mutableListOf<Any?>()
            pos++ // [
            skipWhitespace()
            if (pos < text.length && text[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list += value()
                skipWhitespace()
                require(pos < text.length) { "Unterminated array" }
                when (text[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' in array")
                }
            }
        }

        private fun string(): String {
            require(pos < text.length && text[pos] == '"') { "Expected string" }
            pos++
            val out = StringBuilder()
            while (pos < text.length) {
                when (val c = text[pos++]) {
                    '"' -> return out.toString()
                    '\\' -> {
                        require(pos < text.length) { "Unterminated escape" }
                        when (val e = text[pos++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                require(pos + 4 <= text.length) { "Bad unicode escape" }
                                out.append(text.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Bad escape: \\$e")
                        }
                    }
                    else -> out.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun literal(word: String, value: Any?): Any? {
            require(text.startsWith(word, pos)) { "Bad literal" }
            pos += word.length
            return value
        }

        private fun number(): Double {
            val start = pos
            while (pos < text.length && text[pos] in "-+0123456789.eE") pos++
            require(pos > start) { "Bad JSON value at $pos" }
            return text.substring(start, pos).toDouble()
        }
    }
}
