package com.example.network

import com.example.model.AgentConfig
import com.example.model.ProviderFormat
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

/**
 * Universal WebSocket client supporting:
 *  - Gemini Live API (bidiGenerateContent)
 *  - OpenAI Realtime API (beta & GA schemas + compatible gateways)
 *  - Custom / Generic WebSocket LLM endpoints (any provider)
 */
class WebSocketAiClient(
    baseClient: OkHttpClient
) {
    private val wsClient: OkHttpClient = baseClient.newBuilder()
        .pingInterval(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    suspend fun requestCompletion(
        config: AgentConfig,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
        maxTokens: Int,
        isPingTest: Boolean = false
    ): AiResponse = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val effectiveUserPrompt = if (isPingTest) {
            userPrompt
        } else {
            "$userPrompt\n$WS_JSON_REMINDER"
        }
        try {
            val result = withTimeoutOrNull(WS_TIMEOUT_MS) {
                when (config.providerFormat) {
                    ProviderFormat.GEMINI_LIVE_WS ->
                        executeGeminiLive(config, systemPrompt, effectiveUserPrompt, imageBase64Jpeg, started)
                    ProviderFormat.OPENAI_REALTIME_WS ->
                        executeOpenAiRealtime(config, systemPrompt, effectiveUserPrompt, imageBase64Jpeg, maxTokens, started)
                    ProviderFormat.CUSTOM_WS ->
                        executeCustomWs(config, systemPrompt, effectiveUserPrompt, imageBase64Jpeg, maxTokens, started, isPingTest)
                    else -> AiResponse.Failure(
                        "Unsupported WebSocket format: ${config.providerFormat.label}",
                        System.currentTimeMillis() - started
                    )
                }
            }
            result ?: AiResponse.Failure(
                "WebSocket request timed out after ${WS_TIMEOUT_MS / 1000}s.",
                System.currentTimeMillis() - started
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IllegalArgumentException) {
            AiResponse.Failure(
                "Invalid WebSocket URL: ${e.message ?: "check format"}",
                System.currentTimeMillis() - started
            )
        } catch (e: Exception) {
            AiResponse.Failure(
                "WebSocket error: ${sanitizeError(e.message, config.apiKey)}",
                System.currentTimeMillis() - started
            )
        }
    }

    internal fun buildGeminiLiveWsUrl(baseUrl: String, apiKey: String): String {
        val wsUrl = toWsScheme(baseUrl.trim().trimEnd('/'))
        val baseEndpoint = if (wsUrl.contains("BidiGenerateContent", ignoreCase = true)) {
            wsUrl
        } else {
            val stripped = wsUrl.replace(Regex("""/models/[^/:]+:(generateContent|streamGenerateContent)$"""), "")
            val versionMatch = Regex("""/(v1alpha|v1beta|v1)(?:/|$)""").find(stripped)
            val version = versionMatch?.groupValues?.get(1) ?: "v1beta"
            val parsed = URI(stripped)
            val portPart = if (parsed.port > 0) ":${parsed.port}" else ""
            "${parsed.scheme}://${parsed.host}$portPart/ws/google.ai.generativelanguage.$version.GenerativeService.BidiGenerateContent"
        }
        val key = apiKey.trim()
        return if (key.isNotEmpty() && !baseEndpoint.contains("key=")) {
            val sep = if (baseEndpoint.contains("?")) "&" else "?"
            "$baseEndpoint${sep}key=${URLEncoder.encode(key, "UTF-8")}"
        } else {
            baseEndpoint
        }
    }

    internal fun buildOpenAiRealtimeWsUrl(baseUrl: String, modelName: String): String {
        val wsUrl = toWsScheme(baseUrl.trim().trimEnd('/'))
            .removeSuffix("/chat/completions")
        val endpoint = if (wsUrl.contains("/realtime", ignoreCase = true)) {
            wsUrl
        } else {
            "$wsUrl/realtime"
        }
        val model = modelName.trim()
        return if (model.isNotEmpty() && !endpoint.contains("model=")) {
            val sep = if (endpoint.contains("?")) "&" else "?"
            "$endpoint${sep}model=${URLEncoder.encode(model, "UTF-8")}"
        } else {
            endpoint
        }
    }

    internal fun buildCustomWsUrl(baseUrl: String): String {
        return toWsScheme(baseUrl.trim())
    }

    private fun toWsScheme(url: String): String {
        return when {
            url.startsWith("wss://", ignoreCase = true) -> url
            url.startsWith("ws://", ignoreCase = true) -> url
            url.startsWith("https://", ignoreCase = true) -> "wss://" + url.substring(8)
            url.startsWith("http://", ignoreCase = true) -> "ws://" + url.substring(7)
            else -> url
        }
    }

    private fun toHttpSchemeForOkHttp(wsUrl: String): String {
        return when {
            wsUrl.startsWith("wss://", ignoreCase = true) -> "https://" + wsUrl.substring(6)
            wsUrl.startsWith("ws://", ignoreCase = true) -> "http://" + wsUrl.substring(5)
            else -> wsUrl
        }
    }

    private suspend fun executeGeminiLive(
        config: AgentConfig,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
        started: Long,
        useAudioTranscriptionFallback: Boolean = false
    ): AiResponse {
        val wsUrl = buildGeminiLiveWsUrl(config.baseUrl, config.apiKey)
        val okUrl = toHttpSchemeForOkHttp(wsUrl)
        val reqBuilder = Request.Builder().url(okUrl)
        if (config.apiKey.isNotBlank()) {
            reqBuilder.header("x-goog-api-key", config.apiKey.trim())
        }
        val rawModel = config.modelName.trim()
        val normalizedModel = if (rawModel.startsWith("models/")) rawModel else "models/$rawModel"

        val setupPayload = buildMap<String, Any> {
            val genConfig = buildMap<String, Any> {
                put("responseModalities", listOf(if (useAudioTranscriptionFallback) "AUDIO" else "TEXT"))
                put("temperature", 0.1)
            }
            put(
                "setup",
                buildMap<String, Any> {
                    put("model", normalizedModel)
                    put("generationConfig", genConfig)
                    if (useAudioTranscriptionFallback) {
                        put("outputAudioTranscription", emptyMap<String, Any>())
                    }
                    if (systemPrompt.isNotBlank()) {
                        put(
                            "systemInstruction",
                            mapOf("parts" to listOf(mapOf("text" to systemPrompt)))
                        )
                    }
                }
            )
        }

        val userParts = buildList<Map<String, Any>> {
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
        val clientContentPayload = mapOf(
            "clientContent" to mapOf(
                "turns" to listOf(
                    mapOf("role" to "user", "parts" to userParts)
                ),
                "turnComplete" to true
            )
        )

        val attempt = runSingleTurnSocket(
            request = reqBuilder.build(),
            apiKey = config.apiKey,
            started = started,
            onOpen = { ws ->
                ws.send(mapAdapter.toJson(setupPayload))
            },
            onMessage = { ws, rawText, state ->
                val map = runCatching { mapAdapter.fromJson(rawText) }.getOrNull()
                if (map == null) return@runSingleTurnSocket null
                extractJsonError(map)?.let { err ->
                    return@runSingleTurnSocket AiResponse.Failure(
                        sanitizeError(err, config.apiKey),
                        System.currentTimeMillis() - started
                    )
                }
                if (map.containsKey("setupComplete") && !state.turnSent.getAndSet(true)) {
                    ws.send(mapAdapter.toJson(clientContentPayload))
                    return@runSingleTurnSocket null
                }
                val serverContent = map["serverContent"] as? Map<*, *> ?: return@runSingleTurnSocket null
                val modelTurn = serverContent["modelTurn"] as? Map<*, *>
                val parts = modelTurn?.get("parts") as? List<*>
                if (!parts.isNullOrEmpty()) {
                    val nonThought = parts.filter { (it as? Map<*, *>)?.get("thought") != true }
                    for (part in nonThought) {
                        val t = (part as? Map<*, *>)?.get("text")?.toString()
                        if (!t.isNullOrEmpty()) {
                            state.textBuffer.append(t)
                        }
                    }
                }
                val outTrans = (serverContent["outputTranscription"] as? Map<*, *>)?.get("text")?.toString()
                if (!outTrans.isNullOrEmpty()) {
                    state.transcriptBuffer.append(outTrans)
                }
                val turnDone = serverContent["turnComplete"] == true
                if (turnDone) {
                    val final = state.bestText()
                    if (final != null) {
                        AiResponse.Success(final, System.currentTimeMillis() - started)
                    } else {
                        AiResponse.Failure(
                            "Gemini Live returned an empty turn.",
                            System.currentTimeMillis() - started
                        )
                    }
                } else {
                    null
                }
            }
        )

        if (attempt is AiResponse.Failure && !useAudioTranscriptionFallback &&
            shouldRetryGeminiAudioModality(attempt.message)
        ) {
            return executeGeminiLive(
                config = config,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                imageBase64Jpeg = imageBase64Jpeg,
                started = started,
                useAudioTranscriptionFallback = true
            )
        }
        return attempt
    }

    private fun shouldRetryGeminiAudioModality(message: String): Boolean {
        val lower = message.lowercase()
        return lower.contains("modalit") ||
            (lower.contains("audio") && (lower.contains("text") || lower.contains("not support")))
    }

    private suspend fun executeOpenAiRealtime(
        config: AgentConfig,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
        maxTokens: Int,
        started: Long,
        useGaSchema: Boolean = false
    ): AiResponse {
        val wsUrl = buildOpenAiRealtimeWsUrl(config.baseUrl, config.modelName)
        val okUrl = toHttpSchemeForOkHttp(wsUrl)
        val reqBuilder = Request.Builder().url(okUrl)
        if (config.apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${config.apiKey.trim()}")
        }
        if (!useGaSchema) {
            reqBuilder.header("OpenAI-Beta", "realtime=v1")
        }

        val sessionConfig = if (useGaSchema) {
            buildMap<String, Any> {
                put("type", "realtime")
                put("output_modalities", listOf("text"))
                if (systemPrompt.isNotBlank()) put("instructions", systemPrompt)
            }
        } else {
            buildMap<String, Any> {
                put("modalities", listOf("text"))
                if (systemPrompt.isNotBlank()) put("instructions", systemPrompt)
                put("temperature", 0.1)
                put("max_response_output_tokens", maxTokens.coerceAtLeast(128))
            }
        }
        val sessionUpdate = mapOf(
            "type" to "session.update",
            "session" to sessionConfig
        )

        val userContent = buildList<Map<String, Any>> {
            add(mapOf("type" to "input_text", "text" to userPrompt))
            if (!imageBase64Jpeg.isNullOrBlank()) {
                add(
                    mapOf(
                        "type" to "input_image",
                        "image_url" to "data:image/jpeg;base64,$imageBase64Jpeg"
                    )
                )
            }
        }
        val itemCreate = mapOf(
            "type" to "conversation.item.create",
            "item" to mapOf(
                "type" to "message",
                "role" to "user",
                "content" to userContent
            )
        )
        val responseCreate = mapOf("type" to "response.create")

        val attempt = runSingleTurnSocket(
            request = reqBuilder.build(),
            apiKey = config.apiKey,
            started = started,
            onOpen = { ws ->
                ws.send(mapAdapter.toJson(sessionUpdate))
            },
            onMessage = { ws, rawText, state ->
                val map = runCatching { mapAdapter.fromJson(rawText) }.getOrNull()
                    ?: return@runSingleTurnSocket null
                val type = map["type"]?.toString().orEmpty()
                when (type) {
                    "error" -> {
                        val errMsg = extractJsonError(map) ?: "Realtime WebSocket error."
                        AiResponse.Failure(
                            sanitizeError(errMsg, config.apiKey),
                            System.currentTimeMillis() - started
                        )
                    }
                    "session.updated" -> {
                        if (!state.turnSent.getAndSet(true)) {
                            ws.send(mapAdapter.toJson(itemCreate))
                            ws.send(mapAdapter.toJson(responseCreate))
                        }
                        null
                    }
                    "response.text.delta", "response.output_text.delta" -> {
                        map["delta"]?.toString()?.let { state.textBuffer.append(it) }
                        null
                    }
                    "response.audio_transcript.delta", "response.output_audio_transcript.delta" -> {
                        map["delta"]?.toString()?.let { state.transcriptBuffer.append(it) }
                        null
                    }
                    "response.text.done", "response.output_text.done" -> {
                        if (state.textBuffer.isEmpty()) {
                            map["text"]?.toString()?.let { state.textBuffer.append(it) }
                        }
                        null
                    }
                    "response.done" -> {
                        val respObj = map["response"] as? Map<*, *>
                        val status = respObj?.get("status")?.toString().orEmpty()
                        if (status.equals("failed", ignoreCase = true)) {
                            val details = respObj?.get("status_details") as? Map<*, *>
                            val err = extractJsonError(details) ?: "Realtime response failed."
                            return@runSingleTurnSocket AiResponse.Failure(
                                sanitizeError(err, config.apiKey),
                                System.currentTimeMillis() - started
                            )
                        }
                        val fallbackText = extractOpenAiRealtimeResponseText(respObj)
                        if (state.textBuffer.isEmpty() && !fallbackText.isNullOrBlank()) {
                            state.textBuffer.append(fallbackText)
                        }
                        val final = state.bestText()
                        if (final != null) {
                            AiResponse.Success(final, System.currentTimeMillis() - started)
                        } else {
                            AiResponse.Failure(
                                "Realtime endpoint returned empty response.",
                                System.currentTimeMillis() - started
                            )
                        }
                    }
                    else -> null
                }
            }
        )

        if (attempt is AiResponse.Failure && !useGaSchema &&
            shouldRetryOpenAiGaSchema(attempt.message)
        ) {
            return executeOpenAiRealtime(
                config = config,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                imageBase64Jpeg = imageBase64Jpeg,
                maxTokens = maxTokens,
                started = started,
                useGaSchema = true
            )
        }
        return attempt
    }

    private fun shouldRetryOpenAiGaSchema(message: String): Boolean {
        val lower = message.lowercase()
        return lower.contains("output_modalities") ||
            lower.contains("session.type") ||
            lower.contains("openai-beta") ||
            lower.contains("unknown parameter")
    }

    private suspend fun executeCustomWs(
        config: AgentConfig,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
        maxTokens: Int,
        started: Long,
        isPingTest: Boolean = false
    ): AiResponse {
        val wsUrl = buildCustomWsUrl(config.baseUrl)
        val okUrl = toHttpSchemeForOkHttp(wsUrl)
        val reqBuilder = Request.Builder().url(okUrl)
        if (config.apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${config.apiKey.trim()}")
        }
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
        val payload = buildMap<String, Any> {
            val model = config.modelName.trim()
            if (model.isNotEmpty()) put("model", model)
            if (systemPrompt.isNotBlank()) put("system", systemPrompt)
            put(
                "messages",
                buildList {
                    if (systemPrompt.isNotBlank()) {
                        add(mapOf("role" to "system", "content" to systemPrompt))
                    }
                    add(mapOf("role" to "user", "content" to userContent))
                }
            )
            put("temperature", 0.1)
            put("max_tokens", maxTokens)
            put("stream", false)
        }

        return runSingleTurnSocket(
            request = reqBuilder.build(),
            apiKey = config.apiKey,
            started = started,
            onOpen = { ws ->
                ws.send(mapAdapter.toJson(payload))
            },
            onMessage = { _, rawText, state ->
                val map = runCatching { mapAdapter.fromJson(rawText) }.getOrNull()
                if (map == null) {
                    if (rawText.isNotBlank() || state.textBuffer.isNotEmpty()) {
                        state.textBuffer.append(rawText)
                        val buffered = state.textBuffer.toString().trim()
                        if (buffered.isNotEmpty() && !looksLikeIncompletePayload(buffered)) {
                            return@runSingleTurnSocket AiResponse.Success(
                                buffered,
                                System.currentTimeMillis() - started
                            )
                        }
                    }
                    return@runSingleTurnSocket null
                }
                extractJsonError(map)?.let { err ->
                    return@runSingleTurnSocket AiResponse.Failure(
                        sanitizeError(err, config.apiKey),
                        System.currentTimeMillis() - started
                    )
                }
                if (isControlOrHandshakeFrame(map)) {
                    return@runSingleTurnSocket null
                }
                if (state.textBuffer.isEmpty() && isDirectAgentJsonPayload(map, allowStatus = isPingTest)) {
                    return@runSingleTurnSocket AiResponse.Success(
                        rawText.trim(),
                        System.currentTimeMillis() - started
                    )
                }
                val chunk = extractUniversalTextChunk(map)
                if (!chunk.isNullOrEmpty()) {
                    state.textBuffer.append(chunk)
                }
                if (isUniversalDoneSignal(map)) {
                    val final = state.bestText()
                    val explicitDone = isExplicitDoneSignal(map)
                    if (!explicitDone && final != null && looksLikeIncompletePayload(final)) {
                        return@runSingleTurnSocket null
                    }
                    if (final != null) {
                        AiResponse.Success(final, System.currentTimeMillis() - started)
                    } else {
                        AiResponse.Failure(
                            "WebSocket endpoint returned empty content.",
                            System.currentTimeMillis() - started
                        )
                    }
                } else {
                    null
                }
            }
        )
    }

    private class SocketState {
        val textBuffer = StringBuilder()
        val transcriptBuffer = StringBuilder()
        val turnSent = AtomicBoolean(false)

        fun bestText(): String? {
            return textBuffer.toString().trim().takeIf { it.isNotEmpty() }
                ?: transcriptBuffer.toString().trim().takeIf { it.isNotEmpty() }
        }
    }

    private suspend fun runSingleTurnSocket(
        request: Request,
        apiKey: String,
        started: Long,
        onOpen: (WebSocket) -> Unit,
        onMessage: (WebSocket, String, SocketState) -> AiResponse?
    ): AiResponse {
        return kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            val finished = AtomicBoolean(false)
            val state = SocketState()
            var activeSocket: WebSocket? = null

            fun finish(
                response: AiResponse,
                socket: WebSocket? = activeSocket,
                cancelSocket: Boolean = false
            ) {
                if (finished.compareAndSet(false, true)) {
                    try {
                        if (cancelSocket) {
                            socket?.cancel()
                        } else {
                            socket?.close(1000, "done")
                        }
                    } catch (_: Exception) {
                    }
                    if (cont.isActive) {
                        cont.resumeWith(Result.success(response))
                    }
                }
            }

            cont.invokeOnCancellation {
                finished.set(true)
                try {
                    activeSocket?.cancel()
                } catch (_: Exception) {
                }
            }

            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (finished.get()) {
                        webSocket.cancel()
                        return
                    }
                    try {
                        onOpen(webSocket)
                    } catch (e: Exception) {
                        finish(
                            AiResponse.Failure(
                                "WebSocket send failed: ${sanitizeError(e.message, apiKey)}",
                                System.currentTimeMillis() - started
                            ),
                            socket = webSocket,
                            cancelSocket = true
                        )
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (finished.get()) return
                    val result = try {
                        onMessage(webSocket, text, state)
                    } catch (e: Exception) {
                        AiResponse.Failure(
                            "WebSocket parse error: ${sanitizeError(e.message, apiKey)}",
                            System.currentTimeMillis() - started
                        )
                    }
                    if (result != null) {
                        finish(
                            response = result,
                            socket = webSocket,
                            cancelSocket = result is AiResponse.Failure
                        )
                    }
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    onMessage(webSocket, bytes.utf8())
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    if (finished.get()) return
                    val final = state.bestText()
                    if (final != null && code == 1000) {
                        finish(
                            AiResponse.Success(final, System.currentTimeMillis() - started),
                            socket = webSocket,
                            cancelSocket = false
                        )
                    } else {
                        val cleanReason = sanitizeError(reason.ifBlank { null }, apiKey)
                        val msg = if (reason.isNotBlank()) {
                            "WebSocket closed ($code): $cleanReason"
                        } else {
                            "WebSocket closed ($code)."
                        }
                        finish(
                            AiResponse.Failure(msg, System.currentTimeMillis() - started),
                            socket = webSocket,
                            cancelSocket = code != 1000
                        )
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (finished.get()) return
                    val final = state.bestText()
                    if (final != null && code == 1000) {
                        finish(
                            AiResponse.Success(final, System.currentTimeMillis() - started),
                            socket = webSocket,
                            cancelSocket = true
                        )
                    } else {
                        val msg = if (reason.isNotBlank()) {
                            "WebSocket closed ($code): ${sanitizeError(reason, apiKey)}"
                        } else {
                            "WebSocket closed ($code) with empty response."
                        }
                        finish(
                            AiResponse.Failure(msg, System.currentTimeMillis() - started),
                            socket = webSocket,
                            cancelSocket = true
                        )
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (finished.get()) return
                    val httpCode = response?.code
                    val detail = sanitizeError(
                        t.message ?: response?.message ?: "connection failed",
                        apiKey
                    )
                    val msg = if (httpCode != null) {
                        "WebSocket HTTP $httpCode: $detail"
                    } else {
                        "WebSocket error: $detail"
                    }
                    finish(
                        AiResponse.Failure(msg, System.currentTimeMillis() - started),
                        socket = webSocket,
                        cancelSocket = true
                    )
                }
            }

            activeSocket = wsClient.newWebSocket(request, listener)
        }
    }

    private fun extractJsonError(map: Map<*, *>?): String? {
        if (map == null) return null
        val err = map["error"] ?: return null
        return when (err) {
            is Map<*, *> -> err["message"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: err["code"]?.toString()?.trim()
            is String -> err.trim().takeIf { it.isNotEmpty() }
            else -> err.toString().trim().takeIf { it.isNotEmpty() }
        }
    }

    private fun extractOpenAiRealtimeResponseText(respObj: Map<*, *>?): String? {
        val output = respObj?.get("output") as? List<*> ?: return null
        val sb = StringBuilder()
        for (item in output) {
            val content = (item as? Map<*, *>)?.get("content") as? List<*> ?: continue
            for (part in content) {
                val p = part as? Map<*, *> ?: continue
                val t = p["text"]?.toString() ?: p["transcript"]?.toString()
                if (!t.isNullOrEmpty()) sb.append(t)
            }
        }
        return sb.toString().trim().takeIf { it.isNotEmpty() }
    }

    internal fun extractUniversalTextChunk(map: Map<String, Any?>): String? {
        // OpenAI choices (message or delta)
        val choices = map["choices"] as? List<*>
        if (!choices.isNullOrEmpty()) {
            val first = choices.firstOrNull() as? Map<*, *>
            val msg = (first?.get("message") ?: first?.get("delta")) as? Map<*, *>
            val content = msg?.get("content")
            when (content) {
                is String -> if (content.isNotEmpty()) return content
                is List<*> -> {
                    val joined = extractNonThinkingListText(content)
                    if (joined.isNotEmpty()) return joined
                }
            }
            (first?.get("text")?.toString())?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        // Gemini REST/Live style (skip internal thinking parts)
        val candidates = map["candidates"] as? List<*>
        if (!candidates.isNullOrEmpty()) {
            val parts = ((candidates.firstOrNull() as? Map<*, *>)?.get("content") as? Map<*, *>)?.get("parts") as? List<*>
            val joined = parts
                ?.filter { (it as? Map<*, *>)?.get("thought") != true }
                ?.mapNotNull { (it as? Map<*, *>)?.get("text")?.toString() }
                ?.joinToString("")
            if (!joined.isNullOrEmpty()) return joined
        }
        val serverContent = map["serverContent"] as? Map<*, *>
        if (serverContent != null) {
            val parts = (serverContent["modelTurn"] as? Map<*, *>)?.get("parts") as? List<*>
            val joined = parts
                ?.filter { (it as? Map<*, *>)?.get("thought") != true }
                ?.mapNotNull { (it as? Map<*, *>)?.get("text")?.toString() }
                ?.joinToString("")
            if (!joined.isNullOrEmpty()) return joined
            (serverContent["outputTranscription"] as? Map<*, *>)?.get("text")?.toString()
                ?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        // Anthropic / generic delta/content
        (map["delta"] as? Map<*, *>)?.get("text")?.toString()?.takeIf { it.isNotEmpty() }?.let { return it }
        if (map["delta"] is String) {
            val d = map["delta"] as String
            if (d.isNotEmpty()) return d
        }
        val contentList = map["content"] as? List<*>
        if (!contentList.isNullOrEmpty()) {
            val joined = extractNonThinkingListText(contentList)
            if (joined.isNotEmpty()) return joined
        }
        for (key in listOf("output_text", "text", "response", "content", "message")) {
            val v = map[key]
            if (v is String && v.isNotEmpty()) return v
        }
        return null
    }

    internal fun isExplicitDoneSignal(map: Map<String, Any?>): Boolean {
        if (map["done"] == true || map["is_final"] == true || map["final"] == true) return true
        val type = map["type"]?.toString()?.lowercase().orEmpty()
        if (type == "done" || type == "complete" || type == "completed" ||
            type == "response.done" || type == "message_stop" || type == "turn_complete"
        ) {
            return true
        }
        val serverContent = map["serverContent"] as? Map<*, *>
        if (serverContent?.get("turnComplete") == true) {
            return true
        }
        val choices = map["choices"] as? List<*>
        if (!choices.isNullOrEmpty()) {
            val first = choices.firstOrNull() as? Map<*, *>
            val finish = first?.get("finish_reason")
            if (finish != null && finish.toString().isNotBlank() && finish.toString() != "null") {
                return true
            }
            if (first?.containsKey("message") == true) return true
        }
        val candidates = map["candidates"] as? List<*>
        if (!candidates.isNullOrEmpty()) {
            val finish = (candidates.firstOrNull() as? Map<*, *>)?.get("finishReason")
            if (finish != null && finish.toString().isNotBlank() && finish.toString() != "null") {
                return true
            }
        }
        return false
    }

    internal fun isUniversalDoneSignal(map: Map<String, Any?>): Boolean {
        if (isExplicitDoneSignal(map)) return true
        for (key in listOf("output_text", "response", "text", "message")) {
            if (map[key] is String && !map.containsKey("delta")) return true
        }
        return false
    }

    private fun looksLikeIncompletePayload(buffered: String): Boolean {
        val fenceCount = "```".toRegex().findAll(buffered).count()
        val hasUnclosedFence = fenceCount % 2 == 1
        return hasUnclosedFence ||
            (buffered.contains("{") && ActionJsonParser.extractJsonObject(buffered) == null) ||
            (buffered.startsWith("[") && !buffered.endsWith("]"))
    }

    private fun extractNonThinkingListText(items: List<*>): String {
        return items.mapNotNull { item ->
            val part = item as? Map<*, *> ?: return@mapNotNull null
            val partType = part["type"]?.toString()?.trim()?.lowercase().orEmpty()
            if (part["thought"] == true || partType in THINKING_PART_TYPES) {
                null
            } else {
                part["text"]?.toString()
            }
        }.joinToString("")
    }

    internal fun isControlOrHandshakeFrame(map: Map<String, Any?>): Boolean {
        if (map.containsKey("action") || map.containsKey("choices") ||
            map.containsKey("candidates") || map.containsKey("serverContent") ||
            map.containsKey("delta") || map.containsKey("output_text")
        ) {
            return false
        }
        val frameType = (map["type"] ?: map["event"])?.toString()?.trim()?.lowercase().orEmpty()
        if (frameType in CONTROL_EVENT_TYPES) return true
        val status = map["status"]?.toString()?.trim()?.lowercase().orEmpty()
        return status in CONTROL_STATUS_VALUES
    }

    internal fun isDirectAgentJsonPayload(map: Map<String, Any?>, allowStatus: Boolean = false): Boolean {
        val hasEnvelope = map.containsKey("choices") ||
            map.containsKey("candidates") ||
            map.containsKey("serverContent") ||
            map.containsKey("setupComplete") ||
            map.containsKey("delta") ||
            map.containsKey("error")
        if (hasEnvelope) return false
        return map.containsKey("action") || (allowStatus && map.containsKey("status"))
    }

    private fun sanitizeError(raw: String?, apiKey: String): String {
        val base = raw?.take(220)?.trim().orEmpty().ifEmpty { "unexpected error" }
        val key = apiKey.trim()
        if (key.length < 6) return base
        val encoded = runCatching { URLEncoder.encode(key, "UTF-8") }.getOrDefault("")
        val redacted = base.replace(key, "[REDACTED]")
        return if (encoded.length >= 6) redacted.replace(encoded, "[REDACTED]") else redacted
    }

    companion object {
        private const val WS_TIMEOUT_MS = 60_000L
        private const val WS_JSON_REMINDER =
            "IMPORTANT: Respond with ONLY one raw JSON action object starting with { and ending with }. No conversational text or markdown."
        private val CONTROL_EVENT_TYPES = setOf(
            "ready", "connected", "welcome", "ack", "pong", "ping",
            "heartbeat", "status", "info", "started", "thinking",
            "session.created", "session.updated", "setup_complete",
            "message_start", "content_block_start", "content_block_stop",
            "response.created", "response.in_progress"
        )
        private val CONTROL_STATUS_VALUES = setOf(
            "connected", "ready", "accepted", "processing", "started", "thinking", "queued"
        )
        private val THINKING_PART_TYPES = setOf("thinking", "reasoning", "thought")
    }
}
