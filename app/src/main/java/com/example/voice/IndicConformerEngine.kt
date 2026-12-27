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
                val prepared = preprocessAudio(samples, sampleRate)
                stream.acceptWaveform(prepared, sampleRate)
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
        private const val TAIL_PAD_MS = 160
        private const val TARGET_PEAK = 0.80f
        private const val MIN_NORMALIZE_PEAK = 0.012f
        private const val MAX_NORMALIZE_PEAK = 0.78f
        private const val MIN_NORMALIZE_RMS = 0.004f
        private const val MAX_GAIN = 12.0f
        private const val HPF_ALPHA = 0.97f

        private val PUNCT_ONLY_REGEX = Regex("^[\\s.,!?;:'\"।\\-–—…]+$")

        internal fun preprocessAudio(samples: FloatArray, sampleRate: Int = SAMPLE_RATE): FloatArray {
            if (samples.isEmpty()) return samples
            var sum = 0.0
            for (s in samples) sum += s
            val mean = (sum / samples.size).toFloat()

            var peak = 0f
            var sqSum = 0.0
            val filtered = FloatArray(samples.size)
            var prevX = 0f
            var prevY = 0f
            for (i in samples.indices) {
                val x = samples[i] - mean
                val y = HPF_ALPHA * (prevY + x - prevX)
                prevX = x
                prevY = y
                filtered[i] = y
                val a = kotlin.math.abs(y)
                if (a > peak) peak = a
                sqSum += (y * y).toDouble()
            }
            val rms = kotlin.math.sqrt(sqSum / samples.size).toFloat()
            val gain = if (peak in MIN_NORMALIZE_PEAK..MAX_NORMALIZE_PEAK && rms >= MIN_NORMALIZE_RMS) {
                (TARGET_PEAK / peak).coerceIn(1f, MAX_GAIN)
            } else {
                1f
            }

            val padSamples = ((sampleRate.coerceAtLeast(8_000) * TAIL_PAD_MS) / 1000)
            val out = FloatArray(filtered.size + padSamples)
            for (i in filtered.indices) {
                out[i] = (filtered[i] * gain).coerceIn(-0.99f, 0.99f)
            }
            return out
        }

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
