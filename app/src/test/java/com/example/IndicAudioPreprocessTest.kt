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
    fun boostsFarFieldSpeechAndCapsGainWithoutClipping() {
        val sampleCount = 800
        val farField = FloatArray(sampleCount) { i -> if (i % 2 == 0) 0.018f else -0.018f }
        val farOut = IndicConformerEngine.preprocessAudio(farField, IndicConformerEngine.SAMPLE_RATE)
        val farPeak = farOut.take(sampleCount).maxOf { abs(it) }
        // Far-field speech ~0.018 boosted up to ~0.22 (12x cap, well above unboosted level)
        assertTrue("Expected far-field speech boost ~0.22, got $farPeak", farPeak in 0.18f..0.26f)

        val veryQuietWithSpike = FloatArray(sampleCount) { i ->
            if (i % 2 == 0) 0.04f else -0.04f
        }
        val out = IndicConformerEngine.preprocessAudio(veryQuietWithSpike, IndicConformerEngine.SAMPLE_RATE)
        // Peak 0.04 boosted by maxGain=12 -> ~0.48 (not blown up to 0.80).
        val peak = out.take(sampleCount).maxOf { abs(it) }
        assertTrue("Expected capped gain peak ~0.48, got $peak", peak in 0.42f..0.54f)
        assertTrue(out.all { it in -0.99f..0.99f })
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
        // Speaker media pauses when TTS is idle and tail expired
        assertTrue(
            SpeechInputController.shouldPauseForExternalAudio(
                isInCallMode = false,
                isMusicActive = true,
                isHeadsetConnected = false,
                isOwnTtsActive = false,
                nowMs = 5000L,
                lastOwnTtsActiveAtMs = 3000L
            )
        )
        // Headset media does NOT pause
        assertFalse(
            SpeechInputController.shouldPauseForExternalAudio(
                isInCallMode = false,
                isMusicActive = true,
                isHeadsetConnected = true,
                isOwnTtsActive = false,
                nowMs = 5000L,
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
        // Short TTS tail (< 1200ms) does NOT false-pause
        assertFalse(
            SpeechInputController.shouldPauseForExternalAudio(
                isInCallMode = false,
                isMusicActive = true,
                isHeadsetConnected = false,
                isOwnTtsActive = false,
                nowMs = 5800L,
                lastOwnTtsActiveAtMs = 5000L
            )
        )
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
}
