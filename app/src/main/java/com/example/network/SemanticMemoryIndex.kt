package com.example.network

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import com.example.model.AgentConfig
import com.example.model.RecentTaskSummary
import kotlinx.coroutines.CancellationException
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.sqrt

/**
 * Local persistent cache for BYOK API embedding vectors (cosine similarity search).
 * Stores only SHA-256 hashed text keys + Base64-encoded float arrays inside private
 * SharedPreferences so no plaintext memory notes or API keys are duplicated here.
 */
class SemanticMemoryIndex(
    context: Context,
    private val aiClient: ByokAiClient
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val vectorCache = LinkedHashMap<String, FloatArray>(64, 0.75f, true)
    private val unsupportedUntilMs = HashMap<String, Long>()

    init {
        loadFromPrefs()
    }

    suspend fun retrieveFactScores(
        config: AgentConfig,
        query: String,
        facts: List<String>
    ): Map<String, Double> {
        if (facts.isEmpty() || query.isBlank()) return emptyMap()
        return computeSimilarityScores(config, query, facts)
    }

    suspend fun retrieveRecentTaskScores(
        config: AgentConfig,
        query: String,
        tasks: List<RecentTaskSummary>
    ): Map<String, Double> {
        if (tasks.isEmpty() || query.isBlank()) return emptyMap()
        val docs = tasks.map { "${it.goal} — ${it.outcomeSummary}" }
        return computeSimilarityScores(config, query, docs)
    }

    fun clear() {
        synchronized(lock) {
            vectorCache.clear()
            unsupportedUntilMs.clear()
            prefs.edit().clear().apply()
        }
    }

    private sealed class FetchResult {
        data class Hit(val vector: FloatArray) : FetchResult()
        data object TransientStop : FetchResult()
        data object UnsupportedStop : FetchResult()
    }

    private suspend fun computeSimilarityScores(
        config: AgentConfig,
        query: String,
        candidates: List<String>
    ): Map<String, Double> {
        val providerKey = buildProviderKey(config) ?: return emptyMap()
        if (!config.isReadyToRun() || isProviderInCooldown(providerKey)) return emptyMap()

        val queryVec = when (val q = getOrFetchEmbedding(config, providerKey, query.trim())) {
            is FetchResult.Hit -> q.vector
            FetchResult.TransientStop, FetchResult.UnsupportedStop -> return emptyMap()
        }

        val scores = HashMap<String, Double>(candidates.size)
        var uncachedFetches = 0
        var stopFetching = false
        for (doc in candidates.asReversed().distinct()) {
            if (doc.isBlank()) continue
            val cached = getCachedVector(providerKey, doc)
            val vec = if (cached != null) {
                cached
            } else if (!stopFetching && uncachedFetches < MAX_FETCHES_PER_STEP) {
                uncachedFetches++
                when (val fetched = getOrFetchEmbedding(config, providerKey, doc)) {
                    is FetchResult.Hit -> fetched.vector
                    FetchResult.TransientStop -> {
                        stopFetching = true
                        continue
                    }
                    FetchResult.UnsupportedStop -> return emptyMap()
                }
            } else {
                continue
            }
            val sim = cosineSimilarity(queryVec, vec)
            if (sim > 0.0) {
                scores[doc] = sim
            }
        }
        return scores
    }

    private suspend fun getOrFetchEmbedding(
        config: AgentConfig,
        providerKey: String,
        text: String
    ): FetchResult {
        getCachedVector(providerKey, text)?.let { return FetchResult.Hit(it) }
        if (isProviderInCooldown(providerKey)) return FetchResult.UnsupportedStop
        return try {
            when (val res = aiClient.requestEmbedding(config, text)) {
                is EmbeddingResult.Success -> {
                    putCachedVector(providerKey, text, res.vector)
                    FetchResult.Hit(res.vector)
                }
                is EmbeddingResult.Unsupported -> {
                    markProviderUnsupported(providerKey)
                    FetchResult.UnsupportedStop
                }
                is EmbeddingResult.TransientError -> FetchResult.TransientStop
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            FetchResult.TransientStop
        }
    }

    private fun isProviderInCooldown(providerKey: String): Boolean {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val until = unsupportedUntilMs[providerKey] ?: return false
            if (now >= until) {
                unsupportedUntilMs.remove(providerKey)
                return false
            }
            return true
        }
    }

    private fun markProviderUnsupported(providerKey: String) {
        synchronized(lock) {
            unsupportedUntilMs[providerKey] = System.currentTimeMillis() + UNSUPPORTED_COOLDOWN_MS
        }
    }

    private fun getCachedVector(providerKey: String, text: String): FloatArray? {
        val key = buildEntryKey(providerKey, text)
        synchronized(lock) {
            return vectorCache[key]
        }
    }

    private fun putCachedVector(providerKey: String, text: String, vector: FloatArray) {
        if (vector.isEmpty()) return
        val key = buildEntryKey(providerKey, text)
        val encoded = encodeFloatArray(vector)
        synchronized(lock) {
            vectorCache[key] = vector
            val editor = prefs.edit().putString(key, encoded)
            while (vectorCache.size > MAX_ENTRIES) {
                val eldestKey = vectorCache.entries.firstOrNull()?.key ?: break
                vectorCache.remove(eldestKey)
                editor.remove(eldestKey)
            }
            editor.apply()
        }
    }

    private fun loadFromPrefs() {
        synchronized(lock) {
            val all = prefs.all
            for ((key, value) in all) {
                if (vectorCache.size >= MAX_ENTRIES) break
                val raw = value as? String ?: continue
                val vec = decodeFloatArray(raw) ?: continue
                vectorCache[key] = vec
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "skypilot_semantic_rag_cache"
        private const val MAX_ENTRIES = 80
        private const val MAX_FETCHES_PER_STEP = 6
        private const val UNSUPPORTED_COOLDOWN_MS = 15 * 60 * 1000L

        internal fun buildProviderKey(config: AgentConfig): String? {
            val host = runCatching { URI(config.baseUrl.trim()).host?.lowercase().orEmpty() }
                .getOrDefault("")
            if (host.isEmpty()) return null
            return "${config.providerFormat.name}|$host"
        }

        internal fun buildEntryKey(providerKey: String, text: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(text.trim().lowercase().toByteArray(Charsets.UTF_8))
            val hex = digest.take(12).joinToString("") { "%02x".format(it) }
            return "$providerKey|$hex"
        }

        internal fun cosineSimilarity(a: FloatArray, b: FloatArray): Double {
            if (a.isEmpty() || a.size != b.size) return 0.0
            var dot = 0.0
            var normA = 0.0
            var normB = 0.0
            for (i in a.indices) {
                val av = a[i].toDouble()
                val bv = b[i].toDouble()
                dot += av * bv
                normA += av * av
                normB += bv * bv
            }
            if (normA <= 0.0 || normB <= 0.0) return 0.0
            return (dot / (sqrt(normA) * sqrt(normB))).coerceIn(-1.0, 1.0)
        }

        internal fun encodeFloatArray(vector: FloatArray): String {
            val buffer = ByteBuffer.allocate(vector.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (v in vector) buffer.putFloat(v)
            return Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
        }

        internal fun decodeFloatArray(encoded: String): FloatArray? {
            return try {
                val bytes = Base64.decode(encoded, Base64.NO_WRAP)
                if (bytes.isEmpty() || bytes.size % 4 != 0) return null
                val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                val out = FloatArray(bytes.size / 4)
                for (i in out.indices) {
                    val v = buffer.getFloat()
                    if (!v.isFinite()) return null
                    out[i] = v
                }
                out
            } catch (_: Exception) {
                null
            }
        }
    }
}
