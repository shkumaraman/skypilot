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
}
