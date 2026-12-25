package com.example.voice

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig

class WhisperOnDeviceEngine {

    private val lock = Any()
    private var recognizer: OfflineRecognizer? = null
    private var loadedKey: String = ""

    fun isLoaded(): Boolean = synchronized(lock) { recognizer != null }

    fun ensureLoaded(paths: WhisperModelPaths, languageCode: String): Boolean {
        val key = "${paths.encoderPath}|${paths.decoderPath}|${paths.tokensPath}|$languageCode"
        synchronized(lock) {
            if (recognizer != null && loadedKey == key) return true
            releaseLocked()
            return try {
                val whisperConfig = OfflineWhisperModelConfig(
                    encoder = paths.encoderPath,
                    decoder = paths.decoderPath,
                    language = languageCode,
                    task = "transcribe",
                    tailPaddings = -1
                )
                val modelConfig = OfflineModelConfig(
                    whisper = whisperConfig,
                    tokens = paths.tokensPath,
                    numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
                    debug = false,
                    provider = "cpu",
                    modelType = "whisper"
                )
                val config = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                    modelConfig = modelConfig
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
                sanitizeWhisperText(rec.getResult(stream).text)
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

        private val BRACKET_TAG_REGEX = Regex("\\[[^\\]]*\\]|\\([^\\)]*\\)")
        private val HALLUCINATION_PHRASES = setOf(
            "thank you", "thanks for watching", "thank you for watching",
            "please subscribe", "subscribe", "music", "applause",
            "silence", "laughter", "cough", "subtitles by the amara.org community",
            "सदस्यता लें", "देखने के लिए धन्यवाद"
        )
        private val PUNCT_ONLY_REGEX = Regex("^[\\s.,!?;:'\"।\\-–—…]+$")

        internal fun sanitizeWhisperText(raw: String): String {
            var cleaned = raw.replace(BRACKET_TAG_REGEX, " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (cleaned.isEmpty()) return ""
            if (PUNCT_ONLY_REGEX.matches(cleaned)) return ""
            val lower = cleaned.lowercase().trimEnd('.', '!', '?', ',', '।')
            if (lower in HALLUCINATION_PHRASES) return ""
            // Drop single-character noise outputs
            if (cleaned.length == 1 && !cleaned[0].isDigit()) return ""
            return cleaned
        }
    }
}
