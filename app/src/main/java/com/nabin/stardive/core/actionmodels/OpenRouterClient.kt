package com.nabin.stardive.core.actionmodels

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class OpenRouterException(message: String, statusCode: Int = 0,
    retryAfterSeconds: Long? = null) :
    ProviderException(message, statusCode, retryAfterSeconds)

/**
 * Minimal OpenRouter chat-completions client over HttpURLConnection.
 * Streams SSE deltas and hands each completed action line to the caller
 * as it arrives, so safe actions can run before the reply finishes —
 * the same trick the original iOS app uses.
 */
object OpenRouterClient {
    private const val BASE = "https://openrouter.ai/api/v1"

    @Volatile private var activeConnection: HttpURLConnection? = null

    fun cancelActiveRequest() {
        runCatching { activeConnection?.disconnect() }
    }

    suspend fun testConnection(apiKey: String): String = withContext(Dispatchers.IO) {
        val conn = (URL("$BASE/auth/key").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            val code = conn.responseCode
            val body = readBody(conn, code)
            if (code in 200..299) {
                val label = runCatching {
                    JSONObject(body).optJSONObject("data")?.optString("label")
                }.getOrNull()
                if (!label.isNullOrBlank()) "Connected ✓ (key: $label)" else "Connected ✓"
            } else {
                throw OpenRouterException("OpenRouter returned $code: ${errorMessage(body)}", code)
            }
        } catch (e: OpenRouterException) {
            throw e
        } catch (e: java.io.IOException) {
            throw OpenRouterException("OpenRouter network: ${e.message}", 0)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Stream one model round. [onLine] is called (on IO dispatcher) for
     * each complete line of model output as it arrives; returning false
     * stops reading further (e.g. after done/fail or user cancel).
     * Returns the full text received.
     */
    suspend fun streamActions(
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        screenshotBase64: String?,
        onProgress: () -> Unit = {},
        onLine: suspend (String) -> Boolean
    ): String = withContext(Dispatchers.IO) {
        val content = JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", userPrompt))
            if (!screenshotBase64.isNullOrBlank()) {
                put(
                    JSONObject()
                        .put("type", "image_url")
                        .put(
                            "image_url",
                            JSONObject().put("url", "data:image/jpeg;base64,$screenshotBase64")
                        )
                )
            }
        }
        val payload = JSONObject()
            .put("model", model)
            .put("stream", true)
            .put("temperature", 0.1)
            .put("max_tokens", 2000)
        // Same fast-tier provider routing as the original's Presets.swift.
        when (model) {
            "deepseek/deepseek-v4.1-flash-1214" -> payload.put(
                "provider",
                JSONObject()
                    .put("order", JSONArray(listOf("modal/fast", "fireworks/ultrafast", "particle-ai/us/fast")))
                    .put("allow_fallbacks", false)
            )
            "openai/gpt-6.1-terra" -> payload.put(
                "provider",
                JSONObject()
                    .put("order", JSONArray(listOf("openai/fast", "openai")))
                    .put("allow_fallbacks", false)
            )
        }
        payload
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemPrompt))
                    .put(JSONObject().put("role", "user").put("content", content))
            )

        val conn = (URL("$BASE/chat/completions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 20_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("HTTP-Referer", "https://github.com/DanielOu1208/stardive")
            setRequestProperty("X-Title", "Stardive for Android")
        }
        activeConnection = conn
        try {
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val body = readBody(conn, code)
                throw OpenRouterException("OpenRouter $code: ${errorMessage(body)}", code,
                    conn.getHeaderField("Retry-After")?.toLongOrNull())
            }
            val full = StringBuilder()
            val lineBuffer = StringBuilder()
            var keepGoing = true
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                while (keepGoing) {
                    val raw = reader.readLine() ?: break
                    val trimmed = raw.trim()
                    if (!trimmed.startsWith("data:")) continue
                    val data = trimmed.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    runCatching { JSONObject(data).optJSONObject("error") }
                        .getOrNull()?.let { err ->
                            val code = err.optInt("code", 503)
                            throw OpenRouterException(
                                "OpenRouter $code: ${errorMessage(data)}", code)
                        }
                    val delta = runCatching {
                        JSONObject(data)
                            .optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("delta")
                            ?.optString("content")
                    }.getOrNull().orEmpty()
                    if (delta.isEmpty()) continue
                    onProgress() // provider chunk = watchdog progress
                    full.append(delta)
                    lineBuffer.append(delta)
                    // Flush every complete line to the executor immediately.
                    while (true) {
                        val newline = lineBuffer.indexOf("\n")
                        if (newline < 0) break
                        val line = lineBuffer.substring(0, newline)
                        lineBuffer.delete(0, newline + 1)
                        if (line.isNotBlank()) {
                            keepGoing = onLine(line)
                            if (!keepGoing) break
                        }
                    }
                }
            }
            if (keepGoing && lineBuffer.isNotBlank()) {
                onLine(lineBuffer.toString())
            }
            full.toString()
        } catch (e: OpenRouterException) {
            throw e
        } catch (e: java.io.IOException) {
            throw OpenRouterException("OpenRouter network: ${e.message}", 0)
        } finally {
            if (activeConnection === conn) activeConnection = null
            conn.disconnect()
        }
    }

    private fun readBody(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
    }

    private fun errorMessage(body: String): String {
        val parsed = runCatching {
            val err = JSONObject(body).optJSONObject("error")
            val provider = err?.optJSONObject("metadata")
                ?.optString("provider_name").orEmpty()
            val msg = err?.optString("message").orEmpty()
            if (provider.isNotBlank()) "$msg (provider: $provider)" else msg
        }.getOrNull()
        return (parsed?.takeIf { it.isNotBlank() } ?: body.take(300)).ifBlank { "no details" }
    }
}
