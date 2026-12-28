package com.example.network

import com.example.model.ActionHistoryEntry
import com.example.model.CanvasBounds
import com.example.model.PerceptionMode
import com.example.model.RecentTaskSummary
import com.example.model.ScreenNode
import com.example.model.TaskPlanItem
import com.example.model.TaskPlanStatus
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

    private val VISION_KEYWORDS: List<String> get() = MultilingualKeywords.VISION_KEYWORDS

    private val VISUAL_PACKAGE_HINTS = (listOf(
        "camera", "sketch", "paint", "draw", "doodle", "ibispaint", "krita",
        "maps", "earth", "lens", "scanner", "pdf", "youtube", "instagram",
        "snapchat", "pinterest", "tiktok", "game", "unity", "roblox", "pubg"
    ) + MultilingualKeywords.EDITING_PACKAGE_HINTS).distinct()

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
        requestedVisual: Boolean = false,
        ownPackageName: String? = null
    ): Boolean {
        if (requestedVisual) return true
        if (goalNeedsVision(goal)) return true
        if (!ownPackageName.isNullOrBlank() && foregroundPackage == ownPackageName) return false
        if (canvasBounds != null) return true
        if (nodes.size < SPARSE_TREE_NODE_THRESHOLD) return true
        if (screenChanged == false && lastActionName != null) return true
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
SkyPilot Android agent. Screen:${screenWidth}x${screenHeight}px.
Output ONE JSON only (no markdown) + short "reason"(<10 words).
Reply in user's language for done.summary, ask_user.question, ask_confirm.reason.

Actions:
tap{x,y} | double_tap{x,y} | long_press{x,y} | swipe{x1,y1,x2,y2} | drag{x1,y1,x2,y2,hold_ms?} | pinch_zoom{x,y,direction:in|out,span}
draw_path{strokes:[[{x,y},...]],coord_space:"normalized"} (0..1000 safe box; omit=px) | draw_text{text,cx?,cy?,font_size?}
type{text} | delete_char{count?} | clear_text | select_all | copy_selection | paste | press_enter | clipboard_set{text} | share_text{text}
scroll{direction:up|down|left|right} | scroll_find{query,direction,max_scrolls} | tap_text{query}
back | home | recents | close_current{mode:auto|popup|app|all} | open_app{name_or_package} | open_url{url} | web_search{query}(browser) | search_web{query}(bg) | read_url{url}
call_contact{target} | dial_number{target} | toggle_speaker{mode:on|off|toggle} | send_sms{phone,message}
read_notifications{query} | reply_notification{target,message} | dismiss_notification{target}
set_alarm{hour:0-23,minute,label} | set_timer{seconds,label} | toggle_torch{mode:on|off|toggle} | media_control{command:play_pause|next|previous|stop}
open_camera{mode:photo|video|selfie} | lock_screen | volume{direction:up|down|mute|unmute} | notifications | quick_settings
set_brightness{level?:0-100,delta?:up|down,auto?:bool} | set_dnd{mode:on|off|priority|alarms|toggle}
open_settings{section:wifi|bluetooth|display|sound|battery|apps|storage|accessibility|main}
see_screen | take_screenshot | wait{ms} | annotate{x,y,label,shape:circle|arrow|box}
remember{fact} | forget{query} | ask_user{question} | ask_confirm{reason} | done{summary}

Rules:
1. Prefer 1-step tools; finish with done.
2. Ask only if not in Goal/User guidance.
3. Lists/tables: full items.
4. Draw: draw_path(norm)/draw_text.
5. Forms: scroll all fields; sliders: drag b:[l,t,r,b].
6. Unclear UI: see_screen. Skip blank/box taps.
7. "this app/popup"->close_current.
8. Screen/Current local time->done.
9. Follow guidance, history, memory, BARGE-IN.
Plan: "plan":[...],"plan_step":1..N.
Ex: {"action":"tap","x":540,"y":960,"reason":"Tap send"}
        """.trimIndent()
    }

    fun buildSmartSystemPrompt(
        screenWidth: Int,
        screenHeight: Int,
        goal: String,
        foregroundPackage: String,
        nodes: List<ScreenNode>,
        hasCanvas: Boolean,
        stepNumber: Int,
        recoveryHint: String? = null,
        ownPackageName: String? = null
    ): String {
        val actionsBlock = PromptRagEngine.selectActionsBlock(
            goal = goal,
            foregroundPackage = foregroundPackage,
            nodes = nodes,
            hasCanvas = hasCanvas,
            stepNumber = stepNumber,
            recoveryHint = recoveryHint,
            ownPackageName = ownPackageName
        )
        return """
SkyPilot Android agent. Screen:${screenWidth}x${screenHeight}px.
Output ONE JSON only (no markdown) + short "reason"(<10 words).
Reply in user's language for done.summary, ask_user.question, ask_confirm.reason.

Actions:
$actionsBlock

Rules:
1. Prefer 1-step tools; finish with done.
2. Ask only if missing from Goal/User guidance.
3. Lists/tables: full items, no shorthand.
4. Forms: scroll down for more fields before done.
5. Unclear UI -> see_screen; avoid blank/container taps.
6. "this app/popup" -> close_current.
7. Screen/date/time -> answer in done.
8. Follow guidance, history, memory, BARGE-IN.
9. Multi-step: optional "plan":[<=5], "plan_step":1..N.
Ex: {"action":"tap","x":540,"y":960,"reason":"Tap send"}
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
        currentDateTime: String = formatCurrentDateTime(),
        previousPackage: String? = null,
        previousNodes: List<ScreenNode> = emptyList(),
        cachedFlowHint: String? = null,
        enableRagMemory: Boolean = false,
        enableUiDelta: Boolean = false,
        taskInstructions: List<String> = emptyList(),
        taskPlan: List<TaskPlanItem> = emptyList(),
        keyboardTopPx: Int? = null,
        recentTasks: List<RecentTaskSummary> = emptyList(),
        semanticFactScores: Map<String, Double> = emptyMap(),
        semanticTaskScores: Map<String, Double> = emptyMap(),
        editingGridAttached: Boolean = false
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
        if (taskInstructions.isNotEmpty()) {
            val immediateAnswer = latestUserAnswer?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
            val immediateBargeIn = latestBargeIn?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
            val persistent = taskInstructions.filter { item ->
                val key = item.trim().lowercase(Locale.ROOT)
                key.isNotEmpty() &&
                    key != immediateAnswer &&
                    key != immediateBargeIn &&
                    (immediateAnswer == null || !key.endsWith("=> $immediateAnswer"))
            }
            val budgeted = if (enableRagMemory) {
                PromptRagEngine.selectTaskInstructions(goal, foregroundPackage, persistent)
            } else {
                PromptRagEngine.selectTaskInstructions(goal, foregroundPackage, persistent, maxItems = 4, maxChars = 420)
            }
            if (budgeted.isNotEmpty()) {
                sb.appendLine("User guidance (follow for this task):")
                budgeted.forEach { sb.appendLine("- $it") }
            }
        }
        if (taskPlan.isNotEmpty()) {
            sb.appendLine("Plan:")
            taskPlan.take(6).forEachIndexed { idx, item ->
                val stateLabel = when (item.status) {
                    TaskPlanStatus.DONE -> "done"
                    TaskPlanStatus.ACTIVE -> "active"
                    TaskPlanStatus.PENDING -> "pending"
                }
                sb.appendLine("${idx + 1}. [$stateLabel] ${item.title}")
            }
        }
        val stepText = if (maxSteps > 0) "$stepNumber/$maxSteps" else "$stepNumber"
        sb.appendLine("Step: $stepText | App: $foregroundPackage")
        if (keyboardTopPx != null && keyboardTopPx > 0) {
            val safeY = (keyboardTopPx - 36).coerceAtLeast(100)
            sb.appendLine("Keyboard: OPEN (y>=$keyboardTopPx; keep swipes above y=$safeY)")
        }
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
        if (!cachedFlowHint.isNullOrBlank()) {
            sb.appendLine("Cached skill: $cachedFlowHint")
        }
        if (!recoveryHint.isNullOrBlank()) {
            sb.appendLine("RECOVERY: $recoveryHint")
        }
        if (recentTasks.isNotEmpty()) {
            val relevantTasks = PromptRagEngine.selectRecentTasks(
                goal = goal,
                foregroundPackage = foregroundPackage,
                recentTasks = recentTasks,
                semanticScores = semanticTaskScores
            )
            if (relevantTasks.isNotEmpty()) {
                sb.appendLine("Recent tasks:")
                relevantTasks.forEach { task ->
                    sb.appendLine("- \"${task.goal.take(70)}\" -> ${task.outcomeSummary.take(90)}")
                }
            }
        }
        if (memoryProfile.hasAnyData()) {
            val instr = if (enableRagMemory) {
                PromptRagEngine.selectCustomInstructions(goal, foregroundPackage, memoryProfile.customInstructions)
            } else {
                memoryProfile.customInstructions.take(1200)
            }
            if (instr.isNotBlank()) {
                sb.appendLine("Custom instructions: $instr")
            }
            if (memoryProfile.rememberedFacts.isNotEmpty()) {
                val included = if (enableRagMemory) {
                    PromptRagEngine.selectRelevantFacts(
                        goal = goal,
                        foregroundPackage = foregroundPackage,
                        facts = memoryProfile.rememberedFacts,
                        semanticScores = semanticFactScores
                    )
                } else {
                    selectFactsWithinBudget(memoryProfile.rememberedFacts, MAX_MEMORY_CHARS)
                }
                if (included.isNotEmpty()) {
                    sb.appendLine("Saved memory (${included.size}/${memoryProfile.rememberedFacts.size}):")
                    included.forEach { fact ->
                        sb.appendLine("- ${fact.take(200)}")
                    }
                }
            }
        }
        val loopWarning = detectLoopWarning(history)
        if (loopWarning != null) {
            sb.appendLine("WARNING: $loopWarning")
        }
        if (history.isNotEmpty() || !enableRagMemory) {
            sb.appendLine("Recent actions:")
            if (history.isEmpty()) {
                sb.appendLine("- (none)")
            } else {
                history.takeLast(MAX_PROMPT_HISTORY).forEach { entry ->
                    val noteSuffix = if (entry.note.isNotBlank()) " [${entry.note.take(40)}]" else ""
                    sb.appendLine("- #${entry.stepNumber} ${entry.signature}$noteSuffix => ${entry.outcome}")
                }
            }
        }
        if (hasImageFrame) {
            if (editingGridAttached) {
                sb.appendLine("Live screenshot attached (HD + px grid). For crop/slider/timeline handles: drag with hold_ms:0, nudge slightly using grid labels, use Undo if wrong.")
            } else {
                sb.appendLine("Live screenshot attached.")
            }
        }
        val uiPayload = if (enableUiDelta) {
            PromptRagEngine.buildUiPromptPayload(
                goal = goal,
                previousPackage = previousPackage,
                previousNodes = previousNodes,
                currentPackage = foregroundPackage,
                currentNodes = nodes,
                screenChanged = screenChanged,
                recoveryHint = recoveryHint
            )
        } else {
            UiPromptPayload(
                isDelta = false,
                json = PromptRagEngine.encodeSmartNodes(nodes, goal),
                totalNodes = nodes.size,
                sentNodes = nodes.size.coerceAtMost(MAX_ENCODED_NODES)
            )
        }
        if (uiPayload.isDelta) {
            sb.appendLine("UI DELTA (${uiPayload.sentNodes}/${uiPayload.totalNodes} changed; prior screen coords valid):")
        } else {
            sb.appendLine("UI JSON:")
        }
        sb.append(uiPayload.json)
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
        return PromptRagEngine.encodeSmartNodes(nodes)
    }

    internal fun shrinkUserPromptForRetry(userPrompt: String, maxChars: Int = 3600): String {
        if (userPrompt.length <= maxChars) return userPrompt
        val markers = listOf("\nUI JSON:\n", "\nUI DELTA ")
        val uiIdx = markers.mapNotNull { m -> userPrompt.indexOf(m).takeIf { it != -1 } }.minOrNull()
            ?: return userPrompt.take(maxChars)
        val lineEnd = userPrompt.indexOf('\n', uiIdx + 1)
        if (lineEnd == -1) return userPrompt.take(maxChars)
        val header = userPrompt.substring(0, uiIdx)
        val uiHeaderLine = userPrompt.substring(uiIdx, lineEnd + 1)
        val uiJson = userPrompt.substring(lineEnd + 1)
        val compactHeader = if (header.length > maxChars / 2) {
            header.lineSequence()
                .filterNot { it.startsWith("- ") && it.length > 90 }
                .joinToString("\n")
                .take(maxChars / 2)
        } else {
            header
        }
        val uiBudget = (maxChars - compactHeader.length - uiHeaderLine.length - 12).coerceAtLeast(320)
        val trimmedUi = if (uiJson.length <= uiBudget) {
            uiJson
        } else {
            val cut = uiJson.take(uiBudget)
            val lastObjEnd = cut.lastIndexOf("},")
            if (lastObjEnd > 40) cut.substring(0, lastObjEnd + 1) + "]" else cut
        }
        return "$compactHeader$uiHeaderLine$trimmedUi"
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
