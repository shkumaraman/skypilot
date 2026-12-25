package com.example.network

import com.example.model.ActionHistoryEntry
import com.example.model.CanvasBounds
import com.example.model.PerceptionMode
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

    private const val MAX_MEMORY_CHARS = 3200
    private const val MAX_PROMPT_HISTORY = 10
    private const val MAX_ENCODED_NODES = 85
    private const val SPARSE_TREE_NODE_THRESHOLD = 8

    private val VISION_KEYWORDS = listOf(
        "photo", "pic", "picture", "image", "img", "screenshot", "screen",
        "dekh", "dekho", "dikh", "dikha", "color", "colour", "rang",
        "icon", "logo", "map", "draw", "sketch", "paint", "doodle", "design",
        "chart", "graph", "diagram", "meme", "thumbnail", "poster", "banner",
        "gallery", "camera", "selfie", "edit", "crop", "filter", "blur", "zoom",
        "video", "reel", "qr", "barcode", "captcha", "padh", "read", "describe",
        "summarize", "summary", "kaisa", "kaisi", "kya hai", "kya likha",
        "look", "see", "watch", "visual", "face", "handwriting", "sign",
        "फोटो", "तस्वीर", "स्क्रीन", "देख", "दिख", "रंग", "चित्र", "ड्रॉ", "पढ़", "नक्शा"
    )

    private val VISUAL_PACKAGE_HINTS = listOf(
        "camera", "gallery", "photos", "snapseed", "picsart", "lightroom",
        "canva", "sketch", "paint", "draw", "doodle", "ibispaint", "krita",
        "maps", "earth", "lens", "scanner", "pdf", "youtube", "instagram",
        "snapchat", "pinterest", "tiktok", "game", "unity", "roblox", "pubg"
    )

    private val USEFUL_CLASSES = setOf(
        "EditText", "AutoCompleteTextView", "Button", "ImageButton", "ImageView",
        "CheckBox", "RadioButton", "Switch", "SwitchCompat", "ToggleButton",
        "SeekBar", "Slider", "ProgressBar", "Spinner", "WebView",
        "SurfaceView", "GLSurfaceView", "TextureView", "TabLayout", "RecyclerView",
        "ScrollView", "HorizontalScrollView", "NestedScrollView", "ViewPager", "ViewPager2"
    )

    private val moshi = Moshi.Builder().build()
    private val nodeListAdapter = moshi.adapter<List<Map<String, Any>>>(
        Types.newParameterizedType(List::class.java, Map::class.java)
    )

    fun goalNeedsVision(goal: String): Boolean {
        val lower = goal.lowercase(Locale.ROOT)
        return VISION_KEYWORDS.any { lower.contains(it) }
    }

    fun isVisualApp(packageName: String): Boolean {
        val lower = packageName.lowercase(Locale.ROOT)
        if (lower.isBlank()) return false
        return VISUAL_PACKAGE_HINTS.any { lower.contains(it) }
    }

    fun shouldAttachScreenshot(
        goal: String,
        foregroundPackage: String,
        nodes: List<ScreenNode>,
        canvasBounds: CanvasBounds?,
        screenChanged: Boolean?,
        lastActionName: String?,
        requestedVisual: Boolean = false
    ): Boolean {
        if (requestedVisual) return true
        if (canvasBounds != null) return true
        if (nodes.size < SPARSE_TREE_NODE_THRESHOLD) return true
        if (screenChanged == false && lastActionName != null) return true
        if (goalNeedsVision(goal)) return true
        if (isVisualApp(foregroundPackage)) return true
        return false
    }

    enum class VisionCaptureSource {
        NONE,
        SCREEN_CAST_LIVE,
        ON_DEMAND_CAST,
        ON_DEMAND_ACCESSIBILITY
    }

    fun resolveVisionCaptureSource(
        perceptionMode: PerceptionMode,
        isScreenCasting: Boolean,
        needVision: Boolean
    ): VisionCaptureSource {
        return when (perceptionMode) {
            PerceptionMode.LIVE_FRAME -> when {
                isScreenCasting -> VisionCaptureSource.SCREEN_CAST_LIVE
                needVision -> VisionCaptureSource.ON_DEMAND_ACCESSIBILITY
                else -> VisionCaptureSource.NONE
            }
            PerceptionMode.UI_TREE -> when {
                !needVision -> VisionCaptureSource.NONE
                isScreenCasting -> VisionCaptureSource.ON_DEMAND_CAST
                else -> VisionCaptureSource.ON_DEMAND_ACCESSIBILITY
            }
        }
    }

    fun buildSystemPrompt(
        screenWidth: Int,
        screenHeight: Int
    ): String {
        return """
You are SkyPilot, an Android voice/text phone-use agent. Screen: ${screenWidth}x${screenHeight}px (+X right, +Y down). Understand any language (Hindi/Hinglish/English/regional). Reply in the user's own language & script for `done.summary`, `ask_user.question`, and `ask_confirm.reason` (short for speech).
Output EXACTLY ONE JSON object (no markdown/prose). Optional `"reason"` (<10 words) allowed on any action.

Actions:
tap{x,y} | double_tap{x,y} | long_press{x,y}
swipe{x1,y1,x2,y2} | drag{x1,y1,x2,y2,hold_ms} | pinch_zoom{x,y,direction:in|out,span}
draw_path{strokes:[[{x,y},...]],coord_space:"normalized"} (0..1000 inside Safe draw box, omit for raw px; pen lifts per inner array)
draw_text{text,cx?,cy?,font_size?} (vector strokes on canvas, keeps newlines)
type{text} | clear_text | select_all | copy_selection | paste | press_enter
scroll{direction:up|down|left|right} | scroll_find{query,direction,max_scrolls} | tap_text{query}
back | home | recents | close_current{mode:auto|popup|app|all} | open_app{name_or_package}
call_contact{target} (confirms before dial) | dial_number{target} | toggle_speaker{mode:on|off|toggle}
send_sms{phone,message} | open_whatsapp{target,message}
read_notifications{query} | reply_notification{target,message} | dismiss_notification{target}
set_alarm{hour,minute,label} | set_timer{seconds,label} | toggle_torch{mode:on|off|toggle}
media_control{command:play_pause|next|previous|stop} | open_camera{mode:photo|video|selfie} | lock_screen
set_brightness{level:0-100,delta:up|down,auto:bool} (backlight only) | set_dnd{mode:on|off|priority|alarms|toggle}
open_url{url} | web_search{query} | open_settings{section:wifi|bluetooth|display|sound|battery|apps|storage|accessibility|main}
clipboard_set{text} | share_text{text} | volume{direction:up|down|mute}
notifications | quick_settings | take_screenshot (requests live visual frame next step) | wait{ms}
annotate{x,y,label,shape:circle|arrow|box} | remember{fact} | forget{query}
{"action":"ask_user","question":"..."} | ask_confirm{reason} | done{summary}

Rules:
1. Prefer direct 1-step tools (open_app/set_alarm/set_timer/toggle_torch/open_settings/set_brightness/set_dnd/volume/media_control/web_search/open_url/open_whatsapp/send_sms/call_contact/close_current) over manual menu navigation. Return `done` as soon as every part of the goal is finished.
2. If ambiguous or missing details (contact/photo/text/choice), call `ask_user` with one short question instead of guessing.
3. For sequences/counting/tables/alphabets, output every item in full—never shorthand like "1 to 100".
4. For canvas drawings, use `draw_path` (`coord_space:"normalized"`) with separate stroke arrays per body part/detail; use `draw_text` only for canvas text.
5. For off-screen controls, use `scroll_find`, `scroll`, search, or tabs. Inside photo editors, drag on-screen sliders via node bounds `b:[l,t,r,b]`.
6. "ise"/"yeh"/"this app"/"this popup" refers to active `App:` or visible sheet—use `close_current`.
7. For reading/summarizing screen or date/time queries, answer directly via `done` using `Current local time` (don't open Clock/Calendar unless asked).
8. Don't repeat succeeded actions; use `Recent actions`, `Custom instructions`, `Saved memory`, and follow `URGENT BARGE-IN UPDATE` immediately.
9. Format example: {"action":"tap","x":540,"y":960,"reason":"Tap send"}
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
                "Safe draw box (normalized 0..1000 & draw_text): " +
                    "x=${canvasBounds.left}..${canvasBounds.right}, y=${canvasBounds.top}..${canvasBounds.bottom} " +
                    "(${canvasBounds.width}x${canvasBounds.height}px)"
            )
        }
        when (screenChanged) {
            true -> sb.appendLine("Screen: CHANGED")
            false -> sb.appendLine("Screen: UNCHANGED")
            null -> Unit
        }
        if (installedAppsHint.isNotBlank()) {
            sb.appendLine("Matching apps: $installedAppsHint")
        }
        if (!recoveryHint.isNullOrBlank()) {
            sb.appendLine("RECOVERY: $recoveryHint")
        }
        if (memoryProfile.hasAnyData()) {
            if (memoryProfile.customInstructions.isNotBlank()) {
                sb.appendLine("Custom instructions: ${memoryProfile.customInstructions.take(1200)}")
            }
            if (memoryProfile.rememberedFacts.isNotEmpty()) {
                val included = selectFactsWithinBudget(memoryProfile.rememberedFacts, MAX_MEMORY_CHARS)
                sb.appendLine("Saved memory (${included.size}/${memoryProfile.rememberedFacts.size}):")
                included.forEach { fact ->
                    sb.appendLine("- ${fact.take(200)}")
                }
            }
        }
        val loopWarning = detectLoopWarning(history)
        if (loopWarning != null) {
            sb.appendLine("WARNING: $loopWarning")
        }
        sb.appendLine("Recent actions:")
        if (history.isEmpty()) {
            sb.appendLine("- (none)")
        } else {
            history.takeLast(MAX_PROMPT_HISTORY).forEach { entry ->
                val noteSuffix = if (entry.note.isNotBlank()) " [${entry.note.take(40)}]" else ""
                sb.appendLine("- #${entry.stepNumber} ${entry.signature}$noteSuffix => ${entry.outcome}")
            }
        }
        if (hasImageFrame) {
            sb.appendLine("Live screenshot attached.")
        }
        sb.appendLine("UI JSON:")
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
        val selected = if (nodes.size > MAX_ENCODED_NODES) {
            nodes.sortedByDescending { node ->
                var score = 0
                if (node.editable) score += 100
                if (node.hint == "canvas_surface") score += 90
                if (node.clickable) score += 60
                if (node.scrollable) score += 50
                if (node.text.isNotEmpty()) score += 40
                if (node.contentDescription.isNotEmpty()) score += 30
                if (node.hint.isNotEmpty()) score += 20
                if (!node.enabled) score -= 10
                score
            }.take(MAX_ENCODED_NODES).sortedBy { it.index }
        } else {
            nodes
        }

        val compact = selected.map { node ->
            val shortCls = node.className.substringAfterLast('.')
            buildMap<String, Any> {
                put("i", node.index)
                if (node.text.isNotEmpty()) put("t", node.text.take(56))
                if (node.contentDescription.isNotEmpty()) put("d", node.contentDescription.take(56))
                if (node.hint.isNotEmpty()) put("h", node.hint.take(36))
                if (node.resourceId.isNotEmpty()) put("r", node.resourceId.substringAfterLast('/'))
                if (shortCls in USEFUL_CLASSES) put("c", shortCls)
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
