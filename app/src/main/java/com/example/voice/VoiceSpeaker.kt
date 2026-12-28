package com.example.voice

import android.content.Context
import android.media.AudioAttributes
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
    private val enabledProvider: () -> Boolean,
    private val preferredLanguageTagProvider: () -> String = { "" }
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
    private var lastInitAttemptMs: Long = 0L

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
        lastInitAttemptMs = System.currentTimeMillis()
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
                    mainHandler.post {
                        try {
                            tts?.shutdown()
                        } catch (_: Exception) {
                        }
                        tts = null
                    }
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
                if (tts == null && System.currentTimeMillis() - lastInitAttemptMs >= INIT_RETRY_COOLDOWN_MS) {
                    initTts()
                }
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
        applyBestLocaleForText(engine, text)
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

    private fun applyBestLocaleForText(engine: TextToSpeech, text: String) {
        try {
            val primaryTag = detectSpeechLanguageTag(text, preferredLanguageTagProvider())
            val candidates = listOf(
                Locale.forLanguageTag(primaryTag),
                Locale.forLanguageTag("en-IN"),
                Locale.getDefault(),
                Locale.US
            )
            for (locale in candidates) {
                val avail = engine.isLanguageAvailable(locale)
                if (avail >= TextToSpeech.LANG_AVAILABLE) {
                    if (engine.voice?.locale != locale) {
                        @Suppress("DEPRECATION")
                        engine.language = locale
                    }
                    break
                }
            }
        } catch (_: Exception) {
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
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            engine.setSpeechRate(1.06f)
            engine.setPitch(1.0f)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val ECHO_TAIL_COOLDOWN_MS = 280L
        private const val MAX_SPEECH_LOCK_MS = 12_000L
        private const val INIT_RETRY_COOLDOWN_MS = 3_000L

        internal fun detectSpeechLanguageTag(
            text: String,
            preferredLanguageTag: String = ""
        ): String {
            var devanagari = 0
            var bengali = 0
            var gurmukhi = 0
            var gujarati = 0
            var odia = 0
            var tamil = 0
            var telugu = 0
            var kannada = 0
            var malayalam = 0
            var arabic = 0
            var meitei = 0
            var olChiki = 0
            for (ch in text) {
                when (ch.code) {
                    in 0x0600..0x06FF -> arabic++
                    in 0x0900..0x097F -> devanagari++
                    in 0x0980..0x09FF -> bengali++
                    in 0x0A00..0x0A7F -> gurmukhi++
                    in 0x0A80..0x0AFF -> gujarati++
                    in 0x0B00..0x0B7F -> odia++
                    in 0x0B80..0x0BFF -> tamil++
                    in 0x0C00..0x0C7F -> telugu++
                    in 0x0C80..0x0CFF -> kannada++
                    in 0x0D00..0x0D7F -> malayalam++
                    in 0x1C50..0x1C7F -> olChiki++
                    in 0xABC0..0xABFF -> meitei++
                }
            }
            val prefBase = preferredLanguageTag.trim().substringBefore('-').lowercase(Locale.ROOT)
            val devanagariTag = when (prefBase) {
                "mr", "ne", "sa", "kok", "mai", "doi", "brx" -> "$prefBase-IN"
                else -> "hi-IN"
            }
            val arabicTag = when (prefBase) {
                "ur", "sd", "ks" -> "$prefBase-IN"
                else -> "ur-IN"
            }
            val counts = listOf(
                devanagariTag to devanagari,
                "bn-IN" to bengali,
                "pa-IN" to gurmukhi,
                "gu-IN" to gujarati,
                "or-IN" to odia,
                "ta-IN" to tamil,
                "te-IN" to telugu,
                "kn-IN" to kannada,
                "ml-IN" to malayalam,
                arabicTag to arabic,
                "mni-IN" to meitei,
                "sat-IN" to olChiki
            )
            val best = counts.maxByOrNull { it.second }
            return if (best != null && best.second > 0) best.first else "en-IN"
        }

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
