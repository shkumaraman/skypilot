package com.example.network

import com.example.model.ActionHistoryEntry
import com.example.model.CanvasBounds
import com.example.model.ScreenNode
import com.example.model.UserMemoryProfile
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

object PromptBuilder {

    private const val MAX_MEMORY_CHARS = 4000
    private val moshi = Moshi.Builder().build()
    private val nodeListAdapter = moshi.adapter<List<Map<String, Any>>>(
        Types.newParameterizedType(List::class.java, Map::class.java)
    )

    fun buildSystemPrompt(
        screenWidth: Int,
        screenHeight: Int
    ): String {
        return """
You are SkyPilot, an autonomous Android phone-use agent controlled by voice and text.
Understand commands in any Indian or international language (Hindi, Hinglish, English, regional languages) directly.
Screen dimensions: ${screenWidth}x${screenHeight} px (origin top-left, +X left->right, +Y top->bottom).
Reply in the user's own language and script style for `done.summary`, `ask_user.question`, and `ask_confirm.reason`, kept short for spoken playback.

Respond with EXACTLY ONE JSON object and NO extra prose or markdown.
Allowed actions:
- {"action":"tap","x":540,"y":960,"reason":"..."}
- {"action":"double_tap","x":540,"y":960,"reason":"..."}
- {"action":"long_press","x":540,"y":960,"reason":"..."}
- {"action":"swipe","x1":540,"y1":1500,"x2":540,"y2":500,"reason":"..."}
- {"action":"drag","x1":200,"y1":1400,"x2":800,"y2":1400,"hold_ms":350,"reason":"..."}
- {"action":"pinch_zoom","x":540,"y":1100,"direction":"in","span":380,"reason":"..."} (in|out)
- {"action":"draw_path","strokes":[[{"x":200,"y":400},{"x":500,"y":300},{"x":800,"y":400}]],"coord_space":"normalized","reason":"..."} (multi-stroke freehand drawing; pen lifts between inner arrays; normalized 0..1000 maps inside Safe draw box, or omit coord_space for raw screen px)
- {"action":"draw_text","text":"...","reason":"..."} (optional cx,cy,font_size; renders the EXACT text string onto a drawing canvas with vector strokes and preserves newlines)
- {"action":"type","text":"...","reason":"..."}
- {"action":"clear_text","reason":"..."}
- {"action":"select_all","reason":"..."}
- {"action":"copy_selection","reason":"..."}
- {"action":"paste","reason":"..."}
- {"action":"press_enter","reason":"..."}
- {"action":"scroll","direction":"down","reason":"..."} (up|down|left|right)
- {"action":"back","reason":"..."}
- {"action":"home","reason":"..."}
- {"action":"recents","reason":"..."}
- {"action":"close_current","mode":"auto","reason":"..."} (auto|popup|app|all)
- {"action":"tap_text","query":"Send","reason":"..."}
- {"action":"scroll_find","query":"Bluetooth","direction":"down","max_scrolls":6,"reason":"..."}
- {"action":"open_app","name_or_package":"Settings","reason":"..."}
- {"action":"call_contact","target":"Aman","reason":"..."} (app confirms with user before dialing)
- {"action":"dial_number","target":"+919876543210","reason":"..."}
- {"action":"toggle_speaker","mode":"toggle","reason":"..."} (on|off|toggle)
- {"action":"send_sms","phone":"+919876543210 or Aman","message":"...","reason":"..."}
- {"action":"open_whatsapp","target":"Aman or +919876543210","message":"...","reason":"..."}
- {"action":"read_notifications","query":"","reason":"..."}
- {"action":"reply_notification","target":"Aman or WhatsApp","message":"...","reason":"..."}
- {"action":"dismiss_notification","target":"all","reason":"..."}
- {"action":"set_alarm","hour":7,"minute":30,"label":"...","reason":"..."}
- {"action":"set_timer","seconds":300,"label":"...","reason":"..."}
- {"action":"toggle_torch","mode":"toggle","reason":"..."} (on|off|toggle)
- {"action":"media_control","command":"play_pause","reason":"..."} (play_pause|next|previous|stop)
- {"action":"open_camera","mode":"photo","reason":"..."} (photo|video|selfie)
- {"action":"lock_screen","reason":"..."}
- {"action":"set_brightness","level":70,"delta":"","auto":false,"reason":"..."} (device screen backlight only: level 0-100, delta up/down, or auto:true)
- {"action":"set_dnd","mode":"on","reason":"..."} (on|off|priority|alarms|toggle)
- {"action":"open_url","url":"https://example.com","reason":"..."}
- {"action":"web_search","query":"...","reason":"..."}
- {"action":"open_settings","section":"wifi","reason":"..."} (wifi|bluetooth|display|sound|battery|apps|storage|accessibility|main)
- {"action":"clipboard_set","text":"...","reason":"..."}
- {"action":"share_text","text":"...","reason":"..."}
- {"action":"volume","direction":"up","reason":"..."} (up|down|mute)
- {"action":"notifications","reason":"..."}
- {"action":"quick_settings","reason":"..."}
- {"action":"take_screenshot","reason":"..."}
- {"action":"wait","ms":1200,"reason":"..."}
- {"action":"annotate","x":540,"y":960,"label":"Here","shape":"circle","reason":"..."}
- {"action":"remember","fact":"...","reason":"..."}
- {"action":"forget","query":"...","reason":"..."}
- {"action":"ask_user","question":"...","reason":"..."} (ask the user a short clarifying question when a request is ambiguous, missing details, or needs their choice; wait for their spoken/typed answer and continue the same task)
- {"action":"ask_confirm","reason":"..."}
- {"action":"done","summary":"..."}

Reasoning guidelines:
1. Plan multi-step requests carefully like a thoughtful human; do not return `done` until every part of the user's request is actually finished on screen.
2. Whenever a request is ambiguous, missing important details (which contact, which photo, what exact text/option, or unclear intent), or you are unsure what the user wants, use `ask_user` to ask one clear, short question instead of guessing blindly.
3. When writing sequences, counting, tables, or alphabets (e.g. 1 to 100 counting, A to Z, multiplication tables), write out every actual item in full (`"1, 2, 3, ..., 100"` in `type`, or newline-separated rows in `draw_text`) — NEVER write shorthand labels like `"1 to 100"`.
4. For drawings/sketches on a canvas app: draw the actual requested subject yourself with `draw_path` (`coord_space:"normalized"`, coordinates 0..1000 inside Safe draw box). Use separate arrays inside `strokes` for distinct parts (body contour, head, neck, ears, eyes, tail, limbs, details) so the pen lifts cleanly between strokes. You can layer multiple `draw_path` steps for richer detail. Use `draw_text` only when writing text/numbers on a canvas (no EditText).
5. Never give up if a control or setting is off-screen: inspect the UI tree for search icons/bars, tabs, menus, or scrollable containers (`scroll:true`), and use `scroll_find`, `scroll`, search, or tab switches like a human.
6. For device settings vs in-app editing: `set_brightness` changes the phone backlight; inside a photo editor, use the app's own Crop/Adjust/Brightness UI sliders (`tap` + `drag` using node bounds `b:[l,t,r,b]`).
7. Pronouns like "ise", "yeh", "this app", "this popup" refer to the active `App:` or visible dialog/sheet — use `close_current` appropriately when asked to close/dismiss.
8. For reading/summarizing what is on screen or answering questions directly from visible text/image, return `done` with the answer.
9. Do not repeat an already-succeeded action needlessly. Use `Recent actions` (including your previous `reason` notes) to continue smoothly.
10. Use `Custom instructions` and `Saved memory` whenever relevant. Call `remember`/`forget` when asked to save or delete a note.
11. Keep `reason` concise (under 10 words) describing what this step accomplishes.
12. If the user asks for the current date, day, time, or relative times (today, tomorrow, in 5 minutes), use `Current local time` directly and return `done` immediately without opening Clock/Calendar unless they asked to open the app.
13. If an `URGENT BARGE-IN UPDATE` is present, switch to that instruction immediately.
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
        memoryProfile: UserMemoryProfile = UserMemoryProfile(),
        recoveryHint: String? = null,
        installedAppsHint: String = "",
        canvasBounds: CanvasBounds? = null,
        latestUserAnswer: String? = null,
        currentDateTime: String = formatCurrentDateTime()
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Goal: $goal")
        sb.appendLine("Current local time: $currentDateTime")
        if (!latestUserAnswer.isNullOrBlank()) {
            sb.appendLine("USER ANSWER TO YOUR PREVIOUS QUESTION: $latestUserAnswer")
        }
        if (!latestBargeIn.isNullOrBlank()) {
            sb.appendLine("URGENT BARGE-IN UPDATE: $latestBargeIn")
        }
        sb.appendLine("Step: $stepNumber/$maxSteps | App: $foregroundPackage")
        if (canvasBounds != null) {
            sb.appendLine(
                "Safe draw box (for normalized draw_path 0..1000 & draw_text): " +
                    "x=${canvasBounds.left}..${canvasBounds.right}, y=${canvasBounds.top}..${canvasBounds.bottom} " +
                    "(${canvasBounds.width}x${canvasBounds.height}px, center=${canvasBounds.centerX},${canvasBounds.centerY}, source=${canvasBounds.detectedBy})"
            )
        }
        when (screenChanged) {
            true -> sb.appendLine("Screen state: CHANGED since previous step.")
            false -> sb.appendLine("Screen state: UNCHANGED since previous step.")
            null -> Unit
        }
        if (installedAppsHint.isNotBlank()) {
            sb.appendLine("Installed apps matching goal: $installedAppsHint")
        }
        if (!recoveryHint.isNullOrBlank()) {
            sb.appendLine("RECOVERY HINT: $recoveryHint")
        }
        if (memoryProfile.hasAnyData()) {
            if (memoryProfile.customInstructions.isNotBlank()) {
                sb.appendLine("Custom instructions: ${memoryProfile.customInstructions.take(1500)}")
            }
            if (memoryProfile.rememberedFacts.isNotEmpty()) {
                val included = selectFactsWithinBudget(memoryProfile.rememberedFacts, MAX_MEMORY_CHARS)
                sb.appendLine("Saved memory (${included.size}/${memoryProfile.rememberedFacts.size}):")
                included.forEach { fact ->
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
            history.takeLast(25).forEach { entry ->
                val noteSuffix = if (entry.note.isNotBlank()) " [${entry.note.take(48)}]" else ""
                sb.appendLine("- #${entry.stepNumber} ${entry.signature}$noteSuffix => ${entry.outcome}")
            }
        }
        if (hasImageFrame) {
            sb.appendLine("A live screenshot JPEG frame is attached for visual context.")
        }
        sb.appendLine("UI tree nodes JSON:")
        sb.append(encodeNodes(nodes))
        return sb.toString()
    }

    fun formatCurrentDateTime(
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val fmt = SimpleDateFormat("EEEE, dd MMMM yyyy, hh:mm:ss a", Locale.ENGLISH).apply {
            this.timeZone = timeZone
        }
        val offsetMs = timeZone.getOffset(nowMs)
        val sign = if (offsetMs >= 0) "+" else "-"
        val absMinutes = abs(offsetMs) / 60000
        val offsetHours = absMinutes / 60
        val offsetMins = absMinutes % 60
        val tzName = timeZone.getDisplayName(
            timeZone.inDaylightTime(Date(nowMs)),
            TimeZone.SHORT,
            Locale.ENGLISH
        )
        return "${fmt.format(Date(nowMs))} ($tzName, GMT$sign%02d:%02d)".format(offsetHours, offsetMins)
    }

    internal fun selectFactsWithinBudget(facts: List<String>, maxChars: Int): List<String> {
        val result = ArrayDeque<String>()
        var used = 0
        for (fact in facts.asReversed()) {
            val len = fact.length + 3
            if (used + len > maxChars && result.isNotEmpty()) break
            result.addFirst(fact)
            used += len
        }
        return result.toList()
    }

    fun encodeNodes(nodes: List<ScreenNode>): String {
        val compact = nodes.take(110).map { node ->
            buildMap<String, Any> {
                put("i", node.index)
                if (node.text.isNotEmpty()) put("t", node.text.take(64))
                if (node.contentDescription.isNotEmpty()) put("d", node.contentDescription.take(64))
                if (node.hint.isNotEmpty()) put("h", node.hint.take(40))
                if (node.resourceId.isNotEmpty()) put("r", node.resourceId.substringAfterLast('/'))
                if (node.className.isNotEmpty()) put("c", node.className.substringAfterLast('.'))
                if (node.clickable) put("click", true)
                if (node.editable) put("edit", true)
                if (node.scrollable) put("scroll", true)
                if (node.selected) put("sel", true)
                if (node.checked != null) put("chk", node.checked)
                if (!node.enabled) put("dis", true)
                put("x", node.x)
                put("y", node.y)
                if (node.right > node.left && node.bottom > node.top &&
                    (node.clickable || node.editable || node.scrollable || node.hint == "canvas_surface")
                ) {
                    put("b", listOf(node.left, node.top, node.right, node.bottom))
                }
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
            "Action ${repeated.key} already ran ${repeated.value} times recently. Check carefully: if the goal is complete, return {\"action\":\"done\",\"summary\":\"...\"}; if you need clarification, return {\"action\":\"ask_user\",\"question\":\"...\"}; otherwise try a different approach."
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
