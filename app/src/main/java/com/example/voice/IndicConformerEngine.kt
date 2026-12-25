package com.example.voice

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig

/**
 * Fast offline speech recognition engine backed by AI4Bharat IndicConformer (INT8 NeMo-CTC)
 * for all 22 official Indian languages and NVIDIA NeMo FastConformer CTC for English.
 *
 * Uses greedy CTC decoding — dramatically faster and free of autoregressive hallucinations
 * compared to Whisper on Android CPUs.
 */
class IndicConformerEngine {

    private val lock = Any()
    private var recognizer: OfflineRecognizer? = null
    private var loadedKey: String = ""

    fun isLoaded(): Boolean = synchronized(lock) { recognizer != null }

    fun ensureLoaded(paths: IndicModelPaths): Boolean {
        val key = "${paths.langCode}|${paths.modelPath}|${paths.tokensPath}"
        synchronized(lock) {
            if (recognizer != null && loadedKey == key) return true
            releaseLocked()
            return try {
                val nemoConfig = OfflineNemoEncDecCtcModelConfig(
                    model = paths.modelPath
                )
                val modelConfig = OfflineModelConfig(
                    nemo = nemoConfig,
                    tokens = paths.tokensPath,
                    numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
                    debug = false,
                    provider = "cpu",
                    modelType = "nemo_ctc"
                )
                val config = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = modelConfig,
                    decodingMethod = "greedy_search"
                )
                recognizer = OfflineRecognizer(assetManager = null, config = config)
                loadedKey = key
                true
            } catch (_: Throwable) {
                releaseLocked()
                false
            }
        }
    }

    fun transcribe(samples: FloatArray, sampleRate: Int = SAMPLE_RATE): String {
        if (samples.isEmpty()) return ""
        synchronized(lock) {
            val rec = recognizer ?: return ""
            val stream = try {
                rec.createStream()
            } catch (_: Throwable) {
                return ""
            }
            return try {
                stream.acceptWaveform(samples, sampleRate)
                rec.decode(stream)
                sanitizeTranscript(rec.getResult(stream).text)
            } catch (_: Throwable) {
                ""
            } finally {
                try {
                    stream.release()
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun release() {
        synchronized(lock) {
            releaseLocked()
        }
    }

    private fun releaseLocked() {
        try {
            recognizer?.release()
        } catch (_: Throwable) {
        }
        recognizer = null
        loadedKey = ""
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        private val PUNCT_ONLY_REGEX = Regex("^[\\s.,!?;:'\"।\\-–—…]+$")

        internal fun sanitizeTranscript(raw: String): String {
            val cleaned = raw
                .replace('\u2581', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
            if (cleaned.isEmpty()) return ""
            if (PUNCT_ONLY_REGEX.matches(cleaned)) return ""
            if (cleaned.length == 1 && !cleaned[0].isDigit()) return ""
            return cleaned
        }
    }
}
