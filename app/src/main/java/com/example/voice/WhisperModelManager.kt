package com.example.voice

import android.content.Context
import com.example.model.VoiceLanguageMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

data class WhisperModelPaths(
    val encoderPath: String,
    val decoderPath: String,
    val tokensPath: String
)

sealed class WhisperModelState {
    data object NotDownloaded : WhisperModelState()
    data class Downloading(
        val progress: Float,
        val fileLabel: String,
        val downloadedMb: Int,
        val totalMb: Int
    ) : WhisperModelState()
    data class Ready(val sizeMb: Int) : WhisperModelState()
    data class Error(val message: String) : WhisperModelState()
}

class WhisperModelManager(
    context: Context,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {
    private val modelDir = File(context.filesDir, MODEL_DIR_NAME)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    private val _state = MutableStateFlow<WhisperModelState>(inspectLocalState())
    val state: StateFlow<WhisperModelState> = _state.asStateFlow()

    fun isModelReady(): Boolean = getReadyPaths() != null

    fun getReadyPaths(): WhisperModelPaths? {
        val encoder = File(modelDir, ENCODER_FILE)
        val decoder = File(modelDir, DECODER_FILE)
        val tokens = File(modelDir, TOKENS_FILE)
        return if (encoder.exists() && encoder.length() >= MIN_ENCODER_BYTES &&
            decoder.exists() && decoder.length() >= MIN_DECODER_BYTES &&
            tokens.exists() && tokens.length() >= MIN_TOKENS_BYTES
        ) {
            WhisperModelPaths(
                encoderPath = encoder.absolutePath,
                decoderPath = decoder.absolutePath,
                tokensPath = tokens.absolutePath
            )
        } else {
            null
        }
    }

    fun startDownload(onReady: (() -> Unit)? = null) {
        if (downloadJob?.isActive == true) return
        if (isModelReady()) {
            _state.value = inspectLocalState()
            onReady?.invoke()
            return
        }
        downloadJob = scope.launch {
            try {
                if (!modelDir.exists() && !modelDir.mkdirs()) {
                    _state.value = WhisperModelState.Error("Could not create model folder.")
                    return@launch
                }
                val specs = listOf(
                    DownloadSpec(TOKENS_FILE, "$HF_BASE_URL/$TOKENS_FILE", "Vocabulary", MIN_TOKENS_BYTES),
                    DownloadSpec(ENCODER_FILE, "$HF_BASE_URL/$ENCODER_FILE", "Encoder", MIN_ENCODER_BYTES),
                    DownloadSpec(DECODER_FILE, "$HF_BASE_URL/$DECODER_FILE", "Decoder", MIN_DECODER_BYTES)
                )
                var completedBytes = 0L
                val totalExpectedBytes = ESTIMATED_TOTAL_BYTES

                for (spec in specs) {
                    if (!isActive) throw CancellationException()
                    val target = File(modelDir, spec.fileName)
                    if (target.exists() && target.length() >= spec.minBytes) {
                        completedBytes += target.length()
                        continue
                    }
                    val part = File(modelDir, "${spec.fileName}.part")
                    if (part.exists()) part.delete()

                    val request = Request.Builder().url(spec.url).build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw IllegalStateException("Download failed (HTTP ${response.code}) for ${spec.label}")
                        }
                        val body = response.body ?: throw IllegalStateException("Empty response for ${spec.label}")
                        body.byteStream().use { input ->
                            FileOutputStream(part).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var lastEmitMs = 0L
                                while (isActive) {
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    output.write(buffer, 0, read)
                                    completedBytes += read
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmitMs >= 180L) {
                                        lastEmitMs = now
                                        val progress = (completedBytes.toFloat() / totalExpectedBytes.toFloat())
                                            .coerceIn(0f, 0.99f)
                                        _state.value = WhisperModelState.Downloading(
                                            progress = progress,
                                            fileLabel = spec.label,
                                            downloadedMb = (completedBytes / (1024 * 1024)).toInt(),
                                            totalMb = (totalExpectedBytes / (1024 * 1024)).toInt()
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (!isActive) {
                        part.delete()
                        throw CancellationException()
                    }
                    if (part.length() < spec.minBytes) {
                        part.delete()
                        throw IllegalStateException("Incomplete download for ${spec.label}")
                    }
                    if (target.exists()) target.delete()
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                }
                _state.value = inspectLocalState()
                onReady?.invoke()
            } catch (_: CancellationException) {
                cleanupPartFiles()
                _state.value = inspectLocalState()
            } catch (e: Exception) {
                cleanupPartFiles()
                _state.value = WhisperModelState.Error(e.message ?: "Model download failed.")
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        cleanupPartFiles()
        _state.value = inspectLocalState()
    }

    fun deleteModel(onDeleted: (() -> Unit)? = null) {
        downloadJob?.cancel()
        downloadJob = null
        onDeleted?.invoke()
        try {
            modelDir.listFiles()?.forEach { it.delete() }
            modelDir.delete()
        } catch (_: Exception) {
        }
        _state.value = WhisperModelState.NotDownloaded
    }

    private fun cleanupPartFiles() {
        try {
            modelDir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    private fun inspectLocalState(): WhisperModelState {
        return if (isModelReady()) {
            val totalBytes = modelDir.listFiles()
                ?.filter { !it.name.endsWith(".part") }
                ?.sumOf { it.length() }
                ?: ESTIMATED_TOTAL_BYTES
            WhisperModelState.Ready(sizeMb = (totalBytes / (1024 * 1024)).toInt().coerceAtLeast(1))
        } else {
            WhisperModelState.NotDownloaded
        }
    }

    private data class DownloadSpec(
        val fileName: String,
        val url: String,
        val label: String,
        val minBytes: Long
    )

    companion object {
        private const val MODEL_DIR_NAME = "whisper_small"
        private const val HF_BASE_URL = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small/resolve/main"
        private const val ENCODER_FILE = "small-encoder.int8.onnx"
        private const val DECODER_FILE = "small-decoder.int8.onnx"
        private const val TOKENS_FILE = "small-tokens.txt"

        private const val MIN_ENCODER_BYTES = 50L * 1024L * 1024L
        private const val MIN_DECODER_BYTES = 100L * 1024L * 1024L
        private const val MIN_TOKENS_BYTES = 200L * 1024L
        private const val ESTIMATED_TOTAL_BYTES = 376L * 1024L * 1024L

        const val APPROX_SIZE_MB = 376

        internal fun whisperLanguageCode(mode: VoiceLanguageMode): String {
            if (mode == VoiceLanguageMode.AUTO) return ""
            val base = mode.languageTag.substringBefore('-').trim().lowercase(Locale.ROOT)
            return base
        }
    }
}
