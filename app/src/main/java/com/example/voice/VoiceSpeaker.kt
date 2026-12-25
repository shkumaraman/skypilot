package com.example.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class VoiceSpeaker(
    context: Context,
    private val enabledProvider: () -> Boolean
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val utteranceSeq = AtomicLong(1L)

    @Volatile
    private var activeUtteranceId: String? = null

    @Volatile
    private var initialized = false

    private var tts: TextToSpeech? = null
    private var pendingText: String? = null

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val tailCooldownRunnable = Runnable {
        activeUtteranceId = null
        _isSpeaking.value = false
    }

    init {
        initTts()
    }

    private fun initTts() {
        try {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    initialized = true
                    configureEngine(tts)
                    val queued = pendingText
                    pendingText = null
                    if (!queued.isNullOrBlank() && enabledProvider()) {
                        speakInternal(queued)
                    }
                } else {
                    initialized = false
                }
            }.apply {
                setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        if (utteranceId == activeUtteranceId) {
                            mainHandler.removeCallbacks(tailCooldownRunnable)
                            _isSpeaking.value = true
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == activeUtteranceId) {
                            scheduleReleaseGate()
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == activeUtteranceId) {
                            scheduleReleaseGate()
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (utteranceId == activeUtteranceId) {
                            scheduleReleaseGate()
                        }
                    }
                })
            }
        } catch (_: Throwable) {
            tts = null
            initialized = false
        }
    }

    fun speak(rawText: String) {
        if (!enabledProvider()) return
        val cleaned = sanitizeForSpeech(rawText)
        if (cleaned.isEmpty()) return
        mainHandler.post {
            if (!enabledProvider()) return@post
            if (!initialized || tts == null) {
                pendingText = cleaned
                if (tts == null) initTts()
                return@post
            }
            speakInternal(cleaned)
        }
    }

    fun stop() {
        mainHandler.post {
            pendingText = null
            activeUtteranceId = null
            mainHandler.removeCallbacks(tailCooldownRunnable)
            _isSpeaking.value = false
            try {
                tts?.stop()
            } catch (_: Exception) {
            }
        }
    }

    fun release() {
        mainHandler.post {
            pendingText = null
            activeUtteranceId = null
            mainHandler.removeCallbacks(tailCooldownRunnable)
            _isSpeaking.value = false
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
            }
            tts = null
            initialized = false
        }
    }

    private fun speakInternal(text: String) {
        val engine = tts ?: return
        mainHandler.removeCallbacks(tailCooldownRunnable)
        val id = "skypilot_tts_${utteranceSeq.getAndIncrement()}"
        activeUtteranceId = id
        _isSpeaking.value = true
        try {
            val res = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
            if (res != TextToSpeech.SUCCESS) {
                activeUtteranceId = null
                _isSpeaking.value = false
                return
            }
            mainHandler.postDelayed(tailCooldownRunnable, MAX_SPEECH_LOCK_MS)
        } catch (_: Exception) {
            activeUtteranceId = null
            _isSpeaking.value = false
        }
    }

    private fun scheduleReleaseGate() {
        mainHandler.removeCallbacks(tailCooldownRunnable)
        mainHandler.postDelayed(tailCooldownRunnable, ECHO_TAIL_COOLDOWN_MS)
    }

    private fun configureEngine(engine: TextToSpeech?) {
        if (engine == null) return
        try {
            val candidates = listOf(
                Locale.forLanguageTag("en-IN"),
                Locale.getDefault(),
                Locale.US
            )
            for (locale in candidates) {
                val avail = engine.isLanguageAvailable(locale)
                if (avail >= TextToSpeech.LANG_AVAILABLE) {
                    engine.language = locale
                    break
                }
            }
            engine.setSpeechRate(1.06f)
            engine.setPitch(1.0f)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val ECHO_TAIL_COOLDOWN_MS = 280L
        private const val MAX_SPEECH_LOCK_MS = 12_000L

        internal fun sanitizeForSpeech(raw: String): String {
            val cleaned = raw
                .replace(Regex("https?://\\S+"), "link")
                .replace(Regex("[`*_#~{}\\[\\]]"), " ")
                .replace("=>", " ")
                .replace("·", ", ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (cleaned.isEmpty()) return ""
            return if (cleaned.length > 180) {
                cleaned.take(177).trimEnd() + "..."
            } else {
                cleaned
            }
        }
    }
}
