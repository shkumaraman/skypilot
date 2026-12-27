package com.example.accessibility

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.example.model.CanvasBounds
import com.example.model.ScreenNode

internal fun AccessibilityNodeInfo.safeRecycle() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        @Suppress("DEPRECATION")
        recycle()
    }
}

object UiTreeExtractor {

    private const val MAX_NODES = 110
    private const val MAX_DEPTH = 30

    private val CANVAS_KEYWORDS = listOf(
        "surfaceview",
        "glsurfaceview",
        "textureview",
        "canvas",
        "draw",
        "paint",
        "sketch",
        "ink",
        "doodle",
        "whiteboard",
        "scribble",
        "drawing"
    )

    fun extract(
        root: AccessibilityNodeInfo?,
        screenWidth: Int,
        screenHeight: Int,
        skipPackageName: String? = null
    ): List<ScreenNode> {
        if (root == null) return emptyList()
        val results = mutableListOf<ScreenNode>()
        val seenKeys = HashSet<String>()
        val rect = Rect()

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_DEPTH || results.size >= MAX_NODES) return
            if (!node.isVisibleToUser) return
            val pkg = node.packageName?.toString()
            if (skipPackageName != null && pkg == skipPackageName && depth == 0) {
                return
            }

            node.getBoundsInScreen(rect)
            val isOnScreen = rect.width() > 4 &&
                rect.height() > 4 &&
                rect.right > 0 &&
                rect.bottom > 0 &&
                rect.left < screenWidth &&
                rect.top < screenHeight

            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString()?.trim().orEmpty()
            } else {
                ""
            }
            val resId = node.viewIdResourceName?.trim().orEmpty()
            val cls = node.className?.toString()?.trim().orEmpty()
            val clickable = node.isClickable || node.isLongClickable || node.isCheckable
            val editable = node.isEditable
            val scrollable = node.isScrollable
            val selected = node.isSelected
            val checked = if (node.isCheckable) {
                if (Build.VERSION.SDK_INT >= 36) {
                    when (node.checked) {
                        AccessibilityNodeInfo.CHECKED_STATE_TRUE -> true
                        AccessibilityNodeInfo.CHECKED_STATE_FALSE -> false
                        else -> null
                    }
                } else {
                    @Suppress("DEPRECATION")
                    node.isChecked
                }
            } else {
                null
            }
            val enabled = node.isEnabled

            val isCanvasSurface = isOnScreen &&
                rect.width() >= (screenWidth * 0.42f).toInt() &&
                rect.height() >= (screenHeight * 0.28f).toInt() &&
                matchesCanvasView(cls, resId)

            val meaningful = clickable || editable || scrollable || isCanvasSurface ||
                text.isNotEmpty() || desc.isNotEmpty() || hint.isNotEmpty()

            if (isOnScreen && meaningful) {
                val maxX = (screenWidth - 1).coerceAtLeast(0)
                val maxY = (screenHeight - 1).coerceAtLeast(0)
                val visLeft = rect.left.coerceIn(0, maxX)
                val visTop = rect.top.coerceIn(0, maxY)
                val visRight = rect.right.coerceIn(visLeft, maxX)
                val visBottom = rect.bottom.coerceIn(visTop, maxY)
                val cx = (visLeft + visRight) / 2
                val cy = (visTop + visBottom) / 2
                val effectiveHint = if (isCanvasSurface && hint.isEmpty() && text.isEmpty() && desc.isEmpty()) {
                    "canvas_surface"
                } else {
                    hint
                }
                val key = "$text|$desc|$effectiveHint|$clickable|$editable|$scrollable|${cx / 12}|${cy / 12}"
                if (seenKeys.add(key)) {
                    results.add(
                        ScreenNode(
                            index = results.size,
                            text = text,
                            contentDescription = desc,
                            resourceId = resId,
                            className = cls,
                            clickable = clickable,
                            editable = editable,
                            x = cx,
                            y = cy,
                            scrollable = scrollable,
                            selected = selected,
                            checked = checked,
                            enabled = enabled,
                            hint = effectiveHint,
                            left = visLeft,
                            top = visTop,
                            right = visRight,
                            bottom = visBottom
                        )
                    )
                }
            }

            val childCount = node.childCount
            for (i in 0 until childCount) {
                if (results.size >= MAX_NODES) break
                val child = node.getChild(i) ?: continue
                try {
                    traverse(child, depth + 1)
                } finally {
                    if (child !== node) {
                        child.safeRecycle()
                    }
                }
            }
        }

        traverse(root, 0)
        return results
    }

    fun inferCanvasBounds(
        nodes: List<ScreenNode>,
        screenWidth: Int,
        screenHeight: Int
    ): CanvasBounds {
        val w = screenWidth.coerceAtLeast(1)
        val h = screenHeight.coerceAtLeast(1)
        val edgeMarginX = maxOf(48, (w * 0.07f).toInt())
        val defaultTop = (h * 0.16f).toInt()
        val defaultBottom = (h * 0.82f).toInt()

        val explicitCanvas = nodes.filter { n ->
            val nw = n.right - n.left
            val nh = n.bottom - n.top
            nw >= (w * 0.40f).toInt() &&
                nh >= (h * 0.25f).toInt() &&
                (n.hint == "canvas_surface" || matchesCanvasView(n.className, n.resourceId))
        }.maxByOrNull { (it.right - it.left).toLong() * (it.bottom - it.top).toLong() }

        val topChromeBottom = nodes.asSequence()
            .filter { n ->
                n !== explicitCanvas &&
                    !n.scrollable &&
                    (n.clickable || n.text.isNotEmpty() || n.contentDescription.isNotEmpty()) &&
                    n.y in 1..(h * 0.30f).toInt() &&
                    (n.bottom - n.top) < (h * 0.22f).toInt()
            }
            .map { maxOf(it.bottom, it.y + 26) }
            .filter { it <= (h * 0.36f).toInt() }
            .maxOrNull()

        val bottomChromeTop = nodes.asSequence()
            .filter { n ->
                n !== explicitCanvas &&
                    !n.scrollable &&
                    (n.clickable || n.text.isNotEmpty() || n.contentDescription.isNotEmpty()) &&
                    n.y in (h * 0.68f).toInt() until h &&
                    (n.bottom - n.top) < (h * 0.22f).toInt()
            }
            .map { minOf(it.top, it.y - 26) }
            .filter { it >= (h * 0.62f).toInt() }
            .minOrNull()

        val padY = maxOf(24, (h * 0.02f).toInt())
        val minLeft = explicitCanvas?.left?.coerceAtLeast(edgeMarginX) ?: edgeMarginX
        val maxRight = explicitCanvas?.right?.coerceAtMost(w - edgeMarginX) ?: (w - edgeMarginX)
        val rawTop = maxOf(explicitCanvas?.top ?: 0, topChromeBottom ?: defaultTop) + padY
        val rawBottom = minOf(explicitCanvas?.bottom ?: h, bottomChromeTop ?: defaultBottom) - padY

        val safeWidth = maxRight - minLeft
        val safeHeight = rawBottom - rawTop

        return if (safeWidth >= (w * 0.40f).toInt() && safeHeight >= (h * 0.24f).toInt()) {
            CanvasBounds(
                left = minLeft,
                top = rawTop,
                right = maxRight,
                bottom = rawBottom,
                detectedBy = if (explicitCanvas != null) "canvas_view" else "safe_area"
            )
        } else {
            CanvasBounds(
                left = edgeMarginX,
                top = defaultTop,
                right = (w - edgeMarginX).coerceAtLeast(edgeMarginX + 1),
                bottom = defaultBottom.coerceAtLeast(defaultTop + 1),
                detectedBy = "fallback"
            )
        }
    }

    private fun matchesCanvasView(className: String, resourceId: String): Boolean {
        val combined = "$className $resourceId".lowercase()
        return CANVAS_KEYWORDS.any { combined.contains(it) }
    }
}
