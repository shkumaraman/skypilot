package com.example

import com.example.model.AgentConfig
import com.example.network.PromptBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlimitedStepsTest {

    @Test
    fun defaultsToUnlimitedAndNormalizesManualCaps() {
        val defaultConfig = AgentConfig()
        assertEquals(AgentConfig.UNLIMITED_MAX_STEPS, defaultConfig.maxSteps)
        assertTrue(defaultConfig.isUnlimitedSteps)

        assertEquals(0, AgentConfig.normalizeMaxSteps(0))
        assertEquals(0, AgentConfig.normalizeMaxSteps(-5))
        assertEquals(AgentConfig.MIN_MAX_STEPS, AgentConfig.normalizeMaxSteps(1))
        assertEquals(35, AgentConfig.normalizeMaxSteps(35))
        assertEquals(AgentConfig.MAX_MAX_STEPS, AgentConfig.normalizeMaxSteps(999))
        assertFalse(AgentConfig(maxSteps = 25).isUnlimitedSteps)
    }

    @Test
    fun promptOmitsDenominatorInUnlimitedMode() {
        val unlimitedPrompt = PromptBuilder.buildUserPrompt(
            goal = "Fill all form fields",
            latestBargeIn = null,
            stepNumber = 32,
            maxSteps = AgentConfig.UNLIMITED_MAX_STEPS,
            foregroundPackage = "com.android.chrome",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false
        )
        assertTrue(unlimitedPrompt.contains("Step: 32 | App: com.android.chrome"))
        assertFalse(unlimitedPrompt.contains("Step: 32/"))

        val cappedPrompt = PromptBuilder.buildUserPrompt(
            goal = "Fill all form fields",
            latestBargeIn = null,
            stepNumber = 4,
            maxSteps = 25,
            foregroundPackage = "com.android.chrome",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false
        )
        assertTrue(cappedPrompt.contains("Step: 4/25 | App: com.android.chrome"))
    }
}
