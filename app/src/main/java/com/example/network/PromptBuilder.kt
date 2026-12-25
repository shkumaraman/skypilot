package com.example.network

import com.example.model.ActionHistoryEntry
import com.example.model.ScreenNode
import com.example.model.UserMemoryProfile
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types

object PromptBuilder {

    private val moshi = Moshi.Builder().build()
    private val nodeListAdapter = moshi.adapter<List<Map<String, Any>>>(
        Types.newParameterizedType(List::class.java, Map::class.java)
    )

    fun buildSystemPrompt(
        screenWidth: Int,
        screenHeight: Int
    ): String {
        return """
You are SkyPilot, a fast autonomous Android phone-use agent controlled by voice and text.
Understand commands spoken or typed in English, Hindi (Devanagari), or Hinglish seamlessly.
Screen dimensions: ${screenWidth}x${screenHeight} px (origin top-left).
Always act directly on screen to complete the user's spoken or typed goal immediately.

Respond with EXACTLY ONE JSON object and NO extra prose or markdown.
Allowed actions:
- {"action":"tap","x":540,"y":960,"reason":"..."}
- {"action":"double_tap","x":540,"y":960,"reason":"Like reel or zoom"}
- {"action":"long_press","x":540,"y":960,"reason":"..."}
- {"action":"swipe","x1":540,"y1":1500,"x2":540,"y2":500,"reason":"..."}
- {"action":"drag","x1":200,"y1":1400,"x2":800,"y2":1400,"hold_ms":350,"reason":"Adjust slider or crop"}
- {"action":"pinch_zoom","x":540,"y":1100,"direction":"in","span":380,"reason":"Zoom photo or map"} (in|out)
- {"action":"draw_path","points":[{"x":240,"y":800},{"x":780,"y":800},{"x":510,"y":1300}],"duration_ms":800,"reason":"Sketch on canvas"}
- {"action":"type","text":"hello","reason":"..."}
- {"action":"clear_text","reason":"Clear input box"}
- {"action":"select_all","reason":"Select all text in field"}
- {"action":"copy_selection","reason":"Copy focused or selected text"}
- {"action":"paste","reason":"Paste clipboard text here"}
- {"action":"press_enter","reason":"Submit search or form"}
- {"action":"scroll","direction":"down","reason":"..."} (up|down|left|right)
- {"action":"back","reason":"..."}
- {"action":"home","reason":"..."}
- {"action":"recents","reason":"..."}
- {"action":"open_app","name_or_package":"Settings","reason":"..."}
- {"action":"open_url","url":"https://example.com","reason":"Open site in browser"}
- {"action":"web_search","query":"weather delhi","reason":"Search in browser"}
- {"action":"open_settings","section":"wifi","reason":"Open settings page"} (wifi|bluetooth|display|sound|battery|apps|storage|accessibility|main)
- {"action":"clipboard_set","text":"copied text","reason":"Copy to clipboard"}
- {"action":"share_text","text":"hello","reason":"Open Android share sheet"}
- {"action":"volume","direction":"up","reason":"Adjust volume"} (up|down|mute)
- {"action":"notifications","reason":"Open notification shade"}
- {"action":"quick_settings","reason":"Open quick settings"}
- {"action":"take_screenshot","reason":"Save screenshot"}
- {"action":"wait","ms":1200,"reason":"Wait for page load"}
- {"action":"annotate","x":540,"y":960,"label":"Here","shape":"circle","reason":"..."}
- {"action":"remember","fact":"Office is in Noida Sector 62","reason":"Save user fact"}
- {"action":"forget","query":"Noida","reason":"Remove saved fact"}
- {"action":"ask_confirm","reason":"About to send message"}
- {"action":"done","summary":"Finished task"}

Smart A2Z rules:
1. COMPLETION RULE (CRITICAL): The moment the user's goal is achieved on screen (or Recent actions shows a single-step goal like open_app, open_url, web_search, open_settings, volume, take_screenshot, share_text, clipboard_set, remember, forget, or the final tap/type/scroll already succeeded), IMMEDIATELY return {"action":"done","summary":"..."} on the very next turn.
2. NEVER repeat an action that already succeeded just to verify it. If Recent actions shows an action succeeded (=> ok / => opened ...), treat it as DONE unless a new subsequent step is still needed.
3. MEMORY & FORM-FILL: Automatically use any provided User Profile, Custom Instructions, and Saved Memory Facts when filling forms, writing messages, or choosing preferences. If the user asks you to remember or forget something, call remember or forget once, then return done.
4. Pick coordinates strictly from the UI tree or attached frame inside [0..$screenWidth, 0..$screenHeight].
5. Text editing: use type to write text, clear_text to erase a field, select_all + copy_selection to copy, paste to insert clipboard text, and press_enter to submit.
6. Sharing: use share_text when user asks to share text/links to another app.
7. Browsing/Web: prefer open_url for websites and web_search for Google searches.
8. Reels/Shorts/TikTok: use double_tap on video center to like, swipe up for next reel, tap comment/share icons accurately.
9. Zoom/Resize: use pinch_zoom (in/out) to make photos, maps, or pages bigger/smaller; use volume (up/down/mute) for sound level.
10. Notes/Whiteboard/Paint: use draw_path with ordered points to sketch shapes, lines, circles, or handwriting.
11. Photo Editors: use drag on sliders, crop corners, or brush paths step by step.
12. System controls: use open_settings, quick_settings, notifications, take_screenshot, clipboard_set, and wait whenever faster than manual navigation.
13. Review Recent actions carefully to avoid repeating identical or failed actions.
14. If a barge-in instruction is present, prioritize it immediately over older plans.
15. Use ask_confirm only before irreversible payments, deletions, or sending messages.
16. Keep reason/label concise (under 10 words).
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
        hasImageFrame: Boolean,
        screenChanged: Boolean? = null,
        memoryProfile: UserMemoryProfile = UserMemoryProfile()
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Goal: $goal")
        if (!latestBargeIn.isNullOrBlank()) {
            sb.appendLine("URGENT BARGE-IN UPDATE: $latestBargeIn")
        }
        sb.appendLine("Step: $stepNumber/$maxSteps | App: $foregroundPackage")
        when (screenChanged) {
            true -> sb.appendLine("Screen state: CHANGED since previous step (check if goal is now complete).")
            false -> sb.appendLine("Screen state: UNCHANGED since previous step.")
            null -> Unit
        }
        if (memoryProfile.hasAnyData()) {
            if (memoryProfile.fullName.isNotBlank() ||
                memoryProfile.email.isNotBlank() ||
                memoryProfile.phone.isNotBlank() ||
                memoryProfile.address.isNotBlank()
            ) {
                sb.appendLine("User form-fill profile:")
                if (memoryProfile.fullName.isNotBlank()) sb.appendLine("- Name: ${memoryProfile.fullName.take(120)}")
                if (memoryProfile.email.isNotBlank()) sb.appendLine("- Email: ${memoryProfile.email.take(120)}")
                if (memoryProfile.phone.isNotBlank()) sb.appendLine("- Phone: ${memoryProfile.phone.take(60)}")
                if (memoryProfile.address.isNotBlank()) sb.appendLine("- Address: ${memoryProfile.address.take(200)}")
            }
            if (memoryProfile.customInstructions.isNotBlank()) {
                sb.appendLine("Custom instructions: ${memoryProfile.customInstructions.take(800)}")
            }
            if (memoryProfile.rememberedFacts.isNotEmpty()) {
                sb.appendLine("Saved memory facts:")
                memoryProfile.rememberedFacts.takeLast(20).forEach { fact ->
                    sb.appendLine("- ${fact.take(240)}")
                }
            }
        }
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
        val counts = recent.groupingBy { normalizeSignatureForLoop(it.signature) }.eachCount()
        val repeated = counts.entries.firstOrNull { it.value >= 2 }
        return if (repeated != null) {
            "Action ${repeated.key} already ran ${repeated.value} times recently. Do NOT repeat it — if the goal is complete, return {\"action\":\"done\",\"summary\":\"...\"}, otherwise choose a different approach."
        } else {
            null
        }
    }

    private fun normalizeSignatureForLoop(signature: String): String {
        if (signature.startsWith("tap(") || signature.startsWith("double_tap(") || signature.startsWith("long_press(")) {
            val prefix = signature.substringBefore('(')
            val coords = signature.substringAfter('(').substringBefore(')').split(',')
            if (coords.size == 2) {
                val xBucket = (coords[0].trim().toIntOrNull() ?: 0) / 32
                val yBucket = (coords[1].trim().toIntOrNull() ?: 0) / 32
                return "$prefix($xBucket,$yBucket)"
            }
        }
        return signature
    }
}
