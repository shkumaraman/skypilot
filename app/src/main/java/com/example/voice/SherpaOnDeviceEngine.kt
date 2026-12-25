package com.example.voice

import com.example.model.VoiceLanguageMode
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig

class SherpaOnDeviceEngine {

    private val lock = Any()
    private var recognizer: OfflineRecognizer? = null
    private var loadedSignature: String? = null

    val isLoaded: Boolean
        get() = synchronized(lock) { recognizer != null }

    fun ensureLoaded(paths: VoiceModelPaths, language: VoiceLanguageMode = VoiceLanguageMode.AUTO): Result<Unit> {
        val autoLanguageCode = ""
        val signature = "${paths.tier.id}|auto|${paths.encoderFile.length()}"
        synchronized(lock) {
            if (recognizer != null && loadedSignature == signature) {
                return Result.success(Unit)
            }
            releaseLocked()
            return try {
                val whisperConfig = OfflineWhisperModelConfig(
                    encoder = paths.encoderFile.absolutePath,
                    decoder = paths.decoderFile.absolutePath,
                    language = autoLanguageCode,
                    task = "transcribe",
                    tailPaddings = 800
                )
                val modelConfig = OfflineModelConfig(
                    whisper = whisperConfig,
                    tokens = paths.tokensFile.absolutePath,
                    numThreads = 4,
                    debug = false,
                    provider = "cpu"
                )
                val recognizerConfig = OfflineRecognizerConfig(
                    featConfig = FeatureConfig(
                        sampleRate = SAMPLE_RATE_HZ,
                        featureDim = 80,
                        dither = 0.0f
                    ),
                    modelConfig = modelConfig,
                    decodingMethod = "greedy_search"
                )
                recognizer = OfflineRecognizer(assetManager = null, config = recognizerConfig)
                loadedSignature = signature
                Result.success(Unit)
            } catch (t: Throwable) {
                loadedSignature = null
                recognizer = null
                Result.failure(t)
            }
        }
    }

    fun transcribe(samples: FloatArray, sampleRateHz: Int = SAMPLE_RATE_HZ): String {
        if (samples.isEmpty()) return ""
        val durationMs = (samples.size * 1000L) / sampleRateHz.coerceAtLeast(1)
        synchronized(lock) {
            val active = recognizer ?: return ""
            val stream = active.createStream()
            return try {
                stream.acceptWaveform(samples = samples, sampleRate = sampleRateHz)
                active.decode(stream)
                val raw = active.getResult(stream).text
                OnDeviceVoiceSanitizer.sanitizeTranscript(raw, durationMs)
            } finally {
                try {
                    stream.release()
                } catch (_: Exception) {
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
        } catch (_: Exception) {
        }
        recognizer = null
        loadedSignature = null
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
    }
}
