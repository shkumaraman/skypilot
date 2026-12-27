package com.example.agent

import android.content.Context
import com.example.model.AgentAction
import com.example.network.PromptRagEngine
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.util.Locale

data class CachedSkill(
    val normalizedGoal: String,
    val rawGoal: String,
    val targetPackage: String,
    val stepSignatures: List<String>,
    val replayJsonSteps: List<String>,
    val doneSummary: String,
    val replayableZeroToken: Boolean,
    val hitCount: Int = 1,
    val updatedAtMs: Long = System.currentTimeMillis()
)

class AppSkillCache(
    private val context: Context? = null
) {
    private val moshi = Moshi.Builder().build()
    private val listAdapter = moshi.adapter<List<Map<String, Any?>>>(
        Types.newParameterizedType(List::class.java, Map::class.java)
    )
    private val lock = Any()
    private val skills = LinkedHashMap<String, CachedSkill>()

    init {
        loadFromPrefs()
    }

    fun recordSuccessfulFlow(
        goal: String,
        targetPackage: String,
        executedActions: List<AgentAction>,
        doneSummary: String
    ) {
        val norm = normalizeGoal(goal)
        if (norm.isEmpty()) return
        if (executedActions.isEmpty() || executedActions.size > MAX_CACHED_STEPS) return
        if (executedActions.any { it is AgentAction.AskUser || it is AgentAction.AskConfirm || it is AgentAction.Done }) return
        if (executedActions.any { isSensitiveOrEphemeral(it) }) return

        val replayable = executedActions.all { isSafeForZeroTokenReplay(it) }
        val jsonSteps = if (replayable) {
            executedActions.mapNotNull { toReplayJson(it) }.takeIf { it.size == executedActions.size }.orEmpty()
        } else {
            emptyList()
        }

        val stepSignatures = executedActions.map { it.compactSignature() }
        val trimmedGoal = goal.trim().take(120)
        val trimmedPkg = targetPackage.trim()
        val trimmedSummary = doneSummary.trim().take(140)
        val isReplayableZeroToken = replayable && jsonSteps.isNotEmpty()
        val nowMs = System.currentTimeMillis()

        synchronized(lock) {
            val nextHitCount = (skills[norm]?.hitCount ?: 0) + 1
            val entry = CachedSkill(
                normalizedGoal = norm,
                rawGoal = trimmedGoal,
                targetPackage = trimmedPkg,
                stepSignatures = stepSignatures,
                replayJsonSteps = jsonSteps,
                doneSummary = trimmedSummary,
                replayableZeroToken = isReplayableZeroToken,
                hitCount = nextHitCount,
                updatedAtMs = nowMs
            )
            skills.remove(norm)
            skills[norm] = entry
            while (skills.size > MAX_SKILLS) {
                val oldestKey = skills.entries.minByOrNull { it.value.updatedAtMs }?.key ?: break
                skills.remove(oldestKey)
            }
            saveToPrefsLocked()
        }
    }

    fun findExactReplayableSkill(goal: String, foregroundPackage: String = ""): CachedSkill? {
        val norm = normalizeGoal(goal)
        if (norm.isEmpty()) return null
        return synchronized(lock) {
            val hit = skills[norm] ?: return@synchronized null
            if (!hit.replayableZeroToken || hit.replayJsonSteps.isEmpty()) return@synchronized null
            val firstSig = hit.stepSignatures.firstOrNull().orEmpty()
            val startsSelfContained = SELF_CONTAINED_START_PREFIXES.any { firstSig.startsWith(it) }
            if (!startsSelfContained &&
                foregroundPackage.isNotBlank() &&
                hit.targetPackage.isNotBlank() &&
                hit.targetPackage != foregroundPackage
            ) {
                return@synchronized null
            }
            hit
        }
    }

    fun findSimilarFlowHint(goal: String, foregroundPackage: String): String? {
        val norm = normalizeGoal(goal)
        if (norm.isEmpty()) return null
        val queryTokens = PromptRagEngine.tokenizeExpanded(goal)
        if (queryTokens.isEmpty()) return null

        val best = synchronized(lock) {
            var topSkill: CachedSkill? = null
            var topScore = 0.0
            for (skill in skills.values) {
                if (skill.normalizedGoal == norm) {
                    topSkill = skill
                    topScore = 1.0
                    break
                }
                val skillTokens = PromptRagEngine.tokenizeExpanded(skill.rawGoal)
                if (skillTokens.isEmpty()) continue
                val inter = queryTokens.count { it in skillTokens }
                if (inter == 0) continue
                val union = (queryTokens + skillTokens).size.coerceAtLeast(1)
                var score = inter.toDouble() / union.toDouble()
                if (foregroundPackage.isNotBlank() && skill.targetPackage == foregroundPackage) {
                    score += 0.15
                }
                if (score > topScore && score >= 0.42) {
                    topScore = score
                    topSkill = skill
                }
            }
            topSkill
        } ?: return null

        val compactFlow = best.stepSignatures.take(6).joinToString(" -> ")
        return "Known working flow: $compactFlow"
    }

    fun count(): Int = synchronized(lock) { skills.size }

    fun clear() {
        synchronized(lock) {
            skills.clear()
            saveToPrefsLocked()
        }
    }

    private fun isSensitiveOrEphemeral(action: AgentAction): Boolean {
        return when (action) {
            is AgentAction.SendSms,
            is AgentAction.CallContact,
            is AgentAction.DialNumber,
            is AgentAction.OpenWhatsApp,
            is AgentAction.ReplyNotification,
            is AgentAction.DismissNotification,
            is AgentAction.LockScreen,
            is AgentAction.SetAlarm,
            is AgentAction.SetTimer,
            is AgentAction.DrawPath,
            is AgentAction.DrawText,
            is AgentAction.RememberFact,
            is AgentAction.ForgetFact -> true
            else -> false
        }
    }

    private fun isSafeForZeroTokenReplay(action: AgentAction): Boolean {
        return when (action) {
            is AgentAction.OpenApp,
            is AgentAction.OpenSettings,
            is AgentAction.OpenUrl,
            is AgentAction.WebSearch,
            is AgentAction.TapText,
            is AgentAction.ScrollFind,
            is AgentAction.Scroll,
            is AgentAction.TypeText,
            is AgentAction.DeleteChar,
            is AgentAction.ClearText,
            is AgentAction.SelectAll,
            is AgentAction.PressEnter,
            is AgentAction.Back,
            is AgentAction.Home,
            is AgentAction.ToggleTorch,
            is AgentAction.MediaControl,
            is AgentAction.AdjustVolume,
            is AgentAction.SetBrightness,
            is AgentAction.SetDnd,
            is AgentAction.Wait -> true
            else -> false
        }
    }

    private fun toReplayJson(action: AgentAction): String? {
        val map: Map<String, Any?> = when (action) {
            is AgentAction.OpenApp -> mapOf("action" to "open_app", "name" to action.target)
            is AgentAction.OpenSettings -> mapOf("action" to "open_settings", "section" to action.section)
            is AgentAction.OpenUrl -> mapOf("action" to "open_url", "url" to action.url)
            is AgentAction.WebSearch -> mapOf("action" to "web_search", "query" to action.query)
            is AgentAction.TapText -> mapOf("action" to "tap_text", "query" to action.query)
            is AgentAction.ScrollFind -> mapOf(
                "action" to "scroll_find",
                "query" to action.query,
                "direction" to action.direction.wireName,
                "max_scrolls" to action.maxScrolls
            )
            is AgentAction.Scroll -> mapOf("action" to "scroll", "direction" to action.direction.wireName)
            is AgentAction.TypeText -> mapOf("action" to "type", "text" to action.text)
            is AgentAction.DeleteChar -> mapOf("action" to "delete_char", "count" to action.count)
            is AgentAction.ClearText -> mapOf("action" to "clear_text")
            is AgentAction.SelectAll -> mapOf("action" to "select_all")
            is AgentAction.PressEnter -> mapOf("action" to "press_enter")
            is AgentAction.Back -> mapOf("action" to "back")
            is AgentAction.Home -> mapOf("action" to "home")
            is AgentAction.ToggleTorch -> mapOf("action" to "toggle_torch", "mode" to action.mode)
            is AgentAction.MediaControl -> mapOf("action" to "media_control", "command" to action.command)
            is AgentAction.AdjustVolume -> mapOf("action" to "volume", "direction" to action.direction)
            is AgentAction.SetBrightness -> buildMap {
                put("action", "set_brightness")
                if (action.level != null) put("level", action.level)
                if (action.delta.isNotEmpty()) put("delta", action.delta)
                if (action.auto) put("auto", true)
            }
            is AgentAction.SetDnd -> mapOf("action" to "set_dnd", "mode" to action.mode)
            is AgentAction.Wait -> mapOf("action" to "wait", "ms" to action.ms)
            else -> return null
        }
        return moshi.adapter<Map<String, Any?>>(
            Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
        ).toJson(map)
    }

    private fun normalizeGoal(goal: String): String {
        return goal.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
    }

    private fun loadFromPrefs() {
        val ctx = context ?: return
        try {
            val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_SKILLS_JSON, null) ?: return
            val parsed = listAdapter.fromJson(raw) ?: return
            synchronized(lock) {
                skills.clear()
                for (item in parsed) {
                    val norm = item["normalizedGoal"]?.toString()?.takeIf { it.isNotEmpty() } ?: continue
                    val sigs = (item["stepSignatures"] as? List<*>)?.mapNotNull { it?.toString() }.orEmpty()
                    val replay = (item["replayJsonSteps"] as? List<*>)?.mapNotNull { it?.toString() }.orEmpty()
                    if (sigs.isEmpty()) continue
                    skills[norm] = CachedSkill(
                        normalizedGoal = norm,
                        rawGoal = item["rawGoal"]?.toString().orEmpty(),
                        targetPackage = item["targetPackage"]?.toString().orEmpty(),
                        stepSignatures = sigs,
                        replayJsonSteps = replay,
                        doneSummary = item["doneSummary"]?.toString().orEmpty(),
                        replayableZeroToken = (item["replayableZeroToken"] as? Boolean == true) && replay.isNotEmpty(),
                        hitCount = (item["hitCount"] as? Number)?.toInt() ?: 1,
                        updatedAtMs = (item["updatedAtMs"] as? Number)?.toLong() ?: System.currentTimeMillis()
                    )
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun saveToPrefsLocked() {
        val ctx = context ?: return
        try {
            val payload = skills.values.map { skill ->
                mapOf(
                    "normalizedGoal" to skill.normalizedGoal,
                    "rawGoal" to skill.rawGoal,
                    "targetPackage" to skill.targetPackage,
                    "stepSignatures" to skill.stepSignatures,
                    "replayJsonSteps" to skill.replayJsonSteps,
                    "doneSummary" to skill.doneSummary,
                    "replayableZeroToken" to skill.replayableZeroToken,
                    "hitCount" to skill.hitCount,
                    "updatedAtMs" to skill.updatedAtMs
                )
            }
            val json = listAdapter.toJson(payload)
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_SKILLS_JSON, json)
                .apply()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val PREFS_NAME = "skypilot_skill_cache"
        private const val KEY_SKILLS_JSON = "skills_v1"
        private const val MAX_SKILLS = 40
        private const val MAX_CACHED_STEPS = 8
        private val SELF_CONTAINED_START_PREFIXES = listOf(
            "open_app(",
            "open_settings(",
            "open_url(",
            "web_search(",
            "toggle_torch(",
            "media_control(",
            "volume(",
            "set_brightness(",
            "set_dnd(",
            "home("
        )
    }
}
