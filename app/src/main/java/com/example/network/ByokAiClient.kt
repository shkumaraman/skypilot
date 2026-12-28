package com.example.network

import com.example.model.AgentConfig
import com.example.model.ProviderFormat
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class AiResponse {
    data class Success(val rawText: String, val latencyMs: Long) : AiResponse()
    data class Failure(val message: String, val latencyMs: Long = 0L) : AiResponse()
}

sealed class TestConnectionResult {
    data class Success(val latencyMs: Long, val detail: String) : TestConnectionResult()
    data class Failure(val message: String) : TestConnectionResult()
}

sealed class EmbeddingResult {
    data class Success(val vector: FloatArray) : EmbeddingResult()
    data class Unsupported(val reason: String) : EmbeddingResult()
    data class TransientError(val reason: String) : EmbeddingResult()
}

class ByokAiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
) {

    private val embeddingClient: OkHttpClient = client.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .build()
    private val webSocketClient = WebSocketAiClient(client)
    private val moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun testConnection(config: AgentConfig): TestConnectionResult {
        val validationError = validateConfig(config)
        if (validationError != null) return TestConnectionResult.Failure(validationError)
        return when (val result = requestCompletion(
            config = config,
            systemPrompt = "Reply with {\"status\":\"ok\"}.",
            userPrompt = "Ping",
            imageBase64Jpeg = null,
            maxTokens = if (config.providerFormat == ProviderFormat.GEMINI_NATIVE || config.providerFormat.isWebSocket) 512 else 128,
            retryOnTimeout = false
        )) {
            is AiResponse.Success -> TestConnectionResult.Success(
                latencyMs = result.latencyMs,
                detail = "Connected in ${result.latencyMs} ms"
            )
            is AiResponse.Failure -> TestConnectionResult.Failure(result.message)
        }
    }

    suspend fun requestAction(
        config: AgentConfig,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?
    ): AiResponse {
        val validationError = validateConfig(config)
        if (validationError != null) return AiResponse.Failure(validationError)
        return requestCompletion(
            config = config,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            imageBase64Jpeg = imageBase64Jpeg,
            maxTokens = DEFAULT_ACTION_MAX_TOKENS,
            retryOnTimeout = true
        )
    }

    internal fun buildOpenAiUrl(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        return when {
            clean.endsWith("/chat/completions") -> clean
            else -> "$clean/chat/completions"
        }
    }

    internal fun buildOpenAiEmbeddingsUrl(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        return when {
            clean.endsWith("/embeddings") -> clean
            clean.endsWith("/chat/completions") -> clean.removeSuffix("/chat/completions") + "/embeddings"
            else -> "$clean/embeddings"
        }
    }

    internal fun buildGeminiEmbeddingUrl(baseUrl: String, modelName: String): String {
        val clean = baseUrl.trim().trimEnd('/')
            .replace(Regex("""/models/[^/:]+:generateContent$"""), "")
        val cleanModel = modelName.trim().removePrefix("models/")
        return if (clean.endsWith(":embedContent")) {
            clean
        } else {
            "$clean/models/$cleanModel:embedContent"
        }
    }

    internal fun extractOpenAiEmbedding(rawJson: String): FloatArray? {
        return try {
            val map = mapAdapter.fromJson(rawJson) ?: return null
            val data = map["data"] as? List<*> ?: return null
            val first = data.firstOrNull() as? Map<*, *> ?: return null
            val values = first["embedding"] as? List<*> ?: return null
            toFloatArray(values)
        } catch (_: Exception) {
            null
        }
    }

    internal fun extractGeminiEmbedding(rawJson: String): FloatArray? {
        return try {
            val map = mapAdapter.fromJson(rawJson) ?: return null
            val embedding = map["embedding"] as? Map<*, *> ?: return null
            val values = embedding["values"] as? List<*> ?: return null
            toFloatArray(values)
        } catch (_: Exception) {
            null
        }
    }

    private fun toFloatArray(values: List<*>): FloatArray? {
        if (values.isEmpty()) return null
        val out = FloatArray(values.size)
        for (i in values.indices) {
            val n = (values[i] as? Number)?.toFloat() ?: return null
            if (!n.isFinite()) return null
            out[i] = n
        }
        return out
    }

    suspend fun requestEmbedding(config: AgentConfig, inputText: String): EmbeddingResult = withContext(Dispatchers.IO) {
        val cleanText = inputText.trim().take(500)
        if (cleanText.isEmpty()) return@withContext EmbeddingResult.TransientError("Empty input.")
        val validationError = validateConfig(config)
        if (validationError != null) return@withContext EmbeddingResult.Unsupported(validationError)
        try {
            when (config.providerFormat) {
                ProviderFormat.OPENAI_COMPATIBLE -> requestOpenAiEmbedding(config, cleanText)
                ProviderFormat.GEMINI_NATIVE -> requestGeminiEmbedding(config, cleanText)
                ProviderFormat.GEMINI_LIVE_WS,
                ProviderFormat.OPENAI_REALTIME_WS,
                ProviderFormat.CUSTOM_WS ->
                    EmbeddingResult.Unsupported("Embeddings are skipped in WebSocket mode.")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            EmbeddingResult.TransientError(e.message ?: "Embedding request failed.")
        }
    }

    private suspend fun requestOpenAiEmbedding(config: AgentConfig, text: String): EmbeddingResult {
        val url = buildOpenAiEmbeddingsUrl(config.baseUrl)
        val model = if (config.baseUrl.contains("openrouter.ai", ignoreCase = true)) {
            "openai/text-embedding-3-small"
        } else {
            "text-embedding-3-small"
        }
        val bodyJson = mapAdapter.toJson(mapOf("model" to model, "input" to text))
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(bodyJson.toRequestBody(jsonMediaType))
        if (config.apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${config.apiKey.trim()}")
        }
        val (code, raw) = executeCancellable(reqBuilder.build(), embeddingClient)
        return when {
            code in 200..299 -> {
                val vec = extractOpenAiEmbedding(raw)
                if (vec != null) EmbeddingResult.Success(vec)
                else EmbeddingResult.Unsupported("Endpoint returned unsupported embedding format.")
            }
            code in UNSUPPORTED_EMBEDDING_CODES ->
                EmbeddingResult.Unsupported(formatHttpError(code, raw))
            else ->
                EmbeddingResult.TransientError(formatHttpError(code, raw))
        }
    }

    private suspend fun requestGeminiEmbedding(
        config: AgentConfig,
        text: String,
        modelName: String = "gemini-embedding-001",
        allowFallback: Boolean = true
    ): EmbeddingResult {
        val url = buildGeminiEmbeddingUrl(config.baseUrl, modelName)
        val bodyJson = mapAdapter.toJson(
            mapOf("content" to mapOf("parts" to listOf(mapOf("text" to text))))
        )
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(bodyJson.toRequestBody(jsonMediaType))
        if (config.apiKey.isNotBlank()) {
            reqBuilder.header("x-goog-api-key", config.apiKey.trim())
        }
        val (code, raw) = executeCancellable(reqBuilder.build(), embeddingClient)
        return when {
            code in 200..299 -> {
                val vec = extractGeminiEmbedding(raw)
                if (vec != null) EmbeddingResult.Success(vec)
                else EmbeddingResult.Unsupported("Gemini returned unsupported embedding format.")
            }
            (code == 404 || code == 400) && allowFallback &&
                !raw.contains("api key", ignoreCase = true) &&
                !raw.contains("api_key", ignoreCase = true) ->
                requestGeminiEmbedding(config, text, modelName = "text-embedding-004", allowFallback = false)
            code in UNSUPPORTED_EMBEDDING_CODES ->
                EmbeddingResult.Unsupported(formatHttpError(code, raw))
            else ->
                EmbeddingResult.TransientError(formatHttpError(code, raw))
        }
    }

    internal fun buildGeminiUrl(baseUrl: String, modelName: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        val cleanModel = modelName.trim().removePrefix("models/")
        return if (clean.endsWith(":generateContent")) {
            clean
        } else {
            "$clean/models/$cleanModel:generateContent"
        }
    }

    internal fun buildOpenAiReasoningParams(baseUrl: String, modelName: String): Map<String, Any>? {
        val url = baseUrl.trim().lowercase()
        val m = modelName.trim().lowercase().removePrefix("models/")
        val isReasoningModel = OPENAI_REASONING_MODEL_REGEX.containsMatchIn(m) ||
            REASONING_MODEL_MARKERS.any { m.contains(it) }
        if (!isReasoningModel) return null
        return if (url.contains("openrouter.ai")) {
            mapOf("reasoning" to mapOf("effort" to "low"))
        } else {
            mapOf("reasoning_effort" to "low")
        }
    }

    internal fun buildOpenAiBody(
        modelName: String,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
        maxTokens: Int,
        includeJsonMode: Boolean,
        baseUrl: String = "",
        includeFastReasoning: Boolean = false,
        includeTemperature: Boolean = true,
        useMaxCompletionTokens: Boolean = false
    ): String {
        val userContent: Any = if (!imageBase64Jpeg.isNullOrBlank()) {
            listOf(
                mapOf("type" to "text", "text" to userPrompt),
                mapOf(
                    "type" to "image_url",
                    "image_url" to mapOf("url" to "data:image/jpeg;base64,$imageBase64Jpeg")
                )
            )
        } else {
            userPrompt
        }
        val reasoningParams = if (includeFastReasoning) {
            buildOpenAiReasoningParams(baseUrl, modelName)
        } else {
            null
        }
        val payload = buildMap<String, Any> {
            put("model", modelName.trim())
            if (includeTemperature) {
                put("temperature", 0.1)
            }
            if (useMaxCompletionTokens) {
                put("max_completion_tokens", maxTokens)
            } else {
                put("max_tokens", maxTokens)
            }
            put(
                "messages",
                listOf(
                    mapOf("role" to "system", "content" to systemPrompt),
                    mapOf("role" to "user", "content" to userContent)
                )
            )
            if (includeJsonMode) {
                put("response_format", mapOf("type" to "json_object"))
            }
            if (reasoningParams != null) {
                putAll(reasoningParams)
            }
        }
        return mapAdapter.toJson(payload)
    }

    internal fun buildGeminiThinkingConfig(modelName: String): Map<String, Any>? {
        val m = modelName.trim().lowercase().removePrefix("models/")
        return when {
            m.contains("gemini-3") -> mapOf("thinkingLevel" to "low")
            else -> null
        }
    }

    internal fun buildGeminiBody(
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
        maxTokens: Int,
        modelName: String = "",
        includeThinkingConfig: Boolean = false
    ): String {
        val parts = buildList {
            add(mapOf("text" to userPrompt))
            if (!imageBase64Jpeg.isNullOrBlank()) {
                add(
                    mapOf(
                        "inlineData" to mapOf(
                            "mimeType" to "image/jpeg",
                            "data" to imageBase64Jpeg
                        )
                    )
                )
            }
        }
        val thinkingConfig = if (includeThinkingConfig) buildGeminiThinkingConfig(modelName) else null
        val generationConfig = buildMap<String, Any> {
            put("temperature", 0.1)
            put("maxOutputTokens", maxTokens)
            put("responseMimeType", "application/json")
            if (thinkingConfig != null) {
                put("thinkingConfig", thinkingConfig)
            }
        }
        val payload = mapOf(
            "systemInstruction" to mapOf(
                "parts" to listOf(mapOf("text" to systemPrompt))
            ),
            "contents" to listOf(
                mapOf("role" to "user", "parts" to parts)
            ),
            "generationConfig" to generationConfig
        )
        return mapAdapter.toJson(payload)
    }

    private sealed class AttemptOutcome {
        data class Done(val response: AiResponse) : AttemptOutcome()
        data class RetryableHttp(val code: Int, val rawBody: String) : AttemptOutcome()
    }

    private suspend fun requestCompletion(
        config: AgentConfig,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
        maxTokens: Int,
        retryOnTimeout: Boolean
    ): AiResponse = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val maxAttempts = if (retryOnTimeout) 3 else 1
        var attempt = 0
        while (true) {
            attempt += 1
            try {
                val outcome = when (config.providerFormat) {
                    ProviderFormat.OPENAI_COMPATIBLE -> executeOpenAi(
                        config,
                        systemPrompt,
                        userPrompt,
                        imageBase64Jpeg,
                        maxTokens,
                        includeJsonMode = true,
                        includeFastReasoning = config.fastThinkingEnabled,
                        started = started
                    )
                    ProviderFormat.GEMINI_NATIVE -> executeGemini(
                        config,
                        systemPrompt,
                        userPrompt,
                        imageBase64Jpeg,
                        maxTokens,
                        includeThinkingConfig = config.fastThinkingEnabled,
                        started = started
                    )
                    ProviderFormat.GEMINI_LIVE_WS,
                    ProviderFormat.OPENAI_REALTIME_WS,
                    ProviderFormat.CUSTOM_WS -> AttemptOutcome.Done(
                        webSocketClient.requestCompletion(
                            config = config,
                            systemPrompt = systemPrompt,
                            userPrompt = userPrompt,
                            imageBase64Jpeg = imageBase64Jpeg,
                            maxTokens = maxTokens,
                            isPingTest = !retryOnTimeout
                        )
                    )
                }
                when (outcome) {
                    is AttemptOutcome.Done -> return@withContext outcome.response
                    is AttemptOutcome.RetryableHttp -> {
                        if (attempt < maxAttempts) {
                            delay(700L * attempt)
                            continue
                        }
                        return@withContext AiResponse.Failure(
                            message = formatHttpError(outcome.code, outcome.rawBody),
                            latencyMs = System.currentTimeMillis() - started
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocketTimeoutException) {
                if (attempt < maxAttempts) {
                    delay(400L)
                    continue
                }
                return@withContext AiResponse.Failure(
                    message = "Network timeout: ${e.message ?: "endpoint took too long"}",
                    latencyMs = System.currentTimeMillis() - started
                )
            } catch (e: IOException) {
                if (attempt < maxAttempts) {
                    delay(400L)
                    continue
                }
                return@withContext AiResponse.Failure(
                    message = "Network error: ${e.message ?: "unable to reach endpoint"}",
                    latencyMs = System.currentTimeMillis() - started
                )
            } catch (e: IllegalArgumentException) {
                return@withContext AiResponse.Failure(
                    message = "Invalid endpoint URL: ${e.message ?: "check format"}",
                    latencyMs = System.currentTimeMillis() - started
                )
            } catch (e: Exception) {
                return@withContext AiResponse.Failure(
                    message = "Request failed: ${e.message ?: "unexpected error"}",
                    latencyMs = System.currentTimeMillis() - started
                )
            }
        }
        @Suppress("UNREACHABLE_CODE")
        AiResponse.Failure("Request failed", System.currentTimeMillis() - started)
    }

    private suspend fun executeCancellable(
        request: Request,
        targetClient: OkHttpClient = client
    ): Pair<Int, String> {
        return suspendCancellableCoroutine { cont ->
            val call = targetClient.newCall(request)
            cont.invokeOnCancellation {
                try {
                    call.cancel()
                } catch (_: Exception) {
                }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        val bodyStr = try {
                            res.body?.string().orEmpty()
                        } catch (e: IOException) {
                            if (cont.isActive) cont.resumeWithException(e)
                            return
                        }
                        if (cont.isActive) {
                            cont.resume(res.code to bodyStr)
                        }
                    }
                }
            })
        }
    }

    private suspend fun executeOpenAi(
        config: AgentConfig,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
        maxTokens: Int,
        includeJsonMode: Boolean,
        includeFastReasoning: Boolean,
        started: Long,
        hasShrunkPrompt: Boolean = false,
        includeTemperature: Boolean = true,
        useMaxCompletionTokens: Boolean = false
    ): AttemptOutcome {
        val url = buildOpenAiUrl(config.baseUrl)
        val bodyJson = buildOpenAiBody(
            modelName = config.modelName,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            imageBase64Jpeg = imageBase64Jpeg,
            maxTokens = maxTokens,
            includeJsonMode = includeJsonMode,
            baseUrl = config.baseUrl,
            includeFastReasoning = includeFastReasoning,
            includeTemperature = includeTemperature,
            useMaxCompletionTokens = useMaxCompletionTokens
        )
        val requestBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(bodyJson.toRequestBody(jsonMediaType))
        if (config.apiKey.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer ${config.apiKey.trim()}")
        }
        val (code, raw) = executeCancellable(requestBuilder.build())
        val elapsed = System.currentTimeMillis() - started
        if (code !in 200..299) {
            if ((code == 400 || code == 422) && includeFastReasoning &&
                buildOpenAiReasoningParams(config.baseUrl, config.modelName) != null &&
                (raw.contains("reasoning", ignoreCase = true) ||
                    raw.contains("thinking", ignoreCase = true) ||
                    raw.contains("effort", ignoreCase = true))
            ) {
                return executeOpenAi(
                    config = config,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    imageBase64Jpeg = imageBase64Jpeg,
                    maxTokens = maxTokens,
                    includeJsonMode = includeJsonMode,
                    includeFastReasoning = false,
                    started = started,
                    hasShrunkPrompt = hasShrunkPrompt,
                    includeTemperature = includeTemperature,
                    useMaxCompletionTokens = useMaxCompletionTokens
                )
            }
            if ((code == 400 || code == 422) && includeTemperature &&
                raw.contains("temperature", ignoreCase = true)
            ) {
                return executeOpenAi(
                    config = config,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    imageBase64Jpeg = imageBase64Jpeg,
                    maxTokens = maxTokens,
                    includeJsonMode = includeJsonMode,
                    includeFastReasoning = includeFastReasoning,
                    started = started,
                    hasShrunkPrompt = hasShrunkPrompt,
                    includeTemperature = false,
                    useMaxCompletionTokens = useMaxCompletionTokens
                )
            }
            if ((code == 400 || code == 422) && !useMaxCompletionTokens &&
                (raw.contains("max_completion_tokens", ignoreCase = true) ||
                    (raw.contains("max_tokens", ignoreCase = true) &&
                        raw.contains("not supported", ignoreCase = true)))
            ) {
                return executeOpenAi(
                    config = config,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    imageBase64Jpeg = imageBase64Jpeg,
                    maxTokens = maxTokens,
                    includeJsonMode = includeJsonMode,
                    includeFastReasoning = includeFastReasoning,
                    started = started,
                    hasShrunkPrompt = hasShrunkPrompt,
                    includeTemperature = includeTemperature,
                    useMaxCompletionTokens = true
                )
            }
            if (code == 400 && includeJsonMode && raw.contains("response_format", ignoreCase = true)) {
                return executeOpenAi(
                    config = config,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    imageBase64Jpeg = imageBase64Jpeg,
                    maxTokens = maxTokens,
                    includeJsonMode = false,
                    includeFastReasoning = includeFastReasoning,
                    started = started,
                    hasShrunkPrompt = hasShrunkPrompt,
                    includeTemperature = includeTemperature,
                    useMaxCompletionTokens = useMaxCompletionTokens
                )
            }
            if (isContextOrPayloadLimitError(code, raw)) {
                if (maxTokens > COMPACT_RETRY_MAX_TOKENS) {
                    return executeOpenAi(
                        config = config,
                        systemPrompt = systemPrompt,
                        userPrompt = userPrompt,
                        imageBase64Jpeg = imageBase64Jpeg,
                        maxTokens = COMPACT_RETRY_MAX_TOKENS,
                        includeJsonMode = includeJsonMode,
                        includeFastReasoning = includeFastReasoning,
                        started = started,
                        hasShrunkPrompt = hasShrunkPrompt,
                        includeTemperature = includeTemperature,
                        useMaxCompletionTokens = useMaxCompletionTokens
                    )
                }
                if (!hasShrunkPrompt) {
                    val shrunk = PromptBuilder.shrinkUserPromptForRetry(userPrompt)
                    if (shrunk.length < userPrompt.length) {
                        return executeOpenAi(
                            config = config,
                            systemPrompt = systemPrompt,
                            userPrompt = shrunk,
                            imageBase64Jpeg = imageBase64Jpeg,
                            maxTokens = maxTokens,
                            includeJsonMode = includeJsonMode,
                            includeFastReasoning = includeFastReasoning,
                            started = started,
                            hasShrunkPrompt = true,
                            includeTemperature = includeTemperature,
                            useMaxCompletionTokens = useMaxCompletionTokens
                        )
                    }
                }
            }
            if (code in TRANSIENT_HTTP_CODES) {
                return AttemptOutcome.RetryableHttp(code, raw)
            }
            return AttemptOutcome.Done(AiResponse.Failure(formatHttpError(code, raw), elapsed))
        }
        val parsed = try {
            mapAdapter.fromJson(raw)
        } catch (_: Exception) {
            return AttemptOutcome.Done(AiResponse.Failure("Endpoint returned invalid JSON response.", elapsed))
        }
        val text = extractOpenAiText(parsed)
            ?: return AttemptOutcome.Done(AiResponse.Failure("Endpoint returned empty choices content.", elapsed))
        return AttemptOutcome.Done(AiResponse.Success(text, elapsed))
    }

    private suspend fun executeGemini(
        config: AgentConfig,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
        maxTokens: Int,
        includeThinkingConfig: Boolean,
        started: Long,
        hasShrunkPrompt: Boolean = false
    ): AttemptOutcome {
        val url = buildGeminiUrl(config.baseUrl, config.modelName)
        val bodyJson = buildGeminiBody(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            imageBase64Jpeg = imageBase64Jpeg,
            maxTokens = maxTokens,
            modelName = config.modelName,
            includeThinkingConfig = includeThinkingConfig
        )
        val requestBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(bodyJson.toRequestBody(jsonMediaType))
        if (config.apiKey.isNotBlank()) {
            requestBuilder.header("x-goog-api-key", config.apiKey.trim())
        }
        val (code, raw) = executeCancellable(requestBuilder.build())
        val elapsed = System.currentTimeMillis() - started
        if (code !in 200..299) {
            if (code == 400 && includeThinkingConfig &&
                raw.contains("thinking", ignoreCase = true)
            ) {
                return executeGemini(
                    config = config,
                    systemPrompt = systemPrompt,
                    userPrompt = userPrompt,
                    imageBase64Jpeg = imageBase64Jpeg,
                    maxTokens = maxTokens,
                    includeThinkingConfig = false,
                    started = started,
                    hasShrunkPrompt = hasShrunkPrompt
                )
            }
            if (isContextOrPayloadLimitError(code, raw)) {
                if (maxTokens > COMPACT_RETRY_MAX_TOKENS) {
                    return executeGemini(
                        config = config,
                        systemPrompt = systemPrompt,
                        userPrompt = userPrompt,
                        imageBase64Jpeg = imageBase64Jpeg,
                        maxTokens = COMPACT_RETRY_MAX_TOKENS,
                        includeThinkingConfig = includeThinkingConfig,
                        started = started,
                        hasShrunkPrompt = hasShrunkPrompt
                    )
                }
                if (!hasShrunkPrompt) {
                    val shrunk = PromptBuilder.shrinkUserPromptForRetry(userPrompt)
                    if (shrunk.length < userPrompt.length) {
                        return executeGemini(
                            config = config,
                            systemPrompt = systemPrompt,
                            userPrompt = shrunk,
                            imageBase64Jpeg = imageBase64Jpeg,
                            maxTokens = maxTokens,
                            includeThinkingConfig = includeThinkingConfig,
                            started = started,
                            hasShrunkPrompt = true
                        )
                    }
                }
            }
            if (code in TRANSIENT_HTTP_CODES) {
                return AttemptOutcome.RetryableHttp(code, raw)
            }
            return AttemptOutcome.Done(AiResponse.Failure(formatHttpError(code, raw), elapsed))
        }
        val parsed = try {
            mapAdapter.fromJson(raw)
        } catch (_: Exception) {
            return AttemptOutcome.Done(AiResponse.Failure("Endpoint returned invalid JSON response.", elapsed))
        }
        val text = extractGeminiText(parsed)
            ?: return AttemptOutcome.Done(AiResponse.Failure(extractGeminiEmptyReason(raw), elapsed))
        return AttemptOutcome.Done(AiResponse.Success(text, elapsed))
    }

    private fun extractOpenAiText(map: Map<String, Any?>?): String? {
        if (map == null) return null
        val choices = map["choices"] as? List<*> ?: return null
        val first = choices.firstOrNull() as? Map<*, *> ?: return null
        val message = first["message"] as? Map<*, *> ?: return null
        val content = message["content"] ?: return null
        return when (content) {
            is String -> content.trim()
            is List<*> -> content.mapNotNull { item ->
                val mapItem = item as? Map<*, *> ?: return@mapNotNull null
                val partType = mapItem["type"]?.toString()?.lowercase().orEmpty()
                if (partType in setOf("thinking", "reasoning", "thought")) {
                    null
                } else {
                    mapItem["text"]?.toString()
                }
            }.joinToString("\n").trim()
            else -> content.toString().trim()
        }.takeIf { it.isNotEmpty() }
    }

    private fun extractGeminiText(map: Map<String, Any?>?): String? {
        if (map == null) return null
        val candidates = map["candidates"] as? List<*> ?: return null
        val first = candidates.firstOrNull() as? Map<*, *> ?: return null
        val content = first["content"] as? Map<*, *> ?: return null
        val parts = content["parts"] as? List<*> ?: return null
        val nonThoughtParts = parts.filter { part ->
            (part as? Map<*, *>)?.get("thought") != true
        }
        return nonThoughtParts.mapNotNull { part ->
            (part as? Map<*, *>)?.get("text")?.toString()
        }.joinToString("").trim().takeIf { it.isNotEmpty() }
    }

    private fun extractGeminiEmptyReason(rawJson: String): String {
        return try {
            val map = mapAdapter.fromJson(rawJson)
            val feedback = map?.get("promptFeedback") as? Map<*, *>
            val blockReason = feedback?.get("blockReason")?.toString()?.trim().orEmpty()
            if (blockReason.isNotEmpty()) {
                "Gemini blocked request: $blockReason"
            } else {
                val first = (map?.get("candidates") as? List<*>)?.firstOrNull() as? Map<*, *>
                val finishReason = first?.get("finishReason")?.toString()?.trim().orEmpty()
                if (finishReason.isNotEmpty()) {
                    "Gemini returned no text (finishReason: $finishReason)."
                } else {
                    "Gemini endpoint returned no candidate text."
                }
            }
        } catch (_: Exception) {
            "Gemini endpoint returned no candidate text."
        }
    }

    private fun formatHttpError(code: Int, rawBody: String): String {
        val extracted = try {
            val map = mapAdapter.fromJson(rawBody)
            val errObj = map?.get("error")
            when (errObj) {
                is Map<*, *> -> errObj["message"]?.toString()
                is String -> errObj
                else -> map?.get("detail")?.toString() ?: map?.get("message")?.toString()
            }
        } catch (_: Exception) {
            null
        }
        val clean = extracted?.take(160)?.trim().orEmpty()
        return if (clean.isNotEmpty()) "HTTP $code: $clean" else "HTTP $code from endpoint."
    }

    private fun validateConfig(config: AgentConfig): String? {
        val url = config.baseUrl.trim()
        if (url.isEmpty()) return "Base URL is required."
        val isWsFormat = config.providerFormat.isWebSocket
        val hasValidScheme = if (isWsFormat) {
            url.startsWith("wss://", ignoreCase = true) ||
                url.startsWith("ws://", ignoreCase = true) ||
                url.startsWith("https://", ignoreCase = true) ||
                url.startsWith("http://", ignoreCase = true)
        } else {
            url.startsWith("https://", ignoreCase = true) ||
                url.startsWith("http://", ignoreCase = true)
        }
        if (!hasValidScheme) {
            return if (isWsFormat) {
                "Base URL must start with wss://, ws://, https://, or http://."
            } else {
                "Base URL must start with https:// or http://."
            }
        }
        if (config.providerFormat != ProviderFormat.CUSTOM_WS && config.modelName.trim().isEmpty()) {
            return "Model name is required."
        }
        val parsedUri = runCatching { URI(url) }.getOrNull()
        val host = parsedUri?.host?.lowercase()?.removePrefix("[")?.removeSuffix("]").orEmpty()
        if (host.isEmpty()) return "Base URL is invalid."
        val isLocal = host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" || host == "::1"
        if (!isLocal && config.apiKey.trim().isEmpty()) {
            return "API key is required for remote endpoints."
        }
        return null
    }

    private fun isContextOrPayloadLimitError(code: Int, rawBody: String): Boolean {
        if (code == 413) return true
        if (code != 400 && code != 422) return false
        val lower = rawBody.lowercase()
        val hasSizeSubject = lower.contains("prompt") ||
            lower.contains("context") ||
            lower.contains("token") ||
            lower.contains("payload") ||
            lower.contains("length") ||
            lower.contains("entity")
        val hasOverflowVerb = lower.contains("too long") ||
            lower.contains("too large") ||
            lower.contains("maximum") ||
            lower.contains("exceed") ||
            lower.contains("limit") ||
            lower.contains("reduce")
        return hasSizeSubject && hasOverflowVerb
    }

    companion object {
        internal const val DEFAULT_ACTION_MAX_TOKENS = 4096
        internal const val COMPACT_RETRY_MAX_TOKENS = 1024
        private val TRANSIENT_HTTP_CODES = setOf(429, 502, 503, 504)
        private val UNSUPPORTED_EMBEDDING_CODES = setOf(400, 404, 405, 422, 501)
        private val OPENAI_REASONING_MODEL_REGEX = Regex("""(?:^|[/_:-])(o1|o3|o4)(?:$|[/_:-])""")
        private val REASONING_MODEL_MARKERS = listOf(
            "gpt-5",
            "gemini-3",
            "deepseek-r1",
            "deepseek-reasoner",
            "qwen3",
            "qwen4",
            "qwq",
            "thinking",
            "reason",
            "grok-3",
            "grok-4",
            "claude-3-7",
            "claude-3.7",
            "claude-4",
            "sonnet-4",
            "opus-4"
        )
    }
}
