package com.example.network

import com.example.model.CanvasBounds
import com.example.model.RecentTaskSummary
import com.example.model.ScreenNode
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.util.Locale
import kotlin.math.ln

data class UiPromptPayload(
    val isDelta: Boolean,
    val json: String,
    val totalNodes: Int,
    val sentNodes: Int
)

object PromptRagEngine {

    private const val MAX_ENCODED_NODES = 55
    private val SLIDER_CLASSES = setOf("SeekBar", "Slider")
    private val SCROLL_CONTAINER_CLASSES = setOf(
        "WebView", "ScrollView", "HorizontalScrollView", "NestedScrollView",
        "RecyclerView", "ListView", "ViewPager", "ViewPager2"
    )
    private val WORD_SPLIT_REGEX = Regex("[\\s,.;:!?()\\[\\]{}\"'/\\\\|+=*#@~`]+")
    private val STOPWORDS = setOf(
        "the", "is", "are", "am", "was", "were", "to", "in", "on", "at", "of", "for", "from",
        "and", "or", "with", "by", "as", "an", "a", "be", "my", "me", "you", "your", "please",
        "pls", "can", "could", "will", "would", "just", "now", "here", "there", "very",
        "kar", "karo", "kardo", "karna", "kiya", "do", "de", "dedo", "dena", "hai", "hain",
        "ho", "hoga", "ko", "se", "ka", "ki", "ke", "ne", "par", "pe", "ek", "aur", "bhi",
        "ab", "ye", "yah", "yeh", "wo", "woh", "mera", "meri", "mere", "tum", "aap", "mujhe"
    )
    private val FOLLOW_UP_MARKERS = setOf(
        "it", "its", "that", "this", "same", "again", "continue", "next", "more", "undo",
        "previous", "last", "earlier", "before", "then", "also", "edit", "change", "fix",
        "dubara", "dobara", "wahi", "vahi", "usse", "use", "usko", "uska", "uski", "uske",
        "unhe", "inko", "pichla", "pichli", "pichle", "phir", "fir", "reply", "bhej", "bhejo",
        "वही", "उसे", "उसको", "उसका", "उसकी", "दोबारा", "फिर", "पिछला", "पिछली", "पिछले", "भी"
    )
    const val DEFAULT_RECENT_TASK_TTL_MS = 45 * 60 * 1000L
    const val MIN_SEMANTIC_SIMILARITY = 0.42

    private val USEFUL_CLASSES = setOf(
        "EditText", "AutoCompleteTextView", "Button", "ImageButton", "ImageView",
        "CheckBox", "RadioButton", "Switch", "SwitchCompat", "ToggleButton",
        "SeekBar", "Slider", "ProgressBar", "Spinner", "WebView",
        "SurfaceView", "GLSurfaceView", "TextureView", "TabLayout", "RecyclerView",
        "ScrollView", "HorizontalScrollView", "NestedScrollView", "ViewPager", "ViewPager2"
    )

    private val MULTILINGUAL_SYNONYMS: Map<String, List<String>> get() = MultilingualKeywords.SYNONYMS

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

    fun needsEditing(goal: String, foregroundPackage: String): Boolean {
        val fgLower = foregroundPackage.lowercase(Locale.ROOT)
        if (MultilingualKeywords.EDITING_PACKAGE_HINTS.any { fgLower.contains(it) }) {
            return true
        }
        val lowerGoal = goal.lowercase(Locale.ROOT)
        return MultilingualKeywords.EDITING_KEYWORDS.any { kw ->
            val isAscii = kw.all { it.code < 128 }
            if (isAscii && !kw.contains(' ')) {
                Regex("""\b${Regex.escape(kw)}\b""").containsMatchIn(lowerGoal)
            } else {
                lowerGoal.contains(kw)
            }
        }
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
        lines += "tap{x,y} | tap_text{query} | see_screen | back | home | close_current{mode:auto|popup|app|all} | wait{ms} | ask_user{question} | ask_confirm{reason} | done{summary}"

        val needsGestureOrScroll = wideFallback ||
            needsEditing(goal, foregroundPackage) ||
            nodes.any { it.scrollable } ||
            nodes.size >= 8 ||
            tokens.any {
                it in setOf(
                    "scroll", "swipe", "drag", "zoom", "pinch", "find", "list",
                    "slider", "seek", "map", "gallery", "long", "double", "feed",
                    "form", "fill", "website", "webpage", "page", "submit",
                    "signup", "register", "login", "survey", "field"
                )
            } ||
            lowerGoal.contains("dhoond") || lowerGoal.contains("dhund") ||
            lowerGoal.contains("niche") || lowerGoal.contains("upar") ||
            lowerGoal.contains("bhar")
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
            lines += "open_app{name_or_package} | open_url{url} | web_search{query}(browser) | search_web{query}(bg) | read_url{url} | recents"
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

    private fun tokenizeCore(text: String): List<String> {
        return text.lowercase(Locale.ROOT)
            .split(WORD_SPLIT_REGEX)
            .filter { it.length >= 2 && it !in STOPWORDS }
    }

    private fun buildBigrams(tokens: List<String>): Set<String> {
        if (tokens.size < 2) return emptySet()
        val out = HashSet<String>(tokens.size)
        for (i in 0 until tokens.lastIndex) {
            out.add("${tokens[i]} ${tokens[i + 1]}")
        }
        return out
    }

    private fun buildIdfMap(documents: List<String>): Map<String, Double> {
        if (documents.isEmpty()) return emptyMap()
        val docFreq = HashMap<String, Int>()
        for (doc in documents) {
            val seen = tokenizeExpanded(doc)
            for (tok in seen) {
                if (tok !in STOPWORDS) {
                    docFreq[tok] = (docFreq[tok] ?: 0) + 1
                }
            }
        }
        val n = documents.size.toDouble()
        return docFreq.mapValues { (_, df) ->
            ln(1.0 + n / (1.0 + df.toDouble())) + 0.5
        }
    }

    private fun tokensPrefixMatch(a: String, b: String): Boolean {
        if (a.length < 4 || b.length < 4) return false
        val prefixLen = minOf(a.length, b.length).coerceAtMost(5)
        if (prefixLen < 4) return false
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        return longer.startsWith(shorter.take(prefixLen)) &&
            kotlin.math.abs(a.length - b.length) <= 4
    }

    private fun scoreTextRelevance(
        queryTokens: Set<String>,
        queryBigrams: Set<String>,
        targetText: String,
        idfMap: Map<String, Double>
    ): Double {
        if (queryTokens.isEmpty() || targetText.isBlank()) return 0.0
        val lower = targetText.lowercase(Locale.ROOT)
        val rawDocTokens = tokenizeCore(targetText)
        val docTokens = tokenizeExpanded(targetText).filterNot { it in STOPWORDS }.toSet()
        val docBigrams = buildBigrams(rawDocTokens)
        var score = 0.0
        for (qt in queryTokens) {
            if (qt.length < 2 || qt in STOPWORDS) continue
            val weight = idfMap[qt] ?: 1.2
            when {
                qt in docTokens -> score += 12.0 * weight
                docTokens.any { tokensPrefixMatch(qt, it) } -> score += 6.5 * weight
                qt.length >= 4 && lower.contains(qt) -> score += 4.5 * weight
            }
        }
        if (queryBigrams.isNotEmpty() && docBigrams.isNotEmpty()) {
            val sharedPhrases = queryBigrams.count { it in docBigrams }
            if (sharedPhrases > 0) {
                score += sharedPhrases * 10.0
            }
        }
        return score
    }

    private fun semanticBoost(cosine: Double?): Double {
        if (cosine == null || cosine < MIN_SEMANTIC_SIMILARITY) return 0.0
        return ((cosine - 0.35) / 0.65).coerceIn(0.0, 1.0) * 32.0
    }

    fun selectRelevantFacts(
        goal: String,
        foregroundPackage: String,
        facts: List<String>,
        topK: Int = 4,
        maxChars: Int = 700,
        semanticScores: Map<String, Double> = emptyMap()
    ): List<String> {
        if (facts.isEmpty()) return emptyList()
        val lowerGoal = goal.lowercase(Locale.ROOT)
        val rawQuery = "$goal $foregroundPackage"
        val queryTokens = tokenizeExpanded(rawQuery).filterNot { it in STOPWORDS }.toSet()
        val queryBigrams = buildBigrams(tokenizeCore(rawQuery))
        val explicitMemoryIntent = tokenizeExpanded(rawQuery).any {
            it in setOf("remember", "memory", "forget", "profile", "fact", "preference", "saved")
        } || lowerGoal.contains("mera ") || lowerGoal.contains("meri ") ||
            lowerGoal.contains("mere ") || lowerGoal.contains("my ") ||
            lowerGoal.contains("naam") || lowerGoal.contains("address") ||
            lowerGoal.contains("email") || lowerGoal.contains("number")

        val idfMap = buildIdfMap(facts)
        val scored = facts.mapIndexed { idx, fact ->
            var score = scoreTextRelevance(queryTokens, queryBigrams, fact, idfMap) +
                semanticBoost(semanticScores[fact])
            if (score > 0.0 || explicitMemoryIntent) {
                // Mild recency tie-breaker
                score += (idx + 1) * 0.5
            }
            idx to score
        }.filter { it.second > 0.0 }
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
        val lines = trimmed.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        val rawQuery = "$goal $foregroundPackage"
        val queryTokens = tokenizeExpanded(rawQuery).filterNot { it in STOPWORDS }.toSet()
        val queryBigrams = buildBigrams(tokenizeCore(rawQuery))
        val idfMap = buildIdfMap(lines)
        val rankedLines = lines.mapIndexed { idx, line ->
            idx to scoreTextRelevance(queryTokens, queryBigrams, line, idfMap)
        }.filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(5)
            .sortedBy { it.first }
            .map { lines[it.first] }
        return if (rankedLines.isNotEmpty()) {
            rankedLines.joinToString("\n").take(450)
        } else {
            trimmed.take(280)
        }
    }

    fun selectTaskInstructions(
        goal: String,
        foregroundPackage: String,
        instructions: List<String>,
        maxItems: Int = 4,
        maxChars: Int = 360
    ): List<String> {
        if (instructions.isEmpty()) return emptyList()
        // Keep last occurrence of case-insensitive duplicates while preserving order.
        val deduped = mutableListOf<String>()
        val seenLower = HashSet<String>()
        for (i in instructions.indices.reversed()) {
            val clean = instructions[i].trim().take(160)
            if (clean.isEmpty()) continue
            val key = clean.lowercase(Locale.ROOT)
            if (seenLower.add(key)) {
                deduped.add(clean)
            }
        }
        deduped.reverse()
        if (deduped.isEmpty()) return emptyList()

        val lastIndex = deduped.lastIndex
        val rawQuery = "$goal $foregroundPackage"
        val queryTokens = tokenizeExpanded(rawQuery).filterNot { it in STOPWORDS }.toSet()
        val queryBigrams = buildBigrams(tokenizeCore(rawQuery))
        val idfMap = buildIdfMap(deduped)
        val chosen = mutableListOf<Int>()
        var usedChars = 0

        // Always keep the most recent user instruction so active redirections never drop.
        chosen.add(lastIndex)
        usedChars += deduped[lastIndex].length + 2

        val candidateIndices = (0 until lastIndex).sortedByDescending { idx ->
            scoreTextRelevance(queryTokens, queryBigrams, deduped[idx], idfMap) + idx * 0.6
        }

        for (idx in candidateIndices) {
            if (chosen.size >= maxItems) break
            val cost = deduped[idx].length + 2
            if (usedChars + cost > maxChars) continue
            chosen.add(idx)
            usedChars += cost
        }
        return chosen.sorted().map { deduped[it] }
    }

    fun isFollowUpGoal(goal: String): Boolean {
        val rawTokens = goal.lowercase(Locale.ROOT)
            .split(WORD_SPLIT_REGEX)
            .filter { it.length >= 2 }
        return rawTokens.any { it in FOLLOW_UP_MARKERS }
    }

    fun selectRecentTasks(
        goal: String,
        foregroundPackage: String,
        recentTasks: List<RecentTaskSummary>,
        maxItems: Int = 2,
        maxChars: Int = 240,
        nowMs: Long = System.currentTimeMillis(),
        ttlMs: Long = DEFAULT_RECENT_TASK_TTL_MS,
        semanticScores: Map<String, Double> = emptyMap()
    ): List<RecentTaskSummary> {
        if (recentTasks.isEmpty()) return emptyList()
        val fresh = recentTasks.filter { task ->
            val age = nowMs - task.timestampMs
            age in 0L..ttlMs && task.goal.isNotBlank() && task.outcomeSummary.isNotBlank()
        }
        if (fresh.isEmpty()) return emptyList()

        val followUp = isFollowUpGoal(goal)
        val rawQuery = goal
        val queryTokens = tokenizeExpanded(rawQuery).filterNot { it in STOPWORDS }.toSet()
        val queryBigrams = buildBigrams(tokenizeCore(rawQuery))
        val docs = fresh.map { "${it.goal} ${it.outcomeSummary}" }
        val semanticDocs = fresh.map { "${it.goal} — ${it.outcomeSummary}" }
        val idfMap = buildIdfMap(docs)
        val isNonLauncherFg = foregroundPackage.isNotBlank() &&
            !foregroundPackage.contains("launcher", ignoreCase = true)

        val scored = fresh.mapIndexed { idx, task ->
            val semSim = semanticScores[semanticDocs[idx]] ?: semanticScores[docs[idx]]
            var score = scoreTextRelevance(queryTokens, queryBigrams, docs[idx], idfMap) +
                semanticBoost(semSim)
            val sameApp = isNonLauncherFg && task.targetPackage.isNotBlank() &&
                task.targetPackage == foregroundPackage
            val isLatest = idx == fresh.lastIndex
            if (followUp && isLatest) {
                score += 100.0
            } else if (followUp) {
                score += (idx + 1) * 2.0
            }
            if (sameApp && score > 0.0) {
                score += 5.0
            }
            val qualifies = (followUp && isLatest) ||
                score >= 10.0 ||
                (sameApp && score >= 6.0)
            Triple(idx, score, qualifies)
        }.filter { it.third }
            .sortedByDescending { it.second }

        if (scored.isEmpty()) return emptyList()

        val chosenIndices = mutableListOf<Int>()
        var usedChars = 0
        for ((idx, _, _) in scored) {
            if (chosenIndices.size >= maxItems) break
            val task = fresh[idx]
            val lineLen = task.goal.take(70).length + task.outcomeSummary.take(90).length + 10
            if (usedChars + lineLen > maxChars && chosenIndices.isNotEmpty()) continue
            chosenIndices.add(idx)
            usedChars += lineLen
        }
        return chosenIndices.sorted().map { fresh[it] }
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
                val isUnlabeledScrollContainer = shortCls in SCROLL_CONTAINER_CLASSES &&
                    cleanText.isEmpty() && cleanDesc.isEmpty() && cleanHint.isEmpty() && !node.editable
                if (node.clickable && !isUnlabeledScrollContainer) put("click", true)
                if (node.editable) put("edit", true)
                if (node.scrollable) put("scroll", true)
                if (node.selected) put("sel", true)
                if (node.checked != null) put("chk", node.checked)
                if (!node.enabled) put("dis", true)
                put("x", node.x)
                put("y", node.y)
                val needsBounds = node.hint == "canvas_surface" ||
                    shortCls in SLIDER_CLASSES ||
                    isUnlabeledScrollContainer ||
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
