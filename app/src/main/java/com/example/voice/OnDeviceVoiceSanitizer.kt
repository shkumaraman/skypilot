package com.example.voice

import kotlin.math.abs
import kotlin.math.sqrt

internal object OnDeviceVoiceSanitizer {

    private val BRACKET_TAG_REGEX = Regex("\\[[^\\]]*]|\\([^)]*\\)|♪+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private val SHORT_CLIP_HALLUCINATIONS = setOf(
        "you",
        "thank you",
        "thanks",
        "thanks for watching",
        "thank you for watching",
        "bye",
        "bye bye",
        "goodbye",
        "subtitles by",
        "amara org",
        "mbc"
    )

    fun sanitizeTranscript(raw: String, audioDurationMs: Long): String {
        val stripped = raw
            .replace(BRACKET_TAG_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        if (stripped.isEmpty()) return ""

        val alnumOnly = stripped.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

        if (alnumOnly.isEmpty()) return ""

        // Brief pops or room thumps under ~900ms often make Whisper emit phantom "Thank you." / "you".
        if (audioDurationMs < 950L && alnumOnly in SHORT_CLIP_HALLUCINATIONS) {
            return ""
        }
        if (alnumOnly.startsWith("thank you for watching") || alnumOnly.startsWith("thanks for watching")) {
            return ""
        }
        return stripped
    }
}

internal data class PcmFrameStats(
    val rms: Double,
    val maxAbs: Int,
    val zcr: Double
)

internal class SpeechSegmenter(
    private val sampleRateHz: Int = 16_000,
    private val frameSamples: Int = 320,
    private val preRollFrames: Int = 18,
    private val speechConfirmFrames: Int = 4,
    private val silenceEndFrames: Int = 36,
    private val maxSpeechFrames: Int = 1150,
    private val isMusicPlayingProvider: () -> Boolean = { false }
) {
    private val preRoll = ArrayDeque<ShortArray>(preRollFrames + 1)
    private val capturedFrames = ArrayList<ShortArray>(128)

    private var noiseFloor = INITIAL_NOISE_FLOOR
    private var calibratedFrames = 0
    private var speechHitStreak = 0
    private var trailingSilenceFrames = 0
    private var speaking = false
    private var echoResetPending = false

    val isSpeaking: Boolean
        get() = speaking

    fun reset() {
        preRoll.clear()
        capturedFrames.clear()
        speechHitStreak = 0
        trailingSilenceFrames = 0
        speaking = false
        echoResetPending = false
    }

    fun onEchoBlockedFrame() {
        if (!echoResetPending) {
            reset()
            echoResetPending = true
        }
    }

    /**
     * Feeds one 20ms PCM frame. Returns normalized 16kHz float samples when an utterance finishes,
     * or null while buffering/idle.
     */
    fun acceptFrame(samples: ShortArray, length: Int): FloatArray? {
        if (length <= 0) return null
        echoResetPending = false

        val musicActive = isMusicPlayingProvider()
        val maxFloor = if (musicActive) MAX_MUSIC_NOISE_FLOOR else MAX_NOISE_FLOOR
        val frame = if (length == samples.size) samples.copyOf() else samples.copyOfRange(0, length)
        val stats = analyzePcmFrame(frame, frame.size)
        if (stats.maxAbs == 0) {
            if (!speaking) {
                appendPreRoll(frame)
                return null
            }
            trailingSilenceFrames += 1
            capturedFrames.add(frame)
            return if (trailingSilenceFrames >= silenceEndFrames || capturedFrames.size >= maxSpeechFrames) {
                finalizeSegment()
            } else {
                null
            }
        }

        if (calibratedFrames < CALIBRATION_FRAMES) {
            noiseFloor = if (calibratedFrames == 0) {
                stats.rms.coerceIn(MIN_NOISE_FLOOR, maxFloor)
            } else {
                ((noiseFloor * 0.72) + (stats.rms * 0.28)).coerceIn(MIN_NOISE_FLOOR, maxFloor)
            }
            calibratedFrames += 1
            appendPreRoll(frame)
            return null
        }

        val threshold = computeSpeechThreshold(noiseFloor, musicActive)
        val isVoiceLike = stats.rms >= threshold && stats.zcr in MIN_SPEECH_ZCR..MAX_SPEECH_ZCR
        val neededConfirm = if (musicActive) speechConfirmFrames + 2 else speechConfirmFrames

        if (!speaking) {
            appendPreRoll(frame)
            if (isVoiceLike) {
                speechHitStreak += 1
                if (speechHitStreak >= neededConfirm) {
                    speaking = true
                    trailingSilenceFrames = 0
                    capturedFrames.clear()
                    capturedFrames.addAll(preRoll)
                    preRoll.clear()
                }
            } else {
                speechHitStreak = (speechHitStreak - 1).coerceAtLeast(0)
                if (stats.rms < threshold) {
                    noiseFloor = ((noiseFloor * 0.96) + (stats.rms * 0.04))
                        .coerceIn(MIN_NOISE_FLOOR, maxFloor)
                }
            }
            return null
        }

        capturedFrames.add(frame)
        if (stats.rms >= threshold * SUSTAIN_RATIO) {
            trailingSilenceFrames = 0
        } else {
            trailingSilenceFrames += 1
        }

        return if (trailingSilenceFrames >= silenceEndFrames || capturedFrames.size >= maxSpeechFrames) {
            finalizeSegment()
        } else {
            null
        }
    }

    fun flushPending(): FloatArray? {
        if (!speaking || capturedFrames.isEmpty()) {
            reset()
            return null
        }
        return finalizeSegment()
    }

    fun currentNormalizedLevel(rms: Double): Float {
        return (((rms - noiseFloor * 0.75) / 720.0).toFloat()).coerceIn(0.04f, 1f)
    }

    private fun appendPreRoll(frame: ShortArray) {
        if (preRoll.size >= preRollFrames) {
            preRoll.removeFirst()
        }
        preRoll.addLast(frame)
    }

    private fun finalizeSegment(): FloatArray? {
        val trimEndFrames = (trailingSilenceFrames - 6).coerceAtLeast(0)
        val endCount = (capturedFrames.size - trimEndFrames).coerceAtLeast(0)
        val totalSamples = (0 until endCount).sumOf { capturedFrames[it].size }
        val minRequiredSamples = (sampleRateHz * MIN_UTTERANCE_MS) / 1000
        val result = if (totalSamples >= minRequiredSamples) {
            FloatArray(totalSamples).also { out ->
                var pos = 0
                for (i in 0 until endCount) {
                    val src = capturedFrames[i]
                    for (j in src.indices) {
                        out[pos++] = src[j] / 32768.0f
                    }
                }
            }
        } else {
            null
        }
        reset()
        return result
    }

    companion object {
        private const val CALIBRATION_FRAMES = 6
        private const val INITIAL_NOISE_FLOOR = 95.0
        private const val MIN_NOISE_FLOOR = 35.0
        private const val MAX_NOISE_FLOOR = 360.0
        private const val MAX_MUSIC_NOISE_FLOOR = 540.0
        private const val SUSTAIN_RATIO = 0.72
        private const val MIN_SPEECH_ZCR = 0.015
        private const val MAX_SPEECH_ZCR = 0.52
        private const val MIN_UTTERANCE_MS = 280

        internal fun analyzePcmFrame(samples: ShortArray, length: Int): PcmFrameStats {
            if (length <= 0) return PcmFrameStats(0.0, 0, 0.0)
            var sumSq = 0.0
            var maxAbs = 0
            var zeroCrossings = 0
            var prev = samples[0].toInt()
            for (i in 0 until length) {
                val cur = samples[i].toInt()
                val a = abs(cur)
                if (a > maxAbs) maxAbs = a
                sumSq += cur.toDouble() * cur.toDouble()
                if (i > 0 && ((prev >= 0 && cur < 0) || (prev < 0 && cur >= 0))) {
                    zeroCrossings += 1
                }
                prev = cur
            }
            val zcr = if (length > 1) zeroCrossings.toDouble() / (length - 1) else 0.0
            return PcmFrameStats(rms = sqrt(sumSq / length), maxAbs = maxAbs, zcr = zcr)
        }

        internal fun computeSpeechThreshold(noiseFloor: Double, isMusicActive: Boolean = false): Double {
            return if (isMusicActive) {
                (noiseFloor * 2.9).coerceIn(360.0, 1180.0)
            } else {
                (noiseFloor * 2.45).coerceIn(220.0, 880.0)
            }
        }
    }
}
