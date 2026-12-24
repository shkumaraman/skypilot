package com.example.network

import com.example.model.ActionHistoryEntry
import com.example.model.AgentMode
import com.example.model.ScreenNode
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types

object PromptBuilder {

    private val moshi = Moshi.Builder().build()
    private val nodeListAdapter = moshi.adapter<List<Map<String, Any>>>(
        Types.newParameterizedType(List::class.java, Map::class.java)
    )

    fun buildSystemPrompt(
        mode: AgentMode,
        screenWidth: Int,
        screenHeight: Int
    ): String {
        val modeDirective = when (mode) {
            AgentMode.ACT -> "MODE=ACT: Choose executable actions directly to accomplish the user goal. Use ask_confirm before irreversible, financial, deletion, or message-send actions."
            AgentMode.GUIDE -> "MODE=GUIDE: Never click or mutate the screen. Prefer annotate(x,y,label,shape) to visually guide the user step by step, or done when complete."
        }
        return """
You are SkyPilot, an autonomous Android phone-use agent.
Screen dimensions: ${screenWidth}x${screenHeight} px (origin top-left).
$modeDirective

Respond with EXACTLY ONE JSON object and NO extra prose or markdown.
Allowed actions:
- {"action":"tap","x":540,"y":960,"reason":"..."}
- {"action":"long_press","x":540,"y":960,"reason":"..."}
- {"action":"swipe","x1":540,"y1":1500,"x2":540,"y2":500,"reason":"..."}
- {"action":"type","text":"hello","reason":"..."}
- {"action":"scroll","direction":"down","reason":"..."} (up|down|left|right)
- {"action":"back","reason":"..."}
- {"action":"home","reason":"..."}
- {"action":"recents","reason":"..."}
- {"action":"open_app","name_or_package":"Settings","reason":"..."}
- {"action":"annotate","x":540,"y":960,"label":"Tap here","shape":"circle","reason":"..."} (circle|arrow|ring|label)
- {"action":"ask_confirm","reason":"About to send message"}
- {"action":"done","summary":"Finished task"}

Rules:
1. Pick coordinates strictly from the UI tree or attached frame inside [0..$screenWidth, 0..$screenHeight].
2. Review recent history to avoid repeating failed or identical actions.
3. If a barge-in instruction is present, prioritize it immediately over older plans.
4. Keep reason/label concise (under 10 words).
        """.trimIndent()
    }

    fun buildUserPrompt(
        goal: String,
        latestBargeIn: String?,
        stepNumber: Int,
        maxSteps: Int,
        foregroundPackage: String,
        history: List<ActionHistoryEntry>,
        nodes: List<ScreenNode>,
        hasImageFrame: Boolean
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Goal: $goal")
        if (!latestBargeIn.isNullOrBlank()) {
            sb.appendLine("URGENT BARGE-IN UPDATE: $latestBargeIn")
        }
        sb.appendLine("Step: $stepNumber/$maxSteps | App: $foregroundPackage")
        val loopWarning = detectLoopWarning(history)
        if (loopWarning != null) {
            sb.appendLine("WARNING: $loopWarning")
        }
        sb.appendLine("Recent actions:")
        if (history.isEmpty()) {
            sb.appendLine("- (none yet)")
        } else {
            history.takeLast(8).forEach { entry ->
                sb.appendLine("- #${entry.stepNumber} ${entry.signature} => ${entry.outcome}")
            }
        }
        if (hasImageFrame) {
            sb.appendLine("A live screenshot JPEG frame is attached for visual context.")
        }
        sb.appendLine("UI tree nodes JSON:")
        sb.append(encodeNodes(nodes))
        return sb.toString()
    }

    fun encodeNodes(nodes: List<ScreenNode>): String {
        val compact = nodes.take(90).map { node ->
            buildMap<String, Any> {
                put("i", node.index)
                if (node.text.isNotEmpty()) put("t", node.text.take(64))
                if (node.contentDescription.isNotEmpty()) put("d", node.contentDescription.take(64))
                if (node.resourceId.isNotEmpty()) put("r", node.resourceId.substringAfterLast('/'))
                if (node.className.isNotEmpty()) put("c", node.className.substringAfterLast('.'))
                if (node.clickable) put("click", true)
                if (node.editable) put("edit", true)
                put("x", node.x)
                put("y", node.y)
            }
        }
        return nodeListAdapter.toJson(compact)
    }

    fun detectLoopWarning(history: List<ActionHistoryEntry>): String? {
        if (history.size < 2) return null
        val recent = history.takeLast(4)
        val counts = recent.groupingBy { it.signature }.eachCount()
        val repeated = counts.entries.firstOrNull { it.value >= 2 }
        return if (repeated != null) {
            "Action ${repeated.key} already ran ${repeated.value} times recently. Choose a different approach."
        } else {
            null
        }
    }
}
