package com.example

import com.example.voice.IndicConformerEngine
import org.junit.Assert.assertEquals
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

        // Quiet signal should be boosted toward target peak (~0.78) after removing DC offset.
        val peak = out.take(sampleCount).maxOf { abs(it) }
        assertTrue("Expected boosted peak near 0.78, got $peak", peak in 0.72f..0.82f)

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
    fun capsGainAndPreventsClipping() {
        val sampleCount = 800
        val veryQuietWithSpike = FloatArray(sampleCount) { i ->
            when {
                i % 2 == 0 -> 0.04f
                else -> -0.04f
            }
        }
        val out = IndicConformerEngine.preprocessAudio(veryQuietWithSpike, IndicConformerEngine.SAMPLE_RATE)
        // Peak 0.04 boosted by maxGain=6 -> 0.24 (not blown up to 0.78).
        val peak = out.take(sampleCount).maxOf { abs(it) }
        assertTrue("Expected capped gain peak ~0.24, got $peak", peak in 0.20f..0.28f)
        assertTrue(out.all { it in -0.99f..0.99f })
    }
}
