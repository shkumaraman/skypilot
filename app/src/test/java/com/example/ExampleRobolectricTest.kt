package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `semantic memory vector encode and decode round trip`() {
    val input = floatArrayOf(0.125f, -0.5f, 0.0f, 1.75f)
    val encoded = com.example.network.SemanticMemoryIndex.encodeFloatArray(input)
    val decoded = com.example.network.SemanticMemoryIndex.decodeFloatArray(encoded)
    org.junit.Assert.assertNotNull(decoded)
    org.junit.Assert.assertArrayEquals(input, decoded, 1e-6f)
    org.junit.Assert.assertNull(com.example.network.SemanticMemoryIndex.decodeFloatArray("!!!"))
    val badNan = com.example.network.SemanticMemoryIndex.encodeFloatArray(floatArrayOf(Float.NaN))
    org.junit.Assert.assertNull(com.example.network.SemanticMemoryIndex.decodeFloatArray(badNan))
  }

  @Test
  fun `semantic memory fails fast on transient error and prioritizes newest docs`() = kotlinx.coroutines.runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val seenInputs = mutableListOf<String>()
    var callCount = 0
    val interceptor = okhttp3.Interceptor { chain ->
      callCount += 1
      val req = chain.request()
      val buf = okio.Buffer()
      req.body?.writeTo(buf)
      val body = buf.readUtf8()
      seenInputs.add(body)
      when {
        // Query succeeds; first doc fails with 503 -> should stop immediately (total 2 calls, not 7)
        callCount == 1 -> okhttp3.Response.Builder()
          .request(req)
          .protocol(okhttp3.Protocol.HTTP_1_1)
          .code(200)
          .message("OK")
          .body("""{"data":[{"embedding":[1.0,0.0]}]}""".toResponseBody())
          .build()
        else -> okhttp3.Response.Builder()
          .request(req)
          .protocol(okhttp3.Protocol.HTTP_1_1)
          .code(503)
          .message("Service Unavailable")
          .body("""{"error":{"message":"busy"}}""".toResponseBody())
          .build()
      }
    }
    val okClient = okhttp3.OkHttpClient.Builder().addInterceptor(interceptor).build()
    val aiClient = com.example.network.ByokAiClient(okClient)
    val index = com.example.network.SemanticMemoryIndex(context, aiClient)
    index.clear()
    val baseCfg = com.example.model.AgentConfig(
      providerFormat = com.example.model.ProviderFormat.OPENAI_COMPATIBLE,
      baseUrl = "https://api.openai.com/v1",
      apiKey = "test-key",
      modelName = "gpt-4o-mini",
      isVerified = true
    )
    val cfg = baseCfg.copy(lastVerifiedSignature = baseCfg.credentialSignature())
    val facts = listOf("oldest fact", "middle fact", "newest fact")
    val scores = index.retrieveFactScores(cfg, "find coffee", facts)
    assertTrue(scores.isEmpty())
    // Exactly 2 calls: 1 query + 1 failed doc (stopped immediately instead of retrying all 3 docs)
    org.junit.Assert.assertEquals(2, callCount)
    // Newest fact must be attempted before oldest fact
    assertTrue(seenInputs[1].contains("newest fact"))

    // Gemini HTTP 400 with API_KEY_INVALID must NOT trigger a second fallback call
    var geminiCalls = 0
    val geminiClient = com.example.network.ByokAiClient(
      okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
        geminiCalls += 1
        okhttp3.Response.Builder()
          .request(chain.request())
          .protocol(okhttp3.Protocol.HTTP_1_1)
          .code(400)
          .message("Bad Request")
          .body("""{"error":{"message":"API key not valid."}}""".toResponseBody())
          .build()
      }.build()
    )
    val gemCfg = baseCfg.copy(
      providerFormat = com.example.model.ProviderFormat.GEMINI_NATIVE,
      baseUrl = "https://generativelanguage.googleapis.com/v1beta",
      modelName = "gemini-2.5-flash"
    )
    val gemRes = geminiClient.requestEmbedding(gemCfg, "hello")
    assertTrue(gemRes is com.example.network.EmbeddingResult.Unsupported)
    org.junit.Assert.assertEquals(1, geminiCalls)
  }
}

