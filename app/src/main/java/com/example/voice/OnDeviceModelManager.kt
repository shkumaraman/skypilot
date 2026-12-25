package com.example.voice

import android.content.Context
import com.example.model.VoiceModelTier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class VoiceModelPaths(
    val tier: VoiceModelTier,
    val encoderFile: File,
    val decoderFile: File,
    val tokensFile: File
) {
    val totalSizeMb: Double
        get() = (encoderFile.length() + decoderFile.length() + tokensFile.length()) / (1024.0 * 1024.0)
}

sealed class VoiceModelDownloadState {
    data object NotDownloaded : VoiceModelDownloadState()
    data class Downloading(
        val tier: VoiceModelTier,
        val fileLabel: String,
        val bytesDownloaded: Long,
        val fileBytesDownloaded: Long,
        val fileTotalBytes: Long?,
        val progress: Float
    ) : VoiceModelDownloadState()

    data class Ready(val paths: VoiceModelPaths) : VoiceModelDownloadState()
    data class Error(val tier: VoiceModelTier, val message: String) : VoiceModelDownloadState()
}

class OnDeviceModelManager(
    context: Context,
    private var activeTier: VoiceModelTier,
    private val onModelBecameReady: (VoiceModelPaths) -> Unit = {},
    private val onModelRemoved: () -> Unit = {}
) {
    private val modelsRootDir = File(context.applicationContext.filesDir, "voice_models")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private var activeJob: Job? = null
    private var activeCall: Call? = null

    private val _state = MutableStateFlow<VoiceModelDownloadState>(VoiceModelDownloadState.NotDownloaded)
    val state: StateFlow<VoiceModelDownloadState> = _state.asStateFlow()

    init {
        refreshState()
    }

    fun getReadyPaths(tier: VoiceModelTier = activeTier): VoiceModelPaths? {
        val dir = File(modelsRootDir, tier.id)
        val encoder = File(dir, tier.encoderFileName)
        val decoder = File(dir, tier.decoderFileName)
        val tokens = File(dir, tier.tokensFileName)
        val isValid = encoder.isFile && encoder.length() > MIN_ONNX_BYTES &&
            decoder.isFile && decoder.length() > MIN_ONNX_BYTES &&
            tokens.isFile && tokens.length() > MIN_TOKENS_BYTES
        return if (isValid) VoiceModelPaths(tier, encoder, decoder, tokens) else null
    }

    fun isReady(tier: VoiceModelTier = activeTier): Boolean = getReadyPaths(tier) != null

    fun setActiveTier(tier: VoiceModelTier) {
        if (activeTier == tier && _state.value !is VoiceModelDownloadState.Error) {
            return
        }
        cancelDownloadInternal()
        activeTier = tier
        refreshState()
    }

    fun refreshState() {
        val ready = getReadyPaths(activeTier)
        _state.value = if (ready != null) {
            VoiceModelDownloadState.Ready(ready)
        } else {
            VoiceModelDownloadState.NotDownloaded
        }
    }

    fun startDownload(tier: VoiceModelTier = activeTier) {
        activeTier = tier
        val alreadyReady = getReadyPaths(tier)
        if (alreadyReady != null) {
            _state.value = VoiceModelDownloadState.Ready(alreadyReady)
            onModelBecameReady(alreadyReady)
            return
        }
        if (activeJob?.isActive == true) return

        activeJob = scope.launch {
            val targetDir = File(modelsRootDir, tier.id).apply { mkdirs() }
            val items = listOf(
                DownloadTarget(
                    label = "Tokens",
                    url = tier.tokensUrl,
                    dest = File(targetDir, tier.tokensFileName),
                    minBytes = MIN_TOKENS_BYTES,
                    weightStart = 0.0f,
                    weightSpan = 0.02f
                ),
                DownloadTarget(
                    label = "Encoder",
                    url = tier.encoderUrl,
                    dest = File(targetDir, tier.encoderFileName),
                    minBytes = MIN_ONNX_BYTES,
                    weightStart = 0.02f,
                    weightSpan = 0.28f
                ),
                DownloadTarget(
                    label = "Decoder",
                    url = tier.decoderUrl,
                    dest = File(targetDir, tier.decoderFileName),
                    minBytes = MIN_ONNX_BYTES,
                    weightStart = 0.30f,
                    weightSpan = 0.70f
                )
            )

            try {
                _state.value = VoiceModelDownloadState.Downloading(
                    tier = tier,
                    fileLabel = "Connecting…",
                    bytesDownloaded = 0L,
                    fileBytesDownloaded = 0L,
                    fileTotalBytes = null,
                    progress = 0.01f
                )

                var completedBytesOffset = 0L
                for (item in items) {
                    if (!isActive) return@launch
                    if (item.dest.isFile && item.dest.length() > item.minBytes) {
                        completedBytesOffset += item.dest.length()
                        continue
                    }
                    val size = downloadSingleFile(
                        tier = tier,
                        target = item,
                        completedBytesOffset = completedBytesOffset
                    )
                    completedBytesOffset += size
                }

                val ready = getReadyPaths(tier)
                if (ready != null) {
                    _state.value = VoiceModelDownloadState.Ready(ready)
                    onModelBecameReady(ready)
                } else {
                    _state.value = VoiceModelDownloadState.Error(
                        tier = tier,
                        message = "Downloaded files appear incomplete. Tap retry."
                    )
                }
            } catch (e: Exception) {
                if (isActive) {
                    _state.value = VoiceModelDownloadState.Error(
                        tier = tier,
                        message = e.message?.take(120) ?: "Model download failed."
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        cancelDownloadInternal()
        refreshState()
    }

    fun deleteModel(tier: VoiceModelTier = activeTier) {
        cancelDownloadInternal()
        File(modelsRootDir, tier.id).deleteRecursively()
        if (tier == activeTier) {
            _state.value = VoiceModelDownloadState.NotDownloaded
            onModelRemoved()
        }
    }

    private fun cancelDownloadInternal() {
        try {
            activeCall?.cancel()
        } catch (_: Exception) {
        }
        activeCall = null
        activeJob?.cancel()
        activeJob = null
    }

    private fun downloadSingleFile(
        tier: VoiceModelTier,
        target: DownloadTarget,
        completedBytesOffset: Long
    ): Long {
        val tempFile = File(target.dest.parentFile, "${target.dest.name}.part")
        if (tempFile.exists()) tempFile.delete()

        val request = Request.Builder()
            .url(target.url)
            .header("User-Agent", "SkyPilot-Android/1.0")
            .build()

        val call = downloadClient.newCall(request)
        activeCall = call
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("HTTP ${response.code} downloading ${target.label}")
                }
                val body = response.body
                    ?: throw IllegalStateException("Empty response body for ${target.label}")
                val fileTotal = body.contentLength().takeIf { it > 0L }
                var written = 0L
                var lastEmitAt = 0L
                val buf = ByteArray(16 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            output.write(buf, 0, read)
                            written += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitAt >= 120L) {
                                lastEmitAt = now
                                val fileFrac = if (fileTotal != null) {
                                    (written.toFloat() / fileTotal.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0.5f
                                }
                                val overall = (target.weightStart + (target.weightSpan * fileFrac))
                                    .coerceIn(0.01f, 0.99f)
                                val bytesSoFar = completedBytesOffset + written
                                _state.value = VoiceModelDownloadState.Downloading(
                                    tier = tier,
                                    fileLabel = target.label,
                                    bytesDownloaded = bytesSoFar,
                                    fileBytesDownloaded = written,
                                    fileTotalBytes = fileTotal,
                                    progress = overall
                                )
                            }
                        }
                        output.flush()
                    }
                }

                if (written < target.minBytes) {
                    tempFile.delete()
                    throw IllegalStateException("${target.label} file unexpectedly small ($written B)")
                }
                if (target.dest.exists()) target.dest.delete()
                if (!tempFile.renameTo(target.dest)) {
                    tempFile.copyTo(target.dest, overwrite = true)
                    tempFile.delete()
                }
                return written
            }
        } finally {
            if (activeCall === call) activeCall = null
        }
    }

    private data class DownloadTarget(
        val label: String,
        val url: String,
        val dest: File,
        val minBytes: Long,
        val weightStart: Float,
        val weightSpan: Float
    )

    companion object {
        private const val MIN_ONNX_BYTES = 512L * 1024L
        private const val MIN_TOKENS_BYTES = 10L * 1024L
    }
}
