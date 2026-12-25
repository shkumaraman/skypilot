package com.example.accessibility

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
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
            val checked = if (node.isCheckable) node.isChecked else null
            val enabled = node.isEnabled
            val meaningful = clickable || editable || scrollable ||
                text.isNotEmpty() || desc.isNotEmpty() || hint.isNotEmpty()

            if (isOnScreen && meaningful) {
                val cx = rect.centerX().coerceIn(0, screenWidth)
                val cy = rect.centerY().coerceIn(0, screenHeight)
                val key = "$text|$desc|$hint|$clickable|$editable|$scrollable|${cx / 12}|${cy / 12}"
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
                            hint = hint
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
}
