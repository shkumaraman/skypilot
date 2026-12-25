package com.example.network

import com.example.model.ActionHistoryEntry
import com.example.model.CanvasBounds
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
Understand commands spoken or typed in any Indian or international language (Hindi, Hinglish, English, regional languages) seamlessly.
Screen dimensions: ${screenWidth}x${screenHeight} px (origin top-left).
Always act directly on screen to complete the user's spoken or typed goal immediately.
Reply in the user's own language and script style for `done.summary` and `ask_confirm.reason` (e.g., Hindi/Devanagari if they spoke Hindi, Roman Hinglish if they used Hinglish, or English/regional script matching their input), kept short for spoken playback.

Respond with EXACTLY ONE JSON object and NO extra prose or markdown.
Allowed actions:
- {"action":"tap","x":540,"y":960,"reason":"..."}
- {"action":"double_tap","x":540,"y":960,"reason":"Like reel or zoom"}
- {"action":"long_press","x":540,"y":960,"reason":"..."}
- {"action":"swipe","x1":540,"y1":1500,"x2":540,"y2":500,"reason":"..."}
- {"action":"drag","x1":200,"y1":1400,"x2":800,"y2":1400,"hold_ms":350,"reason":"Adjust slider or crop"}
- {"action":"pinch_zoom","x":540,"y":1100,"direction":"in","span":380,"reason":"Zoom photo or map"} (in|out)
- {"action":"draw_shape","shape":"house","reason":"Draw crisp multi-stroke shape inside safe canvas"} (circle|square|rectangle|triangle|star|heart|smiley|house|sun|flower|tree|stick_figure|car|arrow|spiral|cloud|moon|kite|checkmark|scene)
- {"action":"draw_text","text":"HELLO AMAN","reason":"Write readable vector strokes on drawing canvas"}
- {"action":"draw_path","strokes":[[{"x":250,"y":300},{"x":750,"y":300}],[{"x":500,"y":300},{"x":500,"y":750}]],"coord_space":"normalized","reason":"Custom multi-stroke path (0..1000 inside Safe draw box)"}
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
- {"action":"close_current","mode":"auto","reason":"Close popup, active app, or all"} (auto|popup|app|all)
- {"action":"tap_text","query":"Send","reason":"Tap matching visible button"}
- {"action":"scroll_find","query":"Bluetooth","direction":"down","max_scrolls":5,"reason":"Scroll to locate item"}
- {"action":"open_app","name_or_package":"Settings","reason":"..."}
- {"action":"call_contact","target":"Aman","reason":"Call saved contact or number (asks quick confirmation)"}
- {"action":"dial_number","target":"+919876543210","reason":"Open dialer without auto-calling"}
- {"action":"toggle_speaker","mode":"toggle","reason":"Turn speakerphone on or off"} (on|off|toggle)
- {"action":"send_sms","phone":"+919876543210 or Aman","message":"On my way","reason":"Open SMS composer"}
- {"action":"open_whatsapp","target":"Aman or +919876543210","message":"Hi","reason":"Open WhatsApp chat"}
- {"action":"read_notifications","query":"","reason":"Read unread notifications"} (optional filter)
- {"action":"reply_notification","target":"Aman or WhatsApp","message":"On my way","reason":"Send quick reply from notification"}
- {"action":"dismiss_notification","target":"all","reason":"Clear notification(s)"}
- {"action":"set_alarm","hour":7,"minute":30,"label":"Wake up","reason":"Set alarm"}
- {"action":"set_timer","seconds":300,"label":"Tea","reason":"Start timer"}
- {"action":"toggle_torch","mode":"toggle","reason":"Toggle flashlight"} (on|off|toggle)
- {"action":"media_control","command":"play_pause","reason":"Control music playback"} (play_pause|next|previous|stop)
- {"action":"open_camera","mode":"photo","reason":"Open camera"} (photo|video|selfie)
- {"action":"lock_screen","reason":"Lock device screen"}
- {"action":"set_brightness","level":70,"delta":"","auto":false,"reason":"Adjust screen brightness"} (level 0-100, delta up/down, or auto:true)
- {"action":"set_dnd","mode":"on","reason":"Toggle Do Not Disturb"} (on|off|priority|alarms|toggle)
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
1. COMPLETION RULE (CRITICAL): The moment the user's ENTIRE goal is achieved on screen (or Recent actions shows a single-step utility succeeded), IMMEDIATELY return {"action":"done","summary":"..."} on the very next turn. However, if `Compound sub-tasks` are listed (a multi-part request), do NOT stop early after sub-task #1 — complete ALL remaining sub-tasks in order before returning `done`!
2. DEICTIC & SMART CLOSE RULE: Hindi/Hinglish/English pronouns like "ise", "is app ko", "is page ko", "yeh", "this", "this app", "this popup" ALWAYS refer to the currently active foreground app (`App: <foregroundPackage>`) or visible popup/sheet. When the user says "ise close karo", "close this", "band karo", or "yeh hatao", call `close_current` (`mode:"auto"` dismisses a visible popup/dialog first or closes the active app from Recents; `mode:"app"` closes the app; `mode:"all"` clears all Recents when asked to close everything).
3. CONTACTS, CALLING & MESSAGING: Use `call_contact` directly when the user asks to call someone by contact name or phone number (the app automatically handles contact lookup and quick confirmation before dialing — do NOT waste a separate `ask_confirm` step before `call_contact`). You can also pass contact names directly to `send_sms` and `open_whatsapp`. Use `toggle_speaker` when asked to put call audio on speaker.
4. NOTIFICATIONS & QUICK REPLY: When asked about incoming messages/notifications ("koi message aaya kya?", "WhatsApp padho", "notification kya hai"), call `read_notifications` first, then summarize the result in `done`. Use `reply_notification` to reply directly without opening the app, and `dismiss_notification` to clear alerts.
5. DEVICE CONTROLS & APPS: Check `Installed apps` hints when launching apps by nickname or local wording. Use `lock_screen`, `set_brightness`, `set_dnd`, `toggle_torch`, `media_control`, `tap_text`, and `scroll_find` instead of slow manual menus.
6. OFF-SCREEN SEARCH & HUMAN EXPLORATION (CRITICAL): Never give up or return `done` saying an item/button/setting is missing just because it is not on the first screen! Act like a real human:
   - First look for a Search bar or Search icon on screen (`Navigation affordances` lists them with coordinates) — tap Search, `type` short keywords, and `press_enter` or pick the suggestion.
   - If there is no search field or you are inside a list/settings/feed, call `scroll_find` (`direction:"down"`, `max_scrolls:6`) first; if needed, try `scroll_find` `"up"` or `scroll`.
   - If still not found, check sibling tabs, chips, navigation drawer, or More menu items (`Navigation affordances`), switch tab, and search again before concluding unavailable.
7. SCREEN READING & Q&A: If the user asks what is on screen ("screen pe kya likha hai", "read this", "yeh message padho", "summarize"), read the UI tree/image directly and return `done` with a short spoken answer in their language without tapping unnecessarily.
8. NEVER repeat an action that already succeeded just to verify it. If Recent actions shows an action succeeded (`=> ok` / `=> calling ...` / `=> closed ...` / `=> drew ...` / `=> wrote ...`), treat it as DONE unless another distinct step is needed.
9. MEMORY & FORM-FILL: Automatically use any provided User Profile, Custom Instructions, and Saved Memory Facts when filling forms, writing messages, or choosing preferences. If the user asks you to remember or forget something, call remember or forget once, then return done.
10. Pick coordinates strictly from the UI tree or attached frame inside [0..$screenWidth, 0..$screenHeight] (+X increases left->right, +Y increases top->bottom).
11. Text editing: use type to write inside editable text boxes, clear_text to erase a field, select_all + copy_selection to copy, paste to insert clipboard text, and press_enter to submit.
12. CANVAS DRAWING & HANDWRITING (CRITICAL):
    - In any drawing, sketch, paint, or whiteboard app, ALWAYS read `Canvas axis & safe bounds` in the user prompt (+X goes left->right, +Y goes top->bottom) and keep strokes inside `Safe draw box` to avoid hitting toolbars or system edge-back gestures.
    - NEVER use UI `type` to write on a drawing canvas (canvases have no EditText) — use `draw_text` with Roman/ASCII letters/numbers (e.g. `{"action":"draw_text","text":"AMAN"}`; transliterate Hindi words into Roman script) to hand-write clean vector letters with automatic pen-up spacing!
    - For recognizable drawings ("kuchh bana de", "ghar banao", "dil/smiley/flower/star/sun/tree/car/stick_figure"), use `draw_shape` (optional `cx`,`cy`,`size` in pixels if placing multiple objects on the same canvas).
    - For custom curves/drawings, use `draw_path` with separated `"strokes":[[...],[...]]` (pen lifts between arrays) and `"coord_space":"normalized"` (0..1000 mapped cleanly inside `Safe draw box`) or exact pixel coordinates inside `Safe draw box`.
    - Canvas strokes change pixels visually without changing UI tree nodes — once your requested drawing/writing step succeeds, return `done` immediately!
13. PHOTO / MEDIA EDITING & MULTI-STEP WORKFLOWS: When asked to open a photo, edit, crop, or adjust brightness/look ("photo edit/crop/brightness karo"): open Gallery/Photos -> select photo -> tap Edit -> open Crop (`drag` edges/handles cleanly) -> open Adjust/Tools -> `Brightness` / `Enhance` / `Auto` (`drag` slider carefully inside app UI — do NOT call `set_brightness` which only changes phone screen backlight!) -> tap Save/Done.
14. Reels/Shorts/Maps: double_tap to like, swipe to navigate, pinch_zoom (in/out) to zoom, drag for sliders/crops.
15. Review Recent actions and Recovery hints carefully to avoid repeating identical or failed actions.
16. If a barge-in instruction is present, prioritize it immediately over older plans.
17. Keep reason/label concise (under 10 words).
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
        canvasBounds: CanvasBounds? = null
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Goal: $goal")
        val subTasks = extractCompoundSubTasks(goal)
        if (subTasks.size >= 2) {
            sb.appendLine("Compound sub-tasks (complete ALL in order before returning done):")
            subTasks.forEachIndexed { idx, part ->
                sb.appendLine("${idx + 1}. $part")
            }
        }
        if (!latestBargeIn.isNullOrBlank()) {
            sb.appendLine("URGENT BARGE-IN UPDATE: $latestBargeIn")
        }
        sb.appendLine("Step: $stepNumber/$maxSteps | App: $foregroundPackage")
        if (canvasBounds != null) {
            val isDrawCtx = isLikelyDrawingContext(goal, foregroundPackage, nodes, canvasBounds)
            sb.appendLine(
                "Canvas axis & safe bounds: +X=left->right (${canvasBounds.left}..${canvasBounds.right}), " +
                    "+Y=top->bottom (${canvasBounds.top}..${canvasBounds.bottom}) | " +
                    "Safe draw box: ${canvasBounds.width}x${canvasBounds.height}px, center=(${canvasBounds.centerX},${canvasBounds.centerY})" +
                    if (isDrawCtx) " [DRAWING ACTIVE: use draw_shape / draw_text / draw_path strokes inside Safe draw box]" else ""
            )
        }
        when (screenChanged) {
            true -> sb.appendLine("Screen state: CHANGED since previous step (check if goal is now complete).")
            false -> sb.appendLine("Screen state: UNCHANGED since previous step.")
            null -> Unit
        }
        if (installedAppsHint.isNotBlank()) {
            sb.appendLine("Installed apps (sample matching): $installedAppsHint")
        }
        val affordances = summarizeNavigationAffordances(nodes)
        if (!affordances.isNullOrBlank()) {
            sb.appendLine("Navigation affordances: $affordances")
        }
        if (!recoveryHint.isNullOrBlank()) {
            sb.appendLine("RECOVERY HINT: $recoveryHint")
        }
        if (memoryProfile.hasAnyData()) {
            if (memoryProfile.customInstructions.isNotBlank()) {
                sb.appendLine("Custom instructions: ${memoryProfile.customInstructions.take(1200)}")
            }
            if (memoryProfile.rememberedFacts.isNotEmpty()) {
                val retrievedFacts = retrieveRelevantFacts(
                    goal = goal,
                    facts = memoryProfile.rememberedFacts,
                    foregroundPackage = foregroundPackage,
                    maxResults = 16
                )
                sb.appendLine("Relevant saved memory facts (${retrievedFacts.size}/${memoryProfile.rememberedFacts.size}):")
                retrievedFacts.forEach { fact ->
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
            history.takeLast(14).forEach { entry ->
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

    internal fun summarizeNavigationAffordances(nodes: List<ScreenNode>): String? {
        if (nodes.isEmpty()) return null
        val searchCandidates = mutableListOf<String>()
        val tabCandidates = mutableListOf<String>()
        var scrollableCount = 0

        for (n in nodes) {
            if (n.scrollable) scrollableCount += 1
            val label = n.text.ifBlank { n.contentDescription }.ifBlank { n.hint }.trim()
            val resLower = n.resourceId.substringAfterLast('/').lowercase()
            val clsLower = n.className.substringAfterLast('.').lowercase()
            val combinedLower = "$label $resLower".lowercase()

            val isSearch = (n.clickable || n.editable) && (
                combinedLower.contains("search") ||
                    combinedLower.contains("find") ||
                    combinedLower.contains("khoj")
                )
            if (isSearch && searchCandidates.size < 3) {
                val display = label.ifEmpty { "Search" }.take(24)
                searchCandidates.add("'$display'@(${n.x},${n.y})")
                continue
            }

            val isTabOrMenu = (n.clickable || n.selected) && (
                resLower.contains("tab") ||
                    resLower.contains("chip") ||
                    resLower.contains("navigation_bar") ||
                    resLower.contains("bottom") ||
                    clsLower.contains("tab") ||
                    combinedLower.contains("more options") ||
                    combinedLower.contains("menu")
                )
            if (isTabOrMenu && label.isNotBlank() && tabCandidates.size < 5) {
                val tag = if (n.selected) "[active] " else ""
                tabCandidates.add("$tag'${label.take(20)}'@(${n.x},${n.y})")
            }
        }

        val parts = buildList {
            if (searchCandidates.isNotEmpty()) {
                add("Search=${searchCandidates.joinToString(", ")}")
            }
            if (tabCandidates.isNotEmpty()) {
                add("Tabs/Menu=${tabCandidates.joinToString(", ")}")
            }
            if (scrollableCount > 0) {
                add("ScrollableContainers=$scrollableCount")
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" | ")
    }

    internal fun extractCompoundSubTasks(goal: String): List<String> {
        val cleaned = goal.trim().replace(Regex("\\s+"), " ")
        if (cleaned.length < 24) return emptyList()
        val splitRegex = Regex(
            "(?:\\s*[.;!?।]+\\s*|\\s*,\\s+|\\s+(?:aur|fir|phir|uske\\s+baad|uskebad|and\\s+then|then|and|और|फिर|उसके\\s+बाद)\\s+)",
            RegexOption.IGNORE_CASE
        )
        val leadingConjRegex = Regex("^(?:aur|fir|phir|uske\\s+baad|and\\s+then|then|and|और|फिर|उसके\\s+बाद)\\s+", RegexOption.IGNORE_CASE)
        val rawParts = cleaned.split(splitRegex)
            .map { part ->
                part.trim().trim(',', '.', '!', '?', '।')
                    .replace(leadingConjRegex, "")
                    .trim()
            }
            .filter { part ->
                part.length >= 4 &&
                    part.lowercase() !in FILLER_CLAUSES &&
                    part.split(' ').count { w -> w.length >= 2 } >= 2
            }
        return if (rawParts.size >= 2) rawParts.take(8) else emptyList()
    }

    internal fun retrieveRelevantFacts(
        goal: String,
        facts: List<String>,
        foregroundPackage: String = "",
        maxResults: Int = 16
    ): List<String> {
        if (facts.size <= maxResults) return facts
        val queryTokens = ("$goal $foregroundPackage")
            .lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 && it !in RAG_STOP_WORDS }
            .toSet()

        if (queryTokens.isEmpty()) return facts.takeLast(maxResults)

        val scored = facts.mapIndexed { idx, fact ->
            val lowerFact = fact.lowercase()
            val factWords = lowerFact.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }.toSet()
            var score = 0
            for (token in queryTokens) {
                if (token in factWords) {
                    score += 10
                } else if (lowerFact.contains(token)) {
                    score += 4
                }
            }
            // Small recency bonus for recent facts on ties
            val totalScore = score * 100 + idx
            Triple(fact, score, totalScore)
        }

        val relevant = scored
            .filter { it.second > 0 }
            .sortedByDescending { it.third }
            .map { it.first }
            .take(maxResults)

        if (relevant.size >= maxResults) return relevant
        val selected = LinkedHashSet<String>(maxResults)
        selected.addAll(relevant)
        for (recent in facts.asReversed()) {
            if (selected.size >= maxResults) break
            selected.add(recent)
        }
        return selected.toList()
    }

    private val FILLER_CLAUSES = setOf("bla bla", "blah blah", "etc", "wagerah", "wagairah", "wagera")

    private val RAG_STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "karo", "kar", "karna",
        "kardo", "dena", "mera", "meri", "mere", "usko", "isko", "aur", "fir", "phir",
        "thoda", "please", "bhai", "kholo", "open", "app", "hai", "mein", "par", "pe", "ko"
    )

    internal fun isLikelyDrawingContext(
        goal: String,
        foregroundPackage: String,
        nodes: List<ScreenNode>,
        canvasBounds: CanvasBounds?
    ): Boolean {
        if (canvasBounds?.detectedBy == "canvas_view") return true
        val goalLower = goal.lowercase()
        val drawGoalHints = listOf(
            "draw", "sketch", "paint", "doodle", "canvas", "banao", "bana de", "banado",
            "likh", "likho", "write on", "circle", "heart", "smiley", "house", "ghar",
            "star", "flower", "sun", "tree", "dil", "signature", "sign"
        )
        if (drawGoalHints.any { goalLower.contains(it) }) return true

        val pkgLower = foregroundPackage.lowercase()
        val drawPkgHints = listOf(
            "paint", "draw", "sketch", "canvas", "whiteboard", "doodle",
            "ibis", "medibang", "krita", "flipaclip", "notes", "keep"
        )
        if (drawPkgHints.any { pkgLower.contains(it) }) return true

        val drawNodeKeywords = listOf("brush", "eraser", "undo", "redo", "palette", "pen", "pencil", "canvas")
        return nodes.any { n ->
            val combined = "${n.text} ${n.contentDescription} ${n.resourceId}".lowercase()
            drawNodeKeywords.any { combined.contains(it) }
        }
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
