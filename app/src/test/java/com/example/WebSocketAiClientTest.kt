package com.example

import com.example.model.AgentConfig
import com.example.model.EndpointPreset
import com.example.model.ProviderFormat
import com.example.network.ByokAiClient
import com.example.network.EmbeddingResult
import com.example.network.TestConnectionResult
import com.example.network.WebSocketAiClient
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSocketAiClientTest {

    private val wsClient = WebSocketAiClient(OkHttpClient())
    private val aiClient = ByokAiClient(OkHttpClient())

    @Test
    fun geminiLiveUrlConvertsHttpsBaseAndAppendsKey() {
        val url = wsClient.buildGeminiLiveWsUrl(
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            apiKey = "AIzaTestKey123"
        )
        assertEquals(
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=AIzaTestKey123",
            url
        )
    }

    @Test
    fun geminiLiveUrlPreservesExplicitBidiEndpointAndAlphaVersion() {
        val raw = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent"
        val url = wsClient.buildGeminiLiveWsUrl(raw, "myKey")
        assertEquals("$raw?key=myKey", url)
    }

    @Test
    fun geminiLiveUrlDoesNotDuplicateExistingKeyParam() {
        val raw = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=existing"
        val url = wsClient.buildGeminiLiveWsUrl(raw, "ignored")
        assertEquals(raw, url)
    }

    @Test
    fun openAiRealtimeUrlConvertsHttpsAndAddsModel() {
        val url = wsClient.buildOpenAiRealtimeWsUrl(
            baseUrl = "https://api.openai.com/v1",
            modelName = "gpt-4o-realtime-preview"
        )
        assertEquals(
            "wss://api.openai.com/v1/realtime?model=gpt-4o-realtime-preview",
            url
        )
    }

    @Test
    fun openAiRealtimeUrlPreservesExistingRealtimePath() {
        val url = wsClient.buildOpenAiRealtimeWsUrl(
            baseUrl = "wss://example.com/v1/realtime?model=custom-rt",
            modelName = "other"
        )
        assertEquals("wss://example.com/v1/realtime?model=custom-rt", url)
    }

    @Test
    fun customWsUrlConvertsHttpSchemesToWsSchemes() {
        assertEquals("wss://api.example.com/ws", wsClient.buildCustomWsUrl("https://api.example.com/ws"))
        assertEquals("ws://10.0.2.2:8080/ws", wsClient.buildCustomWsUrl("http://10.0.2.2:8080/ws"))
        assertEquals("wss://api.example.com/ws", wsClient.buildCustomWsUrl("wss://api.example.com/ws"))
    }

    @Test
    fun validateRejectsRestFormatWithWssUrl() = runTest {
        val cfg = AgentConfig(
            providerFormat = ProviderFormat.GEMINI_NATIVE,
            baseUrl = "wss://generativelanguage.googleapis.com/v1beta",
            apiKey = "test-key",
            modelName = "gemini-3.5-flash-lite"
        )
        val result = aiClient.testConnection(cfg)
        assertTrue(result is TestConnectionResult.Failure)
        assertTrue((result as TestConnectionResult.Failure).message.contains("https://"))
    }

    @Test
    fun validateRejectsWsEndpointWithoutHost() = runTest {
        val cfg = AgentConfig(
            providerFormat = ProviderFormat.CUSTOM_WS,
            baseUrl = "wss://",
            apiKey = "test-key",
            modelName = ""
        )
        val result = aiClient.testConnection(cfg)
        assertTrue(result is TestConnectionResult.Failure)
        assertTrue((result as TestConnectionResult.Failure).message.contains("invalid", ignoreCase = true))
    }

    @Test
    fun validateRequiresApiKeyForRemoteWs() = runTest {
        val cfg = AgentConfig(
            providerFormat = ProviderFormat.GEMINI_LIVE_WS,
            baseUrl = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent",
            apiKey = "",
            modelName = "gemini-4-live"
        )
        val result = aiClient.testConnection(cfg)
        assertTrue(result is TestConnectionResult.Failure)
        assertTrue((result as TestConnectionResult.Failure).message.contains("API key", ignoreCase = true))
    }

    @Test
    fun embeddingsGracefullySkippedInWebSocketModes() = runTest {
        val wsFormats = listOf(
            ProviderFormat.GEMINI_LIVE_WS,
            ProviderFormat.OPENAI_REALTIME_WS,
            ProviderFormat.CUSTOM_WS
        )
        for (format in wsFormats) {
            val cfg = AgentConfig(
                providerFormat = format,
                baseUrl = "wss://example.com/ws",
                apiKey = "secret-key",
                modelName = "some-model"
            )
            val result = aiClient.requestEmbedding(cfg, "hello")
            assertTrue(result is EmbeddingResult.Unsupported)
        }
    }

    @Test
    fun presetsIncludeWebSocketOptionsAndSignaturesDifferByFormat() {
        assertTrue(EndpointPreset.ALL.any { it.format == ProviderFormat.GEMINI_LIVE_WS })
        assertTrue(EndpointPreset.ALL.any { it.format == ProviderFormat.OPENAI_REALTIME_WS })
        assertTrue(EndpointPreset.ALL.any { it.format == ProviderFormat.CUSTOM_WS })
        assertFalse(ProviderFormat.OPENAI_COMPATIBLE.isWebSocket)
        assertTrue(ProviderFormat.CUSTOM_WS.isWebSocket)

        val restCfg = AgentConfig(
            providerFormat = ProviderFormat.GEMINI_NATIVE,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            apiKey = "abc",
            modelName = "gemini-4-live"
        )
        val wsCfg = restCfg.copy(providerFormat = ProviderFormat.GEMINI_LIVE_WS)
        assertNotEquals(restCfg.credentialSignature(), wsCfg.credentialSignature())
    }

    @Test
    fun isReadyToRunAllowsBlankModelOnlyForCustomWs() {
        val customBase = AgentConfig(
            providerFormat = ProviderFormat.CUSTOM_WS,
            baseUrl = "ws://10.0.2.2:8080/ws",
            apiKey = "",
            modelName = "",
            isVerified = true
        )
        val customReady = customBase.copy(lastVerifiedSignature = customBase.credentialSignature())
        assertTrue(customReady.isReadyToRun())

        val geminiBase = customBase.copy(
            providerFormat = ProviderFormat.GEMINI_LIVE_WS,
            baseUrl = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent",
            apiKey = "test-key"
        )
        val geminiMissingModel = geminiBase.copy(lastVerifiedSignature = geminiBase.credentialSignature())
        assertFalse(geminiMissingModel.isReadyToRun())
    }

    @Test
    fun customWsPreservesDirectActionJsonAndSkipsThoughtParts() {
        val typeActionPayload = mapOf<String, Any?>(
            "action" to "type",
            "text" to "hello world",
            "reason" to "Type greeting"
        )
        assertTrue(wsClient.isDirectAgentJsonPayload(typeActionPayload))

        val smsActionPayload = mapOf<String, Any?>(
            "action" to "send_sms",
            "message" to "On my way"
        )
        assertTrue(wsClient.isDirectAgentJsonPayload(smsActionPayload))

        val geminiWithThought = mapOf<String, Any?>(
            "candidates" to listOf(
                mapOf(
                    "content" to mapOf(
                        "parts" to listOf(
                            mapOf("thought" to true, "text" to "internal reasoning"),
                            mapOf("text" to """{"action":"back"}""")
                        )
                    )
                )
            )
        )
        assertEquals("""{"action":"back"}""", wsClient.extractUniversalTextChunk(geminiWithThought))
        assertFalse(wsClient.isUniversalDoneSignal(geminiWithThought))

        val geminiDone = mapOf<String, Any?>(
            "candidates" to listOf(
                mapOf("finishReason" to "STOP")
            )
        )
        assertTrue(wsClient.isUniversalDoneSignal(geminiDone))

        val liveWithThought = mapOf<String, Any?>(
            "serverContent" to mapOf(
                "modelTurn" to mapOf(
                    "parts" to listOf(
                        mapOf("thought" to true, "text" to "let me think"),
                        mapOf("text" to """{"action":"home"}""")
                    )
                )
            )
        )
        assertEquals("""{"action":"home"}""", wsClient.extractUniversalTextChunk(liveWithThought))
    }

    @Test
    fun actionJsonParserHandlesFallbackFenceAndRejectsNonFiniteCoords() {
        val raw = """
            Note:
            ```
            not json here
            ```
            {"action":"tap","x":240,"y":680,"reason":"Tap button"}
        """.trimIndent()
        val parsed = com.example.network.ActionJsonParser.parse(raw, 1080, 2400)
        assertTrue(parsed is com.example.network.ParseResult.Success)
        val tap = (parsed as com.example.network.ParseResult.Success).action as com.example.model.AgentAction.Tap
        assertEquals(240, tap.x)
        assertEquals(680, tap.y)

        assertTrue(
            com.example.network.ActionJsonParser.parse(
                """{"action":"tap","x":"NaN","y":"Infinity"}""",
                1080,
                2400
            ) is com.example.network.ParseResult.Failure
        )
    }

    @Test
    fun openAiListContentSkipsThinkingBlocks() = runTest {
        val mockHttp = OkHttpClient.Builder().addInterceptor { chain ->
            okhttp3.Response.Builder()
                .request(chain.request())
                .protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(
                    okhttp3.ResponseBody.create(
                        null,
                        """{"choices":[{"message":{"content":[{"type":"thinking","text":"secret"},{"type":"text","text":"{\"action\":\"home\"}"}]}}]}"""
                    )
                )
                .build()
        }.build()
        val client = ByokAiClient(mockHttp)
        val cfg = AgentConfig(
            providerFormat = ProviderFormat.OPENAI_COMPATIBLE,
            baseUrl = "https://api.openai.com/v1",
            apiKey = "test-key",
            modelName = "gpt-4o"
        )
        val res = client.requestAction(cfg, "sys", "usr", null)
        assertTrue(res is com.example.network.AiResponse.Success)
        assertEquals("""{"action":"home"}""", (res as com.example.network.AiResponse.Success).rawText)
    }

    @Test
    fun customWsSkipsControlAndHandshakeFrames() {
        assertTrue(wsClient.isControlOrHandshakeFrame(mapOf("type" to "ready", "message" to "Connected")))
        assertTrue(wsClient.isControlOrHandshakeFrame(mapOf("status" to "connected")))
        assertFalse(wsClient.isControlOrHandshakeFrame(mapOf("action" to "tap", "x" to 1, "y" to 2)))
        assertFalse(wsClient.isControlOrHandshakeFrame(mapOf("choices" to listOf<Any>())))
    }

    @Test
    fun directAgentPayloadAllowsStatusOnlyForPing() {
        assertFalse(wsClient.isDirectAgentJsonPayload(mapOf("status" to "ok"), allowStatus = false))
        assertTrue(wsClient.isDirectAgentJsonPayload(mapOf("status" to "ok"), allowStatus = true))
        assertTrue(wsClient.isDirectAgentJsonPayload(mapOf("action" to "back"), allowStatus = false))
        assertTrue(wsClient.isDirectAgentJsonPayload(mapOf("action" to "back"), allowStatus = true))
    }

    @Test
    fun actionJsonParserIncludesPreviewWhenJsonMissingOrInvalid() {
        val missing = com.example.network.ActionJsonParser.parse("Sure, I will open it!", 1080, 2400)
        assertTrue(missing is com.example.network.ParseResult.Failure)
        assertTrue((missing as com.example.network.ParseResult.Failure).error.contains("Sure, I will open it!"))

        val malformed = com.example.network.ActionJsonParser.parse(
            """{"Unclear input and empty screen."}""",
            1080,
            2400
        )
        assertTrue(malformed is com.example.network.ParseResult.Failure)
        val err = (malformed as com.example.network.ParseResult.Failure).error
        assertTrue(err.startsWith("Invalid JSON syntax:"))
        assertTrue(err.contains("""got: "{"Unclear input and empty screen."}""""))
    }

    @Test
    fun universalTextChunkSkipsThinkingBlocksInListContent() {
        val openAiStyle = mapOf<String, Any?>(
            "choices" to listOf(
                mapOf(
                    "message" to mapOf(
                        "content" to listOf(
                            mapOf("type" to "thinking", "text" to "internal thought"),
                            mapOf("type" to "reasoning", "text" to "more reasoning"),
                            mapOf("type" to "text", "text" to """{"action":"home"}""")
                        )
                    )
                )
            )
        )
        assertEquals("""{"action":"home"}""", wsClient.extractUniversalTextChunk(openAiStyle))

        val anthropicStyle = mapOf<String, Any?>(
            "content" to listOf(
                mapOf("type" to "thinking", "text" to "hmm"),
                mapOf("thought" to true, "text" to "secret"),
                mapOf("type" to "text", "text" to """{"action":"back"}""")
            )
        )
        assertEquals("""{"action":"back"}""", wsClient.extractUniversalTextChunk(anthropicStyle))
    }

    @Test
    fun heuristicStringDoneIsNotExplicitDoneAndStreamingEventsAreSkipped() {
        val partialChunk = mapOf<String, Any?>("text" to """{"action":""")
        assertTrue(wsClient.isUniversalDoneSignal(partialChunk))
        assertFalse(wsClient.isExplicitDoneSignal(partialChunk))
        assertTrue(wsClient.isExplicitDoneSignal(mapOf("done" to true, "text" to """{"action":"home"}""")))

        assertTrue(wsClient.isControlOrHandshakeFrame(mapOf("type" to "message_start", "message" to "starting")))
        assertTrue(wsClient.isControlOrHandshakeFrame(mapOf("type" to "response.created")))
        assertTrue(wsClient.isControlOrHandshakeFrame(mapOf("type" to "response.in_progress")))
    }
}
