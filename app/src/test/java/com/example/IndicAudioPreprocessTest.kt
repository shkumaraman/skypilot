package com.example

import com.example.voice.IndicConformerEngine
import com.example.voice.SpeechInputController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class IndicAudioPreprocessTest {

    @Test
    fun removesDcOffsetNormalizesQuietSpeechAndPadsTail() {
        val sampleCount = 1600
        // Quiet alternating voice-like signal centered around a +0.10 DC bias.
        val input = FloatArray(sampleCount) { i ->
            val ac = if (i % 2 == 0) 0.15f else -0.15f
            0.10f + ac
        }

        val out = IndicConformerEngine.preprocessAudio(input, IndicConformerEngine.SAMPLE_RATE)
        // Includes 160ms trailing silence (2560 samples at 16 kHz).
        assertEquals(sampleCount + 2560, out.size)

        // Quiet signal should be boosted toward target peak (~0.80) after removing DC offset.
        val peak = out.take(sampleCount).maxOf { abs(it) }
        assertTrue("Expected boosted peak near 0.80, got $peak", peak in 0.74f..0.85f)

        // Mean of active portion should be near 0 (DC offset removed).
        val mean = out.take(sampleCount).average()
        assertTrue("Expected DC bias removed, got mean=$mean", abs(mean) < 0.01)

        // Tail padding should be silence.
        assertTrue(out.drop(sampleCount).all { it == 0f })
    }

    @Test
    fun doesNotBoostNearSilentRoomNoise() {
        val sampleCount = 800
        val quietHiss = FloatArray(sampleCount) { i -> if (i % 2 == 0) 0.005f else -0.005f }

        val out = IndicConformerEngine.preprocessAudio(quietHiss, IndicConformerEngine.SAMPLE_RATE)
        val peak = out.take(sampleCount).maxOf { abs(it) }
        assertTrue("Room hiss must not be amplified, got peak=$peak", peak < 0.01f)
    }

    @Test
    fun doesNotAmplifyFarFieldNoiseAndStricterVadRejectsLowRms() {
        val sampleCount = 800
        val farField = FloatArray(sampleCount) { i -> if (i % 2 == 0) 0.018f else -0.018f }
        val farOut = IndicConformerEngine.preprocessAudio(farField, IndicConformerEngine.SAMPLE_RATE)
        val farPeak = farOut.take(sampleCount).maxOf { abs(it) }
        assertTrue("Far-field sound must not be amplified, got $farPeak", farPeak < 0.03f)

        val lowChatter = FloatArray(sampleCount) { i -> if (i % 2 == 0) 0.04f else -0.04f }
        val lowOut = IndicConformerEngine.preprocessAudio(lowChatter, IndicConformerEngine.SAMPLE_RATE)
        val lowPeak = lowOut.take(sampleCount).maxOf { abs(it) }
        assertTrue("Low background chatter must not be amplified, got $lowPeak", lowPeak < 0.06f)
        assertTrue(lowOut.all { it in -0.99f..0.99f })

        val quietThreshold = SpeechInputController.computeVadThreshold(0.008f)
        assertTrue("Quiet-room VAD threshold should reject faint noise, got $quietThreshold", quietThreshold >= 0.032f)
        val noisyThreshold = SpeechInputController.computeVadThreshold(0.04f)
        assertTrue("Noisy-room VAD threshold should scale up, got $noisyThreshold", noisyThreshold >= 0.12f)
    }

    @Test
    fun speakerMediaAutoPauseIgnoresHeadsetsAndTtsTail() {
        // Call always pauses
        assertTrue(
            SpeechInputController.shouldPauseForExternalAudio(
                isInCallMode = true,
                isMusicActive = false,
                isHeadsetConnected = true,
                isOwnTtsActive = true,
                nowMs = 5000L,
                lastOwnTtsActiveAtMs = 4900L
            )
        )
        // Speaker media pauses when TTS is idle and 3s tail expired
        assertTrue(
            SpeechInputController.shouldPauseForExternalAudio(
                isInCallMode = false,
                isMusicActive = true,
                isHeadsetConnected = false,
                isOwnTtsActive = false,
                nowMs = 9000L,
                lastOwnTtsActiveAtMs = 5000L
            )
        )
        // Headset media does NOT pause
        assertFalse(
            SpeechInputController.shouldPauseForExternalAudio(
                isInCallMode = false,
                isMusicActive = true,
                isHeadsetConnected = true,
                isOwnTtsActive = false,
                nowMs = 9000L,
                lastOwnTtsActiveAtMs = 0L
            )
        )
        // Own TTS active does NOT trigger media pause
        assertFalse(
            SpeechInputController.shouldPauseForExternalAudio(
                isInCallMode = false,
                isMusicActive = true,
                isHeadsetConnected = false,
                isOwnTtsActive = true,
                nowMs = 5000L,
                lastOwnTtsActiveAtMs = 5000L
            )
        )
        // Short TTS tail (< 3000ms) does NOT false-pause
        assertFalse(
            SpeechInputController.shouldPauseForExternalAudio(
                isInCallMode = false,
                isMusicActive = true,
                isHeadsetConnected = false,
                isOwnTtsActive = false,
                nowMs = 7000L,
                lastOwnTtsActiveAtMs = 5000L
            )
        )
        assertTrue(SpeechInputController.isMediaPlaybackUsage(android.media.AudioAttributes.USAGE_MEDIA))
        assertTrue(SpeechInputController.isMediaPlaybackUsage(android.media.AudioAttributes.USAGE_GAME))
        assertFalse(SpeechInputController.isMediaPlaybackUsage(android.media.AudioAttributes.USAGE_ASSISTANT))
        assertFalse(SpeechInputController.isMediaPlaybackUsage(android.media.AudioAttributes.USAGE_NOTIFICATION))
        assertFalse(SpeechInputController.isMediaPlaybackUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION))
        // Quiet speaker does NOT pause
        assertFalse(
            SpeechInputController.shouldPauseForExternalAudio(
                isInCallMode = false,
                isMusicActive = false,
                isHeadsetConnected = false,
                isOwnTtsActive = false,
                nowMs = 5000L,
                lastOwnTtsActiveAtMs = 0L
            )
        )
    }

    @Test
    fun speechBandVadAcceptsVoiceAndRejectsRumbleHissAndWeakBursts() {
        val sr = IndicConformerEngine.SAMPLE_RATE.toDouble()
        val n = 512
        val threshold = SpeechInputController.computeVadThreshold(0.008f)

        // 1. Human vowel-like 800 Hz tone at normal speaking amplitude (0.16) -> MUST accept
        val voiceFilter = SpeechInputController.SpeechBandFilter()
        val voice = FloatArray(n) { i -> (0.16 * kotlin.math.sin(2.0 * Math.PI * 800.0 * i / sr)).toFloat() }
        voiceFilter.analyze(voice) // warm filter
        val voiceMetrics = voiceFilter.analyze(voice)
        assertTrue("Expected voice frame to pass VAD: $voiceMetrics", SpeechInputController.isVoiceLikeFrame(voiceMetrics, threshold))

        // 2. Loud 60 Hz AC/fan rumble (0.18) -> MUST reject
        val rumbleFilter = SpeechInputController.SpeechBandFilter()
        val rumble = FloatArray(n) { i -> (0.18 * kotlin.math.sin(2.0 * Math.PI * 60.0 * i / sr)).toFloat() }
        rumbleFilter.analyze(rumble)
        val rumbleMetrics = rumbleFilter.analyze(rumble)
        assertFalse("Expected low-frequency rumble to be rejected: $rumbleMetrics", SpeechInputController.isVoiceLikeFrame(rumbleMetrics, threshold))

        // 3. Loud 6.5 kHz hiss/clink (0.18) -> MUST reject (high ZCR + low speech-band ratio)
        val hissFilter = SpeechInputController.SpeechBandFilter()
        val hiss = FloatArray(n) { i -> (0.18 * kotlin.math.sin(2.0 * Math.PI * 6500.0 * i / sr)).toFloat() }
        hissFilter.analyze(hiss)
        val hissMetrics = hissFilter.analyze(hiss)
        assertFalse("Expected high-frequency hiss to be rejected: $hissMetrics", SpeechInputController.isVoiceLikeFrame(hissMetrics, threshold))

        // 4. Utterance SNR + voiced-ratio endpointing check
        assertTrue(SpeechInputController.isUtteranceValid(activeSpeechFrames = 14, bodySpeechFrames = 20, peakSpeechRms = 0.12f))
        assertFalse(SpeechInputController.isUtteranceValid(activeSpeechFrames = 14, bodySpeechFrames = 20, peakSpeechRms = 0.038f)) // too faint
        assertFalse(SpeechInputController.isUtteranceValid(activeSpeechFrames = 6, bodySpeechFrames = 10, peakSpeechRms = 0.12f)) // too short (<320ms)
        assertFalse(SpeechInputController.isUtteranceValid(activeSpeechFrames = 10, bodySpeechFrames = 60, peakSpeechRms = 0.12f)) // scattered noise
    }
}
