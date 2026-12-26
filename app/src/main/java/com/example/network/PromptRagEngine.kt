package com.example.network

import com.example.model.CanvasBounds
import com.example.model.ScreenNode
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.util.Locale

data class UiPromptPayload(
    val isDelta: Boolean,
    val json: String,
    val totalNodes: Int,
    val sentNodes: Int
)

object PromptRagEngine {

    private const val MAX_ENCODED_NODES = 55
    private val SLIDER_CLASSES = setOf("SeekBar", "Slider")
    private val WORD_SPLIT_REGEX = Regex("[\\s,.;:!?()\\[\\]{}\"'/\\\\|+=*#@~`]+")

    private val USEFUL_CLASSES = setOf(
        "EditText", "AutoCompleteTextView", "Button", "ImageButton", "ImageView",
        "CheckBox", "RadioButton", "Switch", "SwitchCompat", "ToggleButton",
        "SeekBar", "Slider", "ProgressBar", "Spinner", "WebView",
        "SurfaceView", "GLSurfaceView", "TextureView", "TabLayout", "RecyclerView",
        "ScrollView", "HorizontalScrollView", "NestedScrollView", "ViewPager", "ViewPager2"
    )

    private val MULTILINGUAL_SYNONYMS: Map<String, List<String>> = mapOf(
        "कैलकुलेटर" to listOf("calculator", "calc", "plus", "add", "minus"),
        "कैल्कुलेटर" to listOf("calculator", "calc"),
        "जोड़" to listOf("add", "plus", "calculator"),
        "जोड़ो" to listOf("add", "plus", "calculator"),
        "प्लस" to listOf("plus", "add", "calculator"),
        "घटा" to listOf("minus", "subtract", "calculator"),
        "गुणा" to listOf("multiply", "calculator"),
        "यूट्यूब" to listOf("youtube", "video", "play"),
        "ইউটিউব" to listOf("youtube", "video"),
        "व्हाट्सएप" to listOf("whatsapp", "message", "chat", "send"),
        "मैसेज" to listOf("message", "sms", "whatsapp", "send"),
        "संदेश" to listOf("message", "sms"),
        "कॉल" to listOf("call", "phone", "dial", "contact"),
        "फ़ोन" to listOf("phone", "call", "dial"),
        "फोन" to listOf("phone", "call", "dial"),
        "नंबर" to listOf("number", "phone", "call"),
        "कैमरा" to listOf("camera", "photo", "selfie", "video"),
        "फोटो" to listOf("photo", "camera", "image", "gallery", "picture"),
        "तस्वीर" to listOf("photo", "picture", "image"),
        "सेटिंग" to listOf("settings", "wifi", "bluetooth", "display", "sound", "battery"),
        "सेटिंग्स" to listOf("settings", "wifi", "bluetooth", "display"),
        "वाईफाई" to listOf("wifi", "settings", "internet"),
        "ब्लूटूथ" to listOf("bluetooth", "settings"),
        "अलार्म" to listOf("alarm", "clock", "wake"),
        "टाइमर" to listOf("timer", "countdown"),
        "टॉर्च" to listOf("torch", "flashlight", "flash"),
        "फ्लैश" to listOf("torch", "flashlight", "flash"),
        "गाना" to listOf("music", "song", "media", "play", "audio"),
        "आवाज" to listOf("volume", "sound", "mute", "unmute"),
        "वॉल्यूम" to listOf("volume", "sound", "mute", "unmute"),
        "ब्राइटनेस" to listOf("brightness", "display", "screen"),
        "नोटिफिकेशन" to listOf("notification", "notifications"),
        "याद" to listOf("remember", "memory", "save", "fact"),
        "भूल" to listOf("forget", "memory", "remove"),
        "स्क्रीन" to listOf("screen", "screenshot", "summary", "read"),
        "बैक" to listOf("back"),
        "होम" to listOf("home"),
        "बंद" to listOf("close", "off", "stop", "mute"),
        "खोलो" to listOf("open", "launch"),
        "खॉलो" to listOf("open", "launch"),
        "खोल" to listOf("open", "launch")
    )

    private val moshi = Moshi.Builder().build()
    private val nodeListAdapter = moshi.adapter<List<Map<String, Any>>>(
        Types.newParameterizedType(List::class.java, Map::class.java)
    )

    internal fun tokenizeExpanded(text: String): Set<String> {
        val raw = text.lowercase(Locale.ROOT)
            .split(WORD_SPLIT_REGEX)
            .filter { it.length >= 2 }
        if (raw.isEmpty()) return emptySet()
        val out = LinkedHashSet<String>(raw.size * 2)
        for (token in raw) {
            out.add(token)
            MULTILINGUAL_SYNONYMS[token]?.forEach { out.add(it) }
        }
        return out
    }

    fun needsDrawing(goal: String, foregroundPackage: String): Boolean {
        val lowerGoal = goal.lowercase(Locale.ROOT)
        val tokens = tokenizeExpanded(goal)
        val fgLower = foregroundPackage.lowercase(Locale.ROOT)
        return fgLower.contains("paint") ||
            fgLower.contains("sketch") ||
            fgLower.contains("draw") ||
            tokens.any { it in setOf("draw", "sketch", "paint", "doodle", "canvas", "diagram") } ||
            lowerGoal.contains("banao") ||
            lowerGoal.contains("bana ")
    }

    fun selectActionsBlock(
        goal: String,
        foregroundPackage: String,
        nodes: List<ScreenNode>,
        hasCanvas: Boolean,
        stepNumber: Int,
        recoveryHint: String?,
        ownPackageName: String?
    ): String {
        val lowerGoal = goal.lowercase(Locale.ROOT)
        val tokens = tokenizeExpanded(goal)
        val fgLower = foregroundPackage.lowercase(Locale.ROOT)
        val isOwnOrLauncher = (!ownPackageName.isNullOrBlank() && foregroundPackage == ownPackageName) ||
            fgLower.contains("launcher") ||
            fgLower.isBlank()
        val wideFallback = recoveryHint != null || tokens.isEmpty()

        val lines = mutableListOf<String>()
        lines += "tap{x,y} | tap_text{query} | back | home | close_current{mode:auto|popup|app|all} | wait{ms} | ask_user{question} | ask_confirm{reason} | done{summary}"

        val needsGestureOrScroll = wideFallback ||
            nodes.any { it.scrollable } ||
            nodes.size >= 8 ||
            tokens.any {
                it in setOf(
                    "scroll", "swipe", "drag", "zoom", "pinch", "find", "list",
                    "slider", "seek", "map", "gallery", "long", "double", "feed"
                )
            } ||
            lowerGoal.contains("dhoond") || lowerGoal.contains("dhund") || lowerGoal.contains("niche") || lowerGoal.contains("upar")
        if (needsGestureOrScroll) {
            lines += "double_tap{x,y} | long_press{x,y} | swipe{x1,y1,x2,y2} | drag{x1,y1,x2,y2,hold_ms?} | pinch_zoom{x,y,direction:in|out,span} | scroll{direction:up|down|left|right} | scroll_find{query,direction,max_scrolls}"
        }

        val needsTextTools = wideFallback ||
            nodes.any { it.editable } ||
            tokens.any {
                it in setOf(
                    "type", "write", "text", "search", "edit", "delete", "clear",
                    "copy", "paste", "clipboard", "share", "message", "sms",
                    "whatsapp", "email", "mail", "gmail", "note", "reply", "name", "send"
                )
            } ||
            lowerGoal.contains("likh") || lowerGoal.contains("bhej") || lowerGoal.contains("mitao")
        if (needsTextTools) {
            lines += "type{text} | delete_char{count?} | clear_text | select_all | copy_selection | paste | press_enter | clipboard_set{text} | share_text{text}"
        }

        val needsAppOrWeb = wideFallback ||
            stepNumber == 1 ||
            isOwnOrLauncher ||
            tokens.any {
                it in setOf(
                    "open", "launch", "app", "url", "web", "google", "search", "browser",
                    "youtube", "recents", "switch", "news", "weather", "score", "price",
                    "latest", "today", "who", "what", "when", "find", "lookup", "read", "article", "chrome"
                )
            } ||
            lowerGoal.contains("http") ||
            lowerGoal.contains("batao") ||
            lowerGoal.contains("kya hai")
        if (needsAppOrWeb) {
            lines += "open_app{name_or_package} | open_url{url} | web_search{query} | search_web{query} | read_url{url} | recents"
        }

        if (hasCanvas || needsDrawing(goal, foregroundPackage)) {
            lines += "draw_path{strokes:[[{x,y},...]],coord_space:\"normalized\"} (0..1000 safe box; omit=px) | draw_text{text,cx?,cy?,font_size?}"
        }

        val needsComms = wideFallback ||
            fgLower.contains("dialer") || fgLower.contains("telecom") || fgLower.contains("messaging") || fgLower.contains("mms") ||
            tokens.any { it in setOf("call", "dial", "phone", "contact", "speaker", "sms", "message", "notification", "notifications", "reply", "dismiss") }
        if (needsComms) {
            lines += "call_contact{target} | dial_number{target} | toggle_speaker{mode:on|off|toggle} | send_sms{phone,message} | read_notifications{query} | reply_notification{target,message} | dismiss_notification{target} | notifications"
        }

        val deviceTools = mutableListOf<String>()
        if (wideFallback || tokens.any { it in setOf("alarm", "timer", "clock", "wake", "countdown") }) {
            deviceTools += "set_alarm{hour:0-23,minute,label} | set_timer{seconds,label}"
        }
        if (wideFallback || tokens.any { it in setOf("torch", "flashlight", "flash", "light") }) {
            deviceTools += "toggle_torch{mode:on|off|toggle}"
        }
        if (wideFallback || tokens.any { it in setOf("music", "song", "media", "play", "pause", "next", "previous", "stop", "audio") }) {
            deviceTools += "media_control{command:play_pause|next|previous|stop}"
        }
        if (wideFallback || tokens.any { it in setOf("camera", "photo", "selfie", "video") }) {
            deviceTools += "open_camera{mode:photo|video|selfie}"
        }
        if (wideFallback || tokens.any { it in setOf("lock", "volume", "sound", "mute", "unmute", "brightness", "display", "dnd", "silent", "settings", "wifi", "bluetooth", "battery", "storage", "accessibility", "quick") }) {
            deviceTools += "lock_screen | volume{direction:up|down|mute|unmute} | quick_settings | set_brightness{level?:0-100,delta?:up|down,auto?:bool} | set_dnd{mode:on|off|priority|alarms|toggle} | open_settings{section:wifi|bluetooth|display|sound|battery|apps|storage|accessibility|main}"
        }
        if (deviceTools.isNotEmpty()) {
            lines += deviceTools.joinToString(" | ")
        }

        val utilityTools = mutableListOf<String>()
        if (wideFallback || tokens.any { it in setOf("screen", "screenshot", "summary", "read", "annotate", "highlight", "mark", "show", "point") } || nodes.size < 8) {
            utilityTools += "take_screenshot | annotate{x,y,label,shape:circle|arrow|box}"
        }
        if (tokens.any { it in setOf("remember", "memory", "forget", "save", "fact") }) {
            utilityTools += "remember{fact} | forget{query}"
        }
        if (utilityTools.isNotEmpty()) {
            lines += utilityTools.joinToString(" | ")
        }

        return lines.joinToString("\n")
    }

    fun selectRelevantFacts(
        goal: String,
        foregroundPackage: String,
        facts: List<String>,
        topK: Int = 4,
        maxChars: Int = 700
    ): List<String> {
        if (facts.isEmpty()) return emptyList()
        val lowerGoal = goal.lowercase(Locale.ROOT)
        val queryTokens = tokenizeExpanded("$goal $foregroundPackage")
        val explicitMemoryIntent = queryTokens.any {
            it in setOf("remember", "memory", "forget", "profile", "fact", "preference", "saved")
        } || lowerGoal.contains("mera ") || lowerGoal.contains("meri ") ||
            lowerGoal.contains("mere ") || lowerGoal.contains("my ") ||
            lowerGoal.contains("naam") || lowerGoal.contains("address") ||
            lowerGoal.contains("email") || lowerGoal.contains("number")

        val scored = facts.mapIndexed { idx, fact ->
            val factLower = fact.lowercase(Locale.ROOT)
            val factTokens = tokenizeExpanded(fact)
            var score = 0
            for (qt in queryTokens) {
                if (qt.length >= 2 && (qt in factTokens || factLower.contains(qt))) {
                    score += 10
                }
            }
            // Mild recency tie-breaker
            if (score > 0 || explicitMemoryIntent) {
                score += (idx + 1)
            }
            idx to score
        }.filter { it.second > 0 }
            .sortedByDescending { it.second }

        if (scored.isEmpty()) return emptyList()

        val limit = if (explicitMemoryIntent) topK.coerceAtLeast(6) else topK
        val charLimit = if (explicitMemoryIntent) maxChars.coerceAtLeast(1200) else maxChars
        val chosenIndices = mutableListOf<Int>()
        var used = 0
        for ((idx, _) in scored) {
            if (chosenIndices.size >= limit) break
            val len = facts[idx].take(200).length + 3
            if (used + len > charLimit && chosenIndices.isNotEmpty()) break
            chosenIndices.add(idx)
            used += len
        }
        return chosenIndices.sorted().map { facts[it] }
    }

    fun selectCustomInstructions(
        goal: String,
        foregroundPackage: String,
        customInstructions: String
    ): String {
        val trimmed = customInstructions.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length <= 280) return trimmed
        val queryTokens = tokenizeExpanded("$goal $foregroundPackage")
        val relevantLines = trimmed.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter { line ->
                val lower = line.lowercase(Locale.ROOT)
                queryTokens.any { lower.contains(it) }
            }
            .toList()
        return if (relevantLines.isNotEmpty()) {
            relevantLines.joinToString("\n").take(450)
        } else {
            trimmed.take(280)
        }
    }

    fun buildUiPromptPayload(
        goal: String,
        previousPackage: String?,
        previousNodes: List<ScreenNode>,
        currentPackage: String,
        currentNodes: List<ScreenNode>,
        screenChanged: Boolean?,
        recoveryHint: String?
    ): UiPromptPayload {
        if (currentNodes.isEmpty()) {
            return UiPromptPayload(isDelta = false, json = "[]", totalNodes = 0, sentNodes = 0)
        }
        val queryTokens = tokenizeExpanded(goal)
        val canTryDelta = previousPackage != null &&
            previousPackage == currentPackage &&
            previousNodes.isNotEmpty() &&
            recoveryHint == null &&
            screenChanged != false &&
            currentNodes.size >= 10

        if (canTryDelta) {
            val prevSigs = previousNodes.mapTo(HashSet(previousNodes.size)) { nodeSignature(it) }
            val changed = currentNodes.filter { nodeSignature(it) !in prevSigs }
            if (changed.isNotEmpty() && changed.size <= (currentNodes.size * 0.45f).toInt().coerceAtLeast(3)) {
                val selectedDelta = rankAndCapNodes(changed, queryTokens, limit = 20)
                return UiPromptPayload(
                    isDelta = true,
                    json = encodeCompactNodes(selectedDelta, totalScreenNodes = currentNodes.size),
                    totalNodes = currentNodes.size,
                    sentNodes = selectedDelta.size
                )
            }
        }

        val selected = rankAndCapNodes(currentNodes, queryTokens, limit = MAX_ENCODED_NODES)
        return UiPromptPayload(
            isDelta = false,
            json = encodeCompactNodes(selected, totalScreenNodes = selected.size),
            totalNodes = currentNodes.size,
            sentNodes = selected.size
        )
    }

    internal fun encodeSmartNodes(nodes: List<ScreenNode>, goal: String = ""): String {
        val queryTokens = tokenizeExpanded(goal)
        val selected = rankAndCapNodes(nodes, queryTokens, limit = MAX_ENCODED_NODES)
        return encodeCompactNodes(selected, totalScreenNodes = selected.size)
    }

    private fun rankAndCapNodes(
        nodes: List<ScreenNode>,
        queryTokens: Set<String>,
        limit: Int
    ): List<ScreenNode> {
        if (nodes.size <= limit) return nodes
        return nodes.sortedByDescending { node ->
            var score = 0
            if (node.editable) score += 120
            if (node.hint == "canvas_surface") score += 95
            if (queryTokens.isNotEmpty()) {
                val hay = "${node.text} ${node.contentDescription} ${node.hint} ${node.resourceId.substringAfterLast('/')}".lowercase(Locale.ROOT)
                if (queryTokens.any { hay.contains(it) }) score += 85
            }
            if (node.clickable) score += 60
            if (node.scrollable) score += 50
            if (node.text.isNotEmpty()) score += 35
            if (node.contentDescription.isNotEmpty()) score += 25
            if (node.hint.isNotEmpty()) score += 15
            if (!node.enabled) score -= 15
            score
        }.take(limit).sortedBy { it.index }
    }

    private fun encodeCompactNodes(
        selected: List<ScreenNode>,
        totalScreenNodes: Int
    ): String {
        val includeBoundsOnGeneralNodes = totalScreenNodes <= 24
        val compact = selected.map { node ->
            val shortCls = node.className.substringAfterLast('.')
            val cleanText = node.text.take(48)
            val cleanDesc = node.contentDescription.take(48)
            val cleanHint = node.hint.take(28)
            buildMap<String, Any> {
                put("i", node.index)
                if (cleanText.isNotEmpty()) put("t", cleanText)
                if (cleanDesc.isNotEmpty() && !cleanDesc.equals(cleanText, ignoreCase = true)) {
                    put("d", cleanDesc)
                }
                if (cleanHint.isNotEmpty() &&
                    !cleanHint.equals(cleanText, ignoreCase = true) &&
                    !cleanHint.equals(cleanDesc, ignoreCase = true)
                ) {
                    put("h", cleanHint)
                }
                if (node.resourceId.isNotEmpty()) put("r", node.resourceId.substringAfterLast('/').take(32))
                if (shortCls in USEFUL_CLASSES) put("c", shortCls)
                if (node.clickable) put("click", true)
                if (node.editable) put("edit", true)
                if (node.scrollable) put("scroll", true)
                if (node.selected) put("sel", true)
                if (node.checked != null) put("chk", node.checked)
                if (!node.enabled) put("dis", true)
                put("x", node.x)
                put("y", node.y)
                val needsBounds = node.hint == "canvas_surface" ||
                    shortCls in SLIDER_CLASSES ||
                    (includeBoundsOnGeneralNodes && (node.clickable || node.editable || node.scrollable))
                if (needsBounds && node.right > node.left && node.bottom > node.top) {
                    put("b", listOf(node.left, node.top, node.right, node.bottom))
                }
            }
        }
        return nodeListAdapter.toJson(compact)
    }

    private fun nodeSignature(node: ScreenNode): String {
        return "${node.x / 16}|${node.y / 16}|${node.text}|${node.contentDescription}|${node.selected}|${node.checked}|${node.enabled}"
    }
}
