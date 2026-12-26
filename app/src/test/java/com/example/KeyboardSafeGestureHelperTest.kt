package com.example

import com.example.accessibility.KeyboardSafeGestureHelper
import com.example.accessibility.ScreenBounds
import com.example.model.ScrollDirection
import com.example.network.PromptBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSafeGestureHelperTest {

    private val screenW = 1080
    private val screenH = 2400
    private val portraitIme = ScreenBounds(left = 0, top = 1480, right = 1080, bottom = 2400)

    @Test
    fun scrollStaysDefaultWhenKeyboardClosed() {
        val down = KeyboardSafeGestureHelper.computeScrollSwipe(ScrollDirection.DOWN, screenW, screenH, null)
        assertNotNull(down)
        assertEquals(screenW / 2, down!!.x1)
        assertEquals((screenH * 0.74f).toInt(), down.y1)
        assertEquals((screenH * 0.28f).toInt(), down.y2)
        assertFalse(down.adjustedForKeyboard)
    }

    @Test
    fun scrollStaysStrictlyAboveOpenKeyboard() {
        val pad = KeyboardSafeGestureHelper.keyboardPaddingPx(screenH)
        val safeCeiling = portraitIme.top - pad

        val down = KeyboardSafeGestureHelper.computeScrollSwipe(ScrollDirection.DOWN, screenW, screenH, portraitIme)!!
        assertTrue(down.adjustedForKeyboard)
        assertTrue("start y=${down.y1} must be above $safeCeiling", down.y1 <= safeCeiling)
        assertTrue("end y=${down.y2} must be above $safeCeiling", down.y2 <= safeCeiling)
        assertTrue(down.y1 > down.y2)

        val up = KeyboardSafeGestureHelper.computeScrollSwipe(ScrollDirection.UP, screenW, screenH, portraitIme)!!
        assertTrue(up.adjustedForKeyboard)
        assertTrue(up.y1 <= safeCeiling && up.y2 <= safeCeiling)
        assertTrue(up.y2 > up.y1)

        val left = KeyboardSafeGestureHelper.computeScrollSwipe(ScrollDirection.LEFT, screenW, screenH, portraitIme)!!
        assertTrue(left.adjustedForKeyboard)
        assertTrue(left.y1 <= safeCeiling && left.y2 <= safeCeiling)
    }

    @Test
    fun swipeTouchingKeyboardIsShiftedAboveKeyboardPreservingDirection() {
        val pad = KeyboardSafeGestureHelper.keyboardPaddingPx(screenH)
        val safeCeiling = portraitIme.top - pad

        // Start inside keyboard, swipe up (scroll down a form).
        val upSwipe = KeyboardSafeGestureHelper.adjustSwipeForKeyboard(
            x1 = 540, y1 = 1950, x2 = 540, y2 = 900,
            screenWidth = screenW, screenHeight = screenH, keyboard = portraitIme
        )!!
        assertTrue(upSwipe.adjustedForKeyboard)
        assertTrue(upSwipe.y1 <= safeCeiling && upSwipe.y2 <= safeCeiling)
        assertTrue(upSwipe.y1 > upSwipe.y2)

        // End inside keyboard, swipe down (scroll up a form).
        val downSwipe = KeyboardSafeGestureHelper.adjustSwipeForKeyboard(
            x1 = 540, y1 = 600, x2 = 540, y2 = 1900,
            screenWidth = screenW, screenHeight = screenH, keyboard = portraitIme
        )!!
        assertTrue(downSwipe.adjustedForKeyboard)
        assertTrue(downSwipe.y1 <= safeCeiling && downSwipe.y2 <= safeCeiling)
        assertTrue(downSwipe.y2 > downSwipe.y1)

        // Horizontal swipe directly on keyboard.
        val horizSwipe = KeyboardSafeGestureHelper.adjustSwipeForKeyboard(
            x1 = 880, y1 = 1900, x2 = 180, y2 = 1900,
            screenWidth = screenW, screenHeight = screenH, keyboard = portraitIme
        )!!
        assertTrue(horizSwipe.adjustedForKeyboard)
        assertTrue(horizSwipe.y1 <= safeCeiling && horizSwipe.y2 <= safeCeiling)
        assertTrue(horizSwipe.x1 > horizSwipe.x2)
    }

    @Test
    fun swipeAboveKeyboardRemainsUnchanged() {
        val safe = KeyboardSafeGestureHelper.adjustSwipeForKeyboard(
            x1 = 540, y1 = 1100, x2 = 540, y2 = 400,
            screenWidth = screenW, screenHeight = screenH, keyboard = portraitIme
        )!!
        assertFalse(safe.adjustedForKeyboard)
        assertEquals(1100, safe.y1)
        assertEquals(400, safe.y2)
    }

    @Test
    fun returnsNullWhenKeyboardLeavesInsufficientSpace() {
        val hugeIme = ScreenBounds(left = 0, top = 210, right = 1080, bottom = 1080)
        val swipe = KeyboardSafeGestureHelper.adjustSwipeForKeyboard(
            x1 = 540, y1 = 700, x2 = 540, y2 = 300,
            screenWidth = 1080, screenHeight = 1080, keyboard = hugeIme
        )
        assertNull(swipe)

        val scroll = KeyboardSafeGestureHelper.computeScrollSwipe(
            ScrollDirection.DOWN, screenWidth = 1080, screenHeight = 1080, keyboard = hugeIme
        )
        assertNull(scroll)
    }

    @Test
    fun promptIncludesKeyboardLineOnlyWhenOpen() {
        val closedPrompt = PromptBuilder.buildUserPrompt(
            goal = "Fill form",
            latestBargeIn = null,
            stepNumber = 2,
            maxSteps = 10,
            foregroundPackage = "com.android.chrome",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false,
            keyboardTopPx = null
        )
        assertFalse(closedPrompt.contains("Keyboard: OPEN"))

        val openPrompt = PromptBuilder.buildUserPrompt(
            goal = "Fill form",
            latestBargeIn = null,
            stepNumber = 2,
            maxSteps = 10,
            foregroundPackage = "com.android.chrome",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false,
            keyboardTopPx = 1480
        )
        assertTrue(openPrompt.contains("Keyboard: OPEN (y>=1480; keep swipes above y=1444)"))
    }
}
