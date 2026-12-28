package com.example

import com.example.model.AgentAction
import com.example.network.ActionJsonParser
import com.example.network.ParseResult
import com.example.network.PromptBuilder
import com.example.network.PromptRagEngine
import com.example.vision.EditingFrameEnhancer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditingSupportTest {

    @Test
    fun needsEditingDetectsGoalsAndEditorApps() {
        assertTrue(PromptRagEngine.needsEditing("crop only the character", "com.android.launcher"))
        assertTrue(PromptRagEngine.needsEditing("timeline trim karo", "com.android.launcher"))
        assertTrue(PromptRagEngine.needsEditing("फोटो क्रॉप करो", "com.android.launcher"))
        assertTrue(PromptRagEngine.needsEditing("do something", "com.google.android.apps.photos"))
        assertTrue(PromptRagEngine.needsEditing("adjust", "com.lemon.lvoverseas"))
        assertFalse(PromptRagEngine.needsEditing("send hi to Aman on WhatsApp", "com.whatsapp"))
    }

    @Test
    fun dragAllowsZeroHoldMsForSmoothHandleMoves() {
        val parsed = ActionJsonParser.parse(
            """{"action":"drag","x1":100,"y1":500,"x2":420,"y2":500,"hold_ms":0,"reason":"Move crop corner"}""",
            1080,
            2400
        )
        assertTrue(parsed is ParseResult.Success)
        val action = (parsed as ParseResult.Success).action as AgentAction.Drag
        assertEquals(0L, action.holdMs)
    }

    @Test
    fun editingActionsBlockIncludesDragEvenOnSparseScreen() {
        val block = PromptRagEngine.selectActionsBlock(
            goal = "crop subject",
            foregroundPackage = "com.google.android.apps.photos",
            nodes = emptyList(),
            hasCanvas = false,
            stepNumber = 1,
            recoveryHint = null,
            ownPackageName = "com.ska.skypilot"
        )
        assertTrue(block.contains("drag{"))
        assertTrue(block.contains("pinch_zoom{"))
    }

    @Test
    fun promptAddsGridHintOnlyForEditingTasks() {
        val normalPrompt = PromptBuilder.buildUserPrompt(
            goal = "Check settings",
            latestBargeIn = null,
            stepNumber = 1,
            maxSteps = 20,
            foregroundPackage = "com.android.settings",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = true,
            editingGridAttached = false
        )
        assertFalse(normalPrompt.contains("hold_ms:0"))

        val editPrompt = PromptBuilder.buildUserPrompt(
            goal = "Crop character",
            latestBargeIn = null,
            stepNumber = 1,
            maxSteps = 20,
            foregroundPackage = "com.google.android.apps.photos",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = true,
            editingGridAttached = true
        )
        assertTrue(editPrompt.contains("hold_ms:0"))
        assertTrue(editPrompt.contains("px grid"))
    }

    @Test
    fun editingFrameEnhancerSpecsAndScalingAreAccurate() {
        val specs = EditingFrameEnhancer.gridLineSpecs()
        assertEquals(9, specs.size)
        assertTrue(specs.single { it.isCenter }.normPos == 500)
        assertEquals(4, specs.count { it.isMajor })

        val (w, h) = EditingFrameEnhancer.computeTargetDimensions(1080, 2400, EditingFrameEnhancer.EDITING_MAX_EDGE)
        assertEquals(1080, h)
        assertEquals(486, w)
    }
}
