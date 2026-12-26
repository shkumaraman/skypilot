package com.example.accessibility

import com.example.model.ScrollDirection
import kotlin.math.abs

data class ScreenBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)

    fun contains(x: Int, y: Int, pad: Int = 0): Boolean {
        return x in (left - pad)..(right + pad) && y in (top - pad)..(bottom + pad)
    }
}

data class SwipeCoords(
    val x1: Int,
    val y1: Int,
    val x2: Int,
    val y2: Int,
    val adjustedForKeyboard: Boolean = false
)

object KeyboardSafeGestureHelper {

    private const val MIN_KEYBOARD_WIDTH_PX = 120
    private const val MIN_KEYBOARD_HEIGHT_PX = 120
    private const val MIN_SAFE_SWIPE_SPAN_PX = 100
    private const val MIN_SCROLL_SPAN_PX = 120

    fun isActiveKeyboardBounds(
        ime: ScreenBounds?,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (ime == null || screenWidth <= 0 || screenHeight <= 0) return false
        if (ime.width < MIN_KEYBOARD_WIDTH_PX || ime.height < MIN_KEYBOARD_HEIGHT_PX) return false
        if (ime.left >= screenWidth || ime.right <= 0) return false
        if (ime.top >= screenHeight - 80 || ime.bottom <= 80) return false
        // Ignore abnormal OEM full-screen IME reporting so gestures are not permanently blocked.
        if (ime.height >= (screenHeight * 0.85f).toInt()) return false
        return true
    }

    fun isDockedBottomKeyboard(
        ime: ScreenBounds,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        return ime.width >= (screenWidth * 0.55f).toInt() &&
            ime.bottom >= (screenHeight * 0.82f).toInt()
    }

    fun keyboardPaddingPx(screenHeight: Int): Int {
        return maxOf(24, (screenHeight * 0.025f).toInt())
    }

    fun computeSafeScrollArea(
        screenWidth: Int,
        screenHeight: Int,
        keyboard: ScreenBounds?
    ): ScreenBounds {
        val defaultTop = (screenHeight * 0.12f).toInt()
        val defaultBottom = (screenHeight * 0.82f).toInt()
        if (!isActiveKeyboardBounds(keyboard, screenWidth, screenHeight)) {
            return ScreenBounds(0, defaultTop, screenWidth, defaultBottom)
        }
        val ime = keyboard!!
        val pad = keyboardPaddingPx(screenHeight)
        val safeBottom = if (isDockedBottomKeyboard(ime, screenWidth, screenHeight)) {
            (ime.top - pad).coerceAtMost(defaultBottom)
        } else {
            defaultBottom
        }
        val safeTop = if (safeBottom - defaultTop < 180) {
            (screenHeight * 0.06f).toInt()
        } else {
            defaultTop
        }
        return ScreenBounds(0, safeTop, screenWidth, safeBottom)
    }

    fun computeScrollSwipe(
        direction: ScrollDirection,
        screenWidth: Int,
        screenHeight: Int,
        keyboard: ScreenBounds?
    ): SwipeCoords? {
        if (!isActiveKeyboardBounds(keyboard, screenWidth, screenHeight)) {
            return when (direction) {
                ScrollDirection.DOWN -> SwipeCoords(
                    screenWidth / 2,
                    (screenHeight * 0.74f).toInt(),
                    screenWidth / 2,
                    (screenHeight * 0.28f).toInt()
                )
                ScrollDirection.UP -> SwipeCoords(
                    screenWidth / 2,
                    (screenHeight * 0.28f).toInt(),
                    screenWidth / 2,
                    (screenHeight * 0.74f).toInt()
                )
                ScrollDirection.RIGHT -> SwipeCoords(
                    (screenWidth * 0.80f).toInt(),
                    screenHeight / 2,
                    (screenWidth * 0.20f).toInt(),
                    screenHeight / 2
                )
                ScrollDirection.LEFT -> SwipeCoords(
                    (screenWidth * 0.20f).toInt(),
                    screenHeight / 2,
                    (screenWidth * 0.80f).toInt(),
                    screenHeight / 2
                )
            }
        }

        val ime = keyboard!!
        val pad = keyboardPaddingPx(screenHeight)
        val safe = computeSafeScrollArea(screenWidth, screenHeight, ime)
        val span = safe.bottom - safe.top

        return when (direction) {
            ScrollDirection.DOWN, ScrollDirection.UP -> {
                if (span < MIN_SCROLL_SPAN_PX) return null
                val insetBottom = (span * 0.10f).toInt()
                val insetTop = (span * 0.12f).toInt()
                val yBottom = (safe.bottom - insetBottom).coerceIn(safe.top + 60, safe.bottom)
                val yTop = (safe.top + insetTop).coerceIn(safe.top, yBottom - 60)
                if (yBottom - yTop < 60) return null
                val midX = resolveClearX(screenWidth / 2, yBottom, yTop, screenWidth, ime, pad)
                if (direction == ScrollDirection.DOWN) {
                    SwipeCoords(midX, yBottom, midX, yTop, adjustedForKeyboard = true)
                } else {
                    SwipeCoords(midX, yTop, midX, yBottom, adjustedForKeyboard = true)
                }
            }
            ScrollDirection.RIGHT, ScrollDirection.LEFT -> {
                if (span < 60) return null
                var midY = (safe.top + safe.bottom) / 2
                if (ime.contains(screenWidth / 2, midY, pad)) {
                    midY = (ime.top - pad).coerceAtLeast(safe.top)
                }
                if (midY < safe.top || ime.contains(screenWidth / 2, midY, pad / 2)) return null
                val xRight = (screenWidth * 0.80f).toInt()
                val xLeft = (screenWidth * 0.20f).toInt()
                if (direction == ScrollDirection.RIGHT) {
                    SwipeCoords(xRight, midY, xLeft, midY, adjustedForKeyboard = true)
                } else {
                    SwipeCoords(xLeft, midY, xRight, midY, adjustedForKeyboard = true)
                }
            }
        }
    }

    fun adjustSwipeForKeyboard(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        screenWidth: Int,
        screenHeight: Int,
        keyboard: ScreenBounds?
    ): SwipeCoords? {
        if (!isActiveKeyboardBounds(keyboard, screenWidth, screenHeight)) {
            return SwipeCoords(x1, y1, x2, y2, adjustedForKeyboard = false)
        }
        val ime = keyboard!!
        val pad = keyboardPaddingPx(screenHeight)
        val startHits = ime.contains(x1, y1, pad)
        val endHits = ime.contains(x2, y2, pad)
        if (!startHits && !endHits) {
            return SwipeCoords(x1, y1, x2, y2, adjustedForKeyboard = false)
        }

        val safeTop = (screenHeight * 0.08f).toInt()
        val safeMaxY = (ime.top - pad).coerceAtLeast(safeTop)
        val availableSpan = safeMaxY - safeTop
        if (availableSpan < MIN_SAFE_SWIPE_SPAN_PX) {
            return null
        }

        val dx = x2 - x1
        val dy = y2 - y1
        val clampedX1 = x1.coerceIn(10, (screenWidth - 10).coerceAtLeast(10))
        val clampedX2 = x2.coerceIn(10, (screenWidth - 10).coerceAtLeast(10))

        return if (abs(dy) >= abs(dx)) {
            val desiredDist = abs(dy).coerceIn(
                minOf(140, availableSpan),
                maxOf(minOf(140, availableSpan), (availableSpan * 0.80f).toInt())
            )
            val newY1: Int
            val newY2: Int
            if (dy <= 0) {
                newY1 = y1.coerceIn(safeTop + desiredDist, safeMaxY)
                newY2 = (newY1 - desiredDist).coerceAtLeast(safeTop)
            } else {
                newY2 = y2.coerceIn(safeTop + desiredDist, safeMaxY)
                newY1 = (newY2 - desiredDist).coerceAtLeast(safeTop)
            }
            if (abs(newY2 - newY1) < MIN_SAFE_SWIPE_SPAN_PX) {
                return null
            }
            SwipeCoords(clampedX1, newY1, clampedX2, newY2, adjustedForKeyboard = true)
        } else {
            val shiftedY = minOf(y1, y2).coerceIn(safeTop, safeMaxY)
            val deltaY = (shiftedY - minOf(y1, y2))
            val newY1 = (y1 + deltaY).coerceIn(safeTop, safeMaxY)
            val newY2 = (y2 + deltaY).coerceIn(safeTop, safeMaxY)
            SwipeCoords(clampedX1, newY1, clampedX2, newY2, adjustedForKeyboard = true)
        }
    }

    private fun resolveClearX(
        defaultX: Int,
        y1: Int,
        y2: Int,
        screenWidth: Int,
        ime: ScreenBounds,
        pad: Int
    ): Int {
        if (!ime.contains(defaultX, y1, pad) && !ime.contains(defaultX, y2, pad)) {
            return defaultX
        }
        val leftCandidate = (screenWidth * 0.18f).toInt()
        if (!ime.contains(leftCandidate, y1, pad) && !ime.contains(leftCandidate, y2, pad)) {
            return leftCandidate
        }
        val rightCandidate = (screenWidth * 0.82f).toInt()
        if (!ime.contains(rightCandidate, y1, pad) && !ime.contains(rightCandidate, y2, pad)) {
            return rightCandidate
        }
        return defaultX
    }
}
