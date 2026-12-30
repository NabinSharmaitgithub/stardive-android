package com.nabin.stardive.core.actionmodels

import com.nabin.stardive.shared.ProviderSpec
import com.nabin.stardive.shared.Providers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

open class ProviderException(message: String, val statusCode: Int = 0,
    val retryAfterSeconds: Long? = null) : Exception(message)

/**
 * Thin HTTP adapters for every planner provider (Freefall "any model"):
 * OpenAI-compatible (OpenAI, OpenRouter, NVIDIA NIM, Ollama, LM Studio, vLLM, custom)
 * — screenshot sent as image_url data URI, as NIM vision models expect,
 * Anthropic Messages, and Gemini generateContent. All stream action lines
 * to [onLine] as they arrive. No vendor SDKs. Keys are passed in by the
 * caller from the Keystore and never logged.
 */
object ProviderClient {

    /** Live streaming connection, so Stop/watchdog can disconnect a
     *  blocked read instead of waiting out the socket timeout. */
    @Volatile private var activeConnection: HttpURLConnection? = null

    fun cancelActiveRequest() {
        runCatching { activeConnection?.disconnect() }
        OpenRouterClient.cancelActiveRequest()
    }

    suspend fun testConnection(
        spec: ProviderSpec, baseUrl: String, apiKey: String?, model: String
    ): String = withContext(Dispatchers.IO) {
        when (spec.kind) {
            ProviderSpec.Kind.DEMO -> "Demo model ready ✓ (offline, no key)"
            ProviderSpec.Kind.ANTHROPIC -> {
                val (code, body) = request(
                    "$baseUrl/models", "GET",
                    mapOf("x-api-key" to (apiKey ?: ""), "anthropic-version" to "2023-06-01"),
                    null
                )
                if (code in 200..299) "Connected ✓ (${spec.label})"
                else throw ProviderException("${spec.label} returned $code: ${errorMessage(body)}", code)
            }
            ProviderSpec.Kind.GEMINI -> {
                val (code, body) = request(
                    "$baseUrl/models", "GET",
                    mapOf("x-goog-api-key" to (apiKey ?: "")), null
                )
                if (code in 200..299) "Connected ✓ (${spec.label})"
                else throw ProviderException("${spec.label} returned $code: ${errorMessage(body)}", code)
            }
            ProviderSpec.Kind.OPENAI_COMPAT -> {
                if (spec.id == "openrouter") {
                    return@withContext OpenRouterClient.testConnection(apiKey ?: "")
                }
                val headers = if (!apiKey.isNullOrBlank())
                    mapOf("Authorization" to "Bearer $apiKey") else emptyMap()
                val (code, body) = request("$baseUrl/models", "GET", headers, null)
                if (code in 200..299) "Connected ✓ (${spec.label}, model $model)"
                else throw ProviderException("${spec.label} returned $code: ${errorMessage(body)}", code)
            }
        }
    }

    suspend fun streamActions(
        spec: ProviderSpec,
        baseUrl: String,
        apiKey: String?,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        screenshotBase64: String?,
        onProgress: () -> Unit = {},
        onLine: suspend (String) -> Boolean
    ): String = withContext(Dispatchers.IO) {
        when (spec.kind) {
            ProviderSpec.Kind.DEMO -> {
                // Handled by AgentController via DemoScript; never network.
                ""
            }
            ProviderSpec.Kind.OPENAI_COMPAT -> {
                if (spec.id == "openrouter" && baseUrl == Providers.byId("openrouter").defaultBaseUrl) {
                    OpenRouterClient.streamActions(
                        apiKey ?: "", model, systemPrompt, userPrompt,
                        screenshotBase64, onProgress, onLine
                    )
                } else {
                    streamOpenAiCompat(spec, baseUrl, apiKey, model, systemPrompt, userPrompt, screenshotBase64, onProgress, onLine)
                }
            }
            ProviderSpec.Kind.ANTHROPIC ->
                streamAnthropic(baseUrl, apiKey ?: "", model, systemPrompt, userPrompt, screenshotBase64, onProgress, onLine)
            ProviderSpec.Kind.GEMINI ->
                streamGemini(baseUrl, apiKey ?: "", model, systemPrompt, userPrompt, screenshotBase64, onProgress, onLine)
        }
    }

    /** One-shot short judgment for the optional decider model. */
    suspend fun decide(
        spec: ProviderSpec, baseUrl: String, apiKey: String?,
        model: String, question: String
    ): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        streamActions(
            spec, baseUrl, apiKey, model,
            "Answer with exactly one word: yes or no.",
            question, null
        ) { line -> sb.append(line); true }
        sb.toString().trim().lowercase()
    }

    // ---------- OpenAI-compatible ----------

    private suspend fun streamOpenAiCompat(
        spec: ProviderSpec, baseUrl: String, apiKey: String?, model: String,
        systemPrompt: String, userPrompt: String, screenshotBase64: String?,
        onProgress: () -> Unit,
        onLine: suspend (String) -> Boolean
    ): String {
        val content = JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", userPrompt))
            if (!screenshotBase64.isNullOrBlank()) {
                put(JSONObject().put("type", "image_url").put(
                    "image_url",
                    JSONObject().put("url", "data:image/jpeg;base64,$screenshotBase64")
                ))
            }
        }
        val payload = JSONObject()
            .put("model", model).put("stream", true)
            .put("temperature", 0.1).put("max_tokens", 2000)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", systemPrompt))
                .put(JSONObject().put("role", "user").put("content", content)))
        val headers = mutableMapOf("Content-Type" to "application/json")
        if (!apiKey.isNullOrBlank()) headers["Authorization"] = "Bearer $apiKey"
        return streamSse("$baseUrl/chat/completions", headers, payload.toString(), spec.label, onProgress, onLine) { data ->
            runCatching {
                JSONObject(data).optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("delta")?.optString("content")
            }.getOrNull().orEmpty()
        }
    }

    // ---------- Anthropic ----------

    private suspend fun streamAnthropic(
        baseUrl: String, apiKey: String, model: String,
        systemPrompt: String, userPrompt: String, screenshotBase64: String?,
        onProgress: () -> Unit,
        onLine: suspend (String) -> Boolean
    ): String {
        val content = JSONArray()
        if (!screenshotBase64.isNullOrBlank()) {
            content.put(JSONObject().put("type", "image").put("source",
                JSONObject().put("type", "base64").put("media_type", "image/jpeg")
                    .put("data", screenshotBase64)))
        }
        content.put(JSONObject().put("type", "text").put("text", userPrompt))
        val payload = JSONObject()
            .put("model", model).put("stream", true).put("max_tokens", 2000)
            .put("temperature", 0.1).put("system", systemPrompt)
            .put("messages", JSONArray().put(
                JSONObject().put("role", "user").put("content", content)))
        val headers = mapOf(
            "Content-Type" to "application/json",
            "x-api-key" to apiKey,
            "anthropic-version" to "2023-06-01"
        )
        return streamSse("$baseUrl/messages", headers, payload.toString(), "Anthropic", onProgress, onLine) { data ->
            runCatching {
                val obj = JSONObject(data)
                if (obj.optString("type") == "content_block_delta") {
                    obj.optJSONObject("delta")?.optString("text")
                } else ""
            }.getOrNull().orEmpty()
        }
    }

    // ---------- Gemini ----------

    private suspend fun streamGemini(
        baseUrl: String, apiKey: String, model: String,
        systemPrompt: String, userPrompt: String, screenshotBase64: String?,
        onProgress: () -> Unit,
        onLine: suspend (String) -> Boolean
    ): String {
        val parts = JSONArray().put(JSONObject().put("text", userPrompt))
        if (!screenshotBase64.isNullOrBlank()) {
            parts.put(JSONObject().put("inline_data",
                JSONObject().put("mime_type", "image/jpeg").put("data", screenshotBase64)))
        }
        val payload = JSONObject()
            .put("systemInstruction", JSONObject().put("parts",
                JSONArray().put(JSONObject().put("text", systemPrompt))))
            .put("contents", JSONArray().put(
                JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject()
                .put("temperature", 0.1).put("maxOutputTokens", 2000))
        require(model.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid model id" }
        val url = "$baseUrl/models/$model:streamGenerateContent?alt=sse"
        val headers = mapOf(
            "Content-Type" to "application/json",
            "x-goog-api-key" to apiKey
        )
        return streamSse(url, headers, payload.toString(), "Gemini", onProgress, onLine) { data ->
            runCatching {
                val arr = JSONObject(data).optJSONArray("candidates")
                    ?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                buildString {
                    if (arr != null) for (i in 0 until arr.length()) {
                        append(arr.optJSONObject(i)?.optString("text").orEmpty())
                    }
                }
            }.getOrNull().orEmpty()
        }
    }

    // ---------- shared SSE ----------

    private suspend fun streamSse(
        url: String, headers: Map<String, String>, body: String, label: String,
        onProgress: () -> Unit,
        onLine: suspend (String) -> Boolean,
        deltaOf: (String) -> String
    ): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 20_000
            readTimeout = 45_000
            doOutput = true
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        activeConnection = conn
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }.orEmpty()
                throw ProviderException("$label $code: ${errorMessage(err)}", code,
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
                    // Mid-stream error event (OpenRouter 503 provider
                    // errors often arrive this way with HTTP 200).
                    runCatching { JSONObject(data).optJSONObject("error") }
                        .getOrNull()?.let { err ->
                            val code = err.optInt("code", 503)
                            throw ProviderException(
                                "$label $code: ${errorMessage(data)}", code)
                        }
                    val delta = deltaOf(data)
                    if (delta.isEmpty()) continue
                    onProgress() // provider chunk = watchdog progress
                    full.append(delta)
                    lineBuffer.append(delta)
                    while (true) {
                        val nl = lineBuffer.indexOf("\n")
                        if (nl < 0) break
                        val line = lineBuffer.substring(0, nl)
                        lineBuffer.delete(0, nl + 1)
                        if (line.isNotBlank()) {
                            keepGoing = onLine(line)
                            if (!keepGoing) break
                        }
                    }
                }
            }
            if (keepGoing && lineBuffer.isNotBlank()) onLine(lineBuffer.toString())
            return full.toString()
        } catch (e: ProviderException) {
            throw e
        } catch (e: java.io.IOException) {
            throw ProviderException("$label network: ${e.message}", 0)
        } finally {
            if (activeConnection === conn) activeConnection = null
            conn.disconnect()
        }
    }

    private fun request(
        url: String, method: String, headers: Map<String, String>, body: String?
    ): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 15_000
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) doOutput = true
        }
        try {
            if (body != null) conn.outputStream.use {
                it.write(body.toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return code to (stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty())
        } catch (e: java.io.IOException) {
            throw ProviderException("network: ${e.message}", 0)
        } finally {
            conn.disconnect()
        }
    }

    private fun errorMessage(body: String): String {
        val parsed = runCatching {
            val err = JSONObject(body).opt("error")
            when (err) {
                is JSONObject -> {
                    val provider = err.optJSONObject("metadata")
                        ?.optString("provider_name").orEmpty()
                    val msg = err.optString("message")
                    if (provider.isNotBlank()) "$msg (provider: $provider)" else msg
                }
                is String -> err
                else -> JSONObject(body).optString("message")
            }
        }.getOrNull()
        return (parsed?.takeIf { it.isNotBlank() } ?: body.take(300)).ifBlank { "no details" }
    }
}
