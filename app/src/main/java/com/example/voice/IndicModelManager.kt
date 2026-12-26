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

data class IndicModelPaths(
    val langCode: String,
    val modelPath: String,
    val tokensPath: String
)

sealed class IndicModelState {
    abstract val langCode: String
    abstract val displayName: String
    abstract val approxSizeMb: Int

    data class NotDownloaded(
        override val langCode: String,
        override val displayName: String,
        override val approxSizeMb: Int
    ) : IndicModelState()

    data class Downloading(
        override val langCode: String,
        override val displayName: String,
        override val approxSizeMb: Int,
        val progress: Float,
        val downloadedMb: Int,
        val totalMb: Int
    ) : IndicModelState()

    data class Ready(
        override val langCode: String,
        override val displayName: String,
        override val approxSizeMb: Int,
        val sizeMb: Int
    ) : IndicModelState()

    data class Error(
        override val langCode: String,
        override val displayName: String,
        override val approxSizeMb: Int,
        val message: String
    ) : IndicModelState()
}

class IndicModelManager(
    context: Context,
    initialLanguage: VoiceLanguageMode = VoiceLanguageMode.AUTO,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {
    private val rootDir = File(context.filesDir, ROOT_DIR_NAME)
    private val legacyWhisperDir = File(context.filesDir, LEGACY_WHISPER_DIR_NAME)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var downloadJob: Job? = null
    @Volatile
    private var activeLangCode: String = resolveModelCode(initialLanguage)

    private val _state = MutableStateFlow(inspectLocalState(activeLangCode))
    val state: StateFlow<IndicModelState> = _state.asStateFlow()

    init {
        // Reclaim disk space from any previously downloaded Whisper Small files
        scope.launch {
            try {
                if (legacyWhisperDir.exists()) {
                    legacyWhisperDir.deleteRecursively()
                }
            } catch (_: Exception) {
            }
        }
    }

    fun setActiveLanguage(mode: VoiceLanguageMode) {
        val code = resolveModelCode(mode)
        if (code == activeLangCode) return
        activeLangCode = code
        if (downloadJob?.isActive != true) {
            _state.value = inspectLocalState(code)
        }
    }

    fun isModelReady(mode: VoiceLanguageMode): Boolean = getReadyPaths(mode) != null

    fun getReadyPaths(mode: VoiceLanguageMode): IndicModelPaths? {
        val code = resolveModelCode(mode)
        return getReadyPathsForCode(code)
    }

    fun getMissingModelMessage(mode: VoiceLanguageMode): String {
        val code = resolveModelCode(mode)
        val name = languageDisplayName(code)
        val sizeMb = approxSizeMb(code)
        return "Download $name (~$sizeMb MB) in Settings for offline voice."
    }

    private fun getReadyPathsForCode(code: String): IndicModelPaths? {
        val dir = File(rootDir, code)
        val model = File(dir, MODEL_FILE)
        val tokens = File(dir, TOKENS_FILE)
        return if (model.exists() && model.length() >= MIN_MODEL_BYTES &&
            tokens.exists() && tokens.length() >= MIN_TOKENS_BYTES
        ) {
            IndicModelPaths(
                langCode = code,
                modelPath = model.absolutePath,
                tokensPath = tokens.absolutePath
            )
        } else {
            null
        }
    }

    fun startDownload(mode: VoiceLanguageMode, onReady: (() -> Unit)? = null) {
        val code = resolveModelCode(mode)
        activeLangCode = code
        if (downloadJob?.isActive == true) return
        if (getReadyPathsForCode(code) != null) {
            _state.value = inspectLocalState(code)
            onReady?.invoke()
            return
        }

        val displayName = languageDisplayName(code)
        val expectedMb = approxSizeMb(code)
        val expectedBytes = expectedMb.toLong() * 1024L * 1024L

        downloadJob = scope.launch {
            val dir = File(rootDir, code)
            try {
                if (!dir.exists() && !dir.mkdirs()) {
                    _state.value = IndicModelState.Error(
                        langCode = code,
                        displayName = displayName,
                        approxSizeMb = expectedMb,
                        message = "Could not create model folder."
                    )
                    return@launch
                }

                val specs = listOf(
                    DownloadSpec(
                        fileName = TOKENS_FILE,
                        url = tokensUrlFor(code),
                        minBytes = MIN_TOKENS_BYTES
                    ),
                    DownloadSpec(
                        fileName = MODEL_FILE,
                        url = modelUrlFor(code),
                        minBytes = MIN_MODEL_BYTES
                    )
                )

                var completedBytes = 0L
                for (spec in specs) {
                    if (!isActive) throw CancellationException()
                    val target = File(dir, spec.fileName)
                    if (target.exists() && target.length() >= spec.minBytes) {
                        completedBytes += target.length()
                        continue
                    }
                    val part = File(dir, "${spec.fileName}.part")
                    if (part.exists()) part.delete()

                    val request = Request.Builder().url(spec.url).build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            throw IllegalStateException("Download failed (HTTP ${response.code})")
                        }
                        val body = response.body ?: throw IllegalStateException("Empty download response")
                        val contentTotal = if (spec.fileName == MODEL_FILE && body.contentLength() > 0L) {
                            completedBytes + body.contentLength()
                        } else {
                            expectedBytes
                        }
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
                                    if (now - lastEmitMs >= 160L) {
                                        lastEmitMs = now
                                        val progress = (completedBytes.toFloat() / contentTotal.toFloat())
                                            .coerceIn(0f, 0.99f)
                                        _state.value = IndicModelState.Downloading(
                                            langCode = code,
                                            displayName = displayName,
                                            approxSizeMb = expectedMb,
                                            progress = progress,
                                            downloadedMb = (completedBytes / (1024 * 1024)).toInt(),
                                            totalMb = (contentTotal / (1024 * 1024)).toInt().coerceAtLeast(1)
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
                        throw IllegalStateException("Incomplete download for $displayName")
                    }
                    if (target.exists()) target.delete()
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                }
                _state.value = inspectLocalState(activeLangCode)
                onReady?.invoke()
            } catch (_: CancellationException) {
                cleanupPartFiles(dir)
                _state.value = inspectLocalState(activeLangCode)
            } catch (e: Exception) {
                cleanupPartFiles(dir)
                _state.value = IndicModelState.Error(
                    langCode = code,
                    displayName = displayName,
                    approxSizeMb = expectedMb,
                    message = e.message ?: "Model download failed."
                )
            }
        }
    }

    fun cancelDownload() {
        val job = downloadJob
        downloadJob = null
        val code = activeLangCode
        job?.cancel()
        scope.launch {
            job?.join()
            cleanupPartFiles(File(rootDir, code))
            _state.value = inspectLocalState(activeLangCode)
        }
    }

    fun deleteModel(mode: VoiceLanguageMode, onDeleted: (() -> Unit)? = null) {
        val code = resolveModelCode(mode)
        val job = downloadJob
        downloadJob = null
        job?.cancel()
        onDeleted?.invoke()
        scope.launch {
            job?.join()
            try {
                File(rootDir, code).deleteRecursively()
            } catch (_: Exception) {
            }
            _state.value = inspectLocalState(activeLangCode)
        }
    }

    private fun cleanupPartFiles(dir: File) {
        try {
            dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    private fun inspectLocalState(code: String): IndicModelState {
        val displayName = languageDisplayName(code)
        val expectedMb = approxSizeMb(code)
        val ready = getReadyPathsForCode(code)
        return if (ready != null) {
            val totalBytes = File(rootDir, code).listFiles()
                ?.filter { !it.name.endsWith(".part") }
                ?.sumOf { it.length() }
                ?: (expectedMb.toLong() * 1024L * 1024L)
            IndicModelState.Ready(
                langCode = code,
                displayName = displayName,
                approxSizeMb = expectedMb,
                sizeMb = (totalBytes / (1024 * 1024)).toInt().coerceAtLeast(1)
            )
        } else {
            IndicModelState.NotDownloaded(
                langCode = code,
                displayName = displayName,
                approxSizeMb = expectedMb
            )
        }
    }

    private data class DownloadSpec(
        val fileName: String,
        val url: String,
        val minBytes: Long
    )

    companion object {
        private const val ROOT_DIR_NAME = "indic_asr"
        private const val LEGACY_WHISPER_DIR_NAME = "whisper_small"
        private const val HF_BASE_URL =
            "https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx/resolve/main"
        private const val MODEL_FILE = "model.int8.onnx"
        private const val TOKENS_FILE = "tokens.txt"

        private const val MIN_MODEL_BYTES = 100L * 1024L * 1024L
        private const val MIN_TOKENS_BYTES = 1024L

        internal val SUPPORTED_CODES = setOf(
            "en", "hi", "as", "bn", "brx", "doi", "gu", "kn", "kok", "ks",
            "mai", "ml", "mni", "mr", "ne", "or", "pa", "sa", "sat", "sd",
            "ta", "te", "ur"
        )

        internal fun resolveModelCode(
            mode: VoiceLanguageMode,
            deviceLocale: Locale = Locale.getDefault()
        ): String {
            if (mode != VoiceLanguageMode.AUTO) {
                val base = mode.languageTag.substringBefore('-').trim().lowercase(Locale.ROOT)
                return if (base in SUPPORTED_CODES) base else "hi"
            }
            val sysLang = deviceLocale.language.trim().lowercase(Locale.ROOT)
            return if (sysLang in SUPPORTED_CODES) sysLang else "en"
        }

        internal fun modelUrlFor(code: String): String = "$HF_BASE_URL/$code/$MODEL_FILE"

        internal fun tokensUrlFor(code: String): String {
            // English FastConformer has its own en/tokens.txt; all 22 Indian languages share root tokens.txt
            return if (code == "en") "$HF_BASE_URL/en/$TOKENS_FILE" else "$HF_BASE_URL/$TOKENS_FILE"
        }

        internal fun approxSizeMb(code: String): Int = if (code == "en") 167 else 188

        internal fun languageDisplayName(code: String): String {
            val match = VoiceLanguageMode.entries.firstOrNull {
                it != VoiceLanguageMode.AUTO &&
                    it.languageTag.substringBefore('-').equals(code, ignoreCase = true)
            }
            return match?.label?.substringBefore(" —")?.trim()
                ?: code.uppercase(Locale.ROOT)
        }
    }
}
