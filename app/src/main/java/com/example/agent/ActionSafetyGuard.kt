package com.example.agent

import com.example.model.AgentAction
import com.example.model.ScreenNode
import com.example.network.MultilingualKeywords
import kotlin.math.abs

/**
 * Local, zero-token safety checks that prevent wrong clicks from derailing a task:
 *  1. Pre-tap target verification (blocks stale taps if screen/target shifted during AI latency).
 *  2. Risky tap detection (prompts user Approve/Cancel on destructive or financial buttons).
 *  3. Unexpected app switch rollback (auto-presses Back on accidental ad/app redirects).
 */
object ActionSafetyGuard {

    sealed class TapCheckResult {
        data object Allow : TapCheckResult()
        data class Block(val reason: String) : TapCheckResult()
    }

    fun findNodeAtPoint(nodes: List<ScreenNode>, x: Int, y: Int): ScreenNode? {
        if (nodes.isEmpty()) return null
        val containing = nodes.filter { n ->
            x in n.left..n.right && y in n.top..n.bottom
        }
        if (containing.isNotEmpty()) {
            return containing.minWithOrNull(
                compareBy<ScreenNode>(
                    { if (nodeLabel(it).isNotBlank()) 0 else 1 },
                    { (it.right - it.left).coerceAtLeast(1).toLong() * (it.bottom - it.top).coerceAtLeast(1).toLong() },
                    { if (it.clickable) 0 else 1 }
                )
            )
        }
        // Soft proximity fallback for tiny targets where bounds are tight.
        return nodes.filter { nodeLabel(it).isNotBlank() && it.clickable }
            .minByOrNull { abs(it.x - x) + abs(it.y - y) }
            ?.takeIf { abs(it.x - x) <= 36 && abs(it.y - y) <= 36 }
    }

    fun nodeLabel(node: ScreenNode?): String {
        if (node == null) return ""
        return node.text.trim()
            .ifEmpty { node.contentDescription.trim() }
            .ifEmpty { node.hint.trim() }
    }

    fun verifyPackageMatch(
        plannedPackage: String,
        livePackage: String
    ): TapCheckResult {
        val cleanPlannedPkg = plannedPackage.trim()
        val cleanLivePkg = livePackage.trim()
        if (cleanPlannedPkg.isNotEmpty() &&
            cleanPlannedPkg != "unknown" &&
            cleanLivePkg.isNotEmpty() &&
            cleanLivePkg != "unknown" &&
            cleanPlannedPkg != cleanLivePkg
        ) {
            return TapCheckResult.Block(
                "Screen switched from $cleanPlannedPkg to $cleanLivePkg before tap — re-reading screen."
            )
        }
        return TapCheckResult.Allow
    }

    fun verifyTapTarget(
        x: Int,
        y: Int,
        plannedPackage: String,
        plannedNodes: List<ScreenNode>,
        livePackage: String,
        liveNodes: List<ScreenNode>
    ): TapCheckResult {
        val pkgCheck = verifyPackageMatch(plannedPackage, livePackage)
        if (pkgCheck is TapCheckResult.Block) {
            return pkgCheck
        }

        if (plannedNodes.isEmpty() || liveNodes.isEmpty()) {
            return TapCheckResult.Allow
        }

        val plannedNode = findNodeAtPoint(plannedNodes, x, y)
        val plannedLabel = nodeLabel(plannedNode)
        if (plannedLabel.isBlank() || isVolatileLabel(plannedLabel)) {
            return TapCheckResult.Allow
        }

        val liveNode = findNodeAtPoint(liveNodes, x, y)
        val liveLabel = nodeLabel(liveNode)

        if (liveLabel.isNotBlank() && !isVolatileLabel(liveLabel)) {
            if (!labelsCompatible(plannedLabel, liveLabel)) {
                return TapCheckResult.Block(
                    "Target at ($x,$y) changed from '${plannedLabel.take(32)}' to '${liveLabel.take(32)}' — tap skipped."
                )
            }
            return TapCheckResult.Allow
        }

        // If the planned labelled target vanished from (x, y) and clearly moved elsewhere on screen, skip stale tap.
        if (plannedNode != null && (plannedNode.clickable || plannedNode.editable)) {
            val movedElsewhere = liveNodes.any { candidate ->
                val cl = nodeLabel(candidate)
                cl.isNotBlank() &&
                    labelsCompatible(plannedLabel, cl) &&
                    (abs(candidate.x - x) > 90 || abs(candidate.y - y) > 90)
            }
            if (movedElsewhere) {
                return TapCheckResult.Block(
                    "Target '${plannedLabel.take(32)}' moved before tap — re-reading screen."
                )
            }
        }

        return TapCheckResult.Allow
    }

    fun detectRiskyTapLabel(
        node: ScreenNode?,
        action: AgentAction
    ): String? {
        val rawLabel = when (action) {
            is AgentAction.TapText -> nodeLabel(node).ifBlank { action.query.trim() }
            else -> nodeLabel(node)
        }
        val label = rawLabel.trim()
        if (label.isEmpty()) return null
        val lower = label.lowercase()

        if (SAFE_EXACT_LABELS.contains(lower) ||
            SAFE_PHRASE_EXCLUSIONS.any { lower.contains(it) } ||
            MultilingualKeywords.SAFE_TAP_PHRASE_EXCLUSIONS_INDIC.any { lower.contains(it) }
        ) {
            return null
        }

        val matchesPhrase = RISKY_PHRASES.any { lower.contains(it) } ||
            MultilingualKeywords.RISKY_TAP_PHRASES_INDIC.any { lower.contains(it) }
        val isShortButtonLabel = label.length <= 36 && lower.split(Regex("\\s+")).size <= 4
        val matchesSingleWord = isShortButtonLabel && RISKY_SINGLE_WORDS.any { word ->
            Regex("""\b${Regex.escape(word)}\b""").containsMatchIn(lower)
        }
        return if (matchesPhrase || matchesSingleWord) label.take(48) else null
    }

    fun findNodeForTapText(nodes: List<ScreenNode>, query: String): ScreenNode? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        val tokens = q.split(Regex("\\s+")).filter { it.length >= 2 }
        return nodes.mapNotNull { n ->
            val fields = listOf(n.text, n.contentDescription, n.hint)
            var best = 0
            for (raw in fields) {
                val f = raw.trim().lowercase()
                if (f.isEmpty()) continue
                val s = when {
                    f == q -> 100
                    f.startsWith(q) -> 80
                    f.contains(q) -> 60
                    tokens.size >= 2 && tokens.all { tok -> f.contains(tok) } -> 50
                    else -> 0
                }
                if (s > best) best = s
            }
            if (best == 0) return@mapNotNull null
            if (n.clickable) best += 15
            if (n.enabled) best += 5
            n to best
        }.maxByOrNull { it.second }?.first
    }

    fun shouldAutoBackOnUnexpectedApp(
        action: AgentAction,
        beforePackage: String,
        afterPackage: String,
        goal: String,
        ownPackageName: String,
        afterAppLabel: String = ""
    ): Boolean {
        val isTapAction = action is AgentAction.Tap ||
            action is AgentAction.DoubleTap ||
            action is AgentAction.LongPress ||
            action is AgentAction.TapText
        if (!isTapAction) return false

        val before = beforePackage.trim()
        val after = afterPackage.trim()
        if (before.isEmpty() || after.isEmpty() || before == "unknown" || after == "unknown") return false
        if (before == after) return false
        if (before == ownPackageName || after == ownPackageName) return false
        if (isLauncherPackage(before) || isLauncherPackage(after)) return false
        if (isExpectedSystemTransitionPackage(after)) return false

        val goalLower = goal.lowercase()
        val reasonLower = action.reason.lowercase()
        val intentText = "$goalLower $reasonLower"

        // If the destination app's own name or package token is explicitly mentioned, allow it.
        val afterTokens = extractPackageTokens(after, afterAppLabel)
        if (afterTokens.any { token -> containsWord(intentText, token) }) return false

        // Only allow generic redirect markers when they describe this specific tap (action.reason)
        // or strong destination categories in the user's goal.
        if (TAP_REASON_SWITCH_MARKERS.any { containsWord(reasonLower, it) }) return false
        if (GOAL_CATEGORY_SWITCH_MARKERS.any { containsWord(goalLower, it) }) return false

        return true
    }

    private fun containsWord(haystack: String, needle: String): Boolean {
        val clean = needle.trim()
        if (clean.isEmpty()) return false
        val isAscii = clean.all { it.code < 128 }
        return if (isAscii) {
            Regex("""\b${Regex.escape(clean)}\b""").containsMatchIn(haystack)
        } else {
            haystack.contains(clean)
        }
    }

    private fun extractPackageTokens(pkg: String, label: String): List<String> {
        val tokens = mutableListOf<String>()
        label.trim().lowercase().takeIf { it.length >= 3 }?.let { tokens.add(it) }
        pkg.lowercase()
            .split('.', '_', '-')
            .filter { it.length >= 4 && it !in IGNORED_PKG_SEGMENTS }
            .forEach { tokens.add(it) }
        return tokens
    }

    private fun labelsCompatible(a: String, b: String): Boolean {
        val na = normalizeLabel(a)
        val nb = normalizeLabel(b)
        if (na == nb || na.contains(nb) || nb.contains(na)) return true
        val ta = na.split(' ').filter { it.length >= 2 }.toSet()
        val tb = nb.split(' ').filter { it.length >= 2 }.toSet()
        return ta.isNotEmpty() && tb.isNotEmpty() && ta.intersect(tb).isNotEmpty()
    }

    private fun normalizeLabel(raw: String): String {
        return raw.lowercase().replace(Regex("""[^\p{L}\p{M}\p{N}]+"""), " ").trim()
    }

    private fun isVolatileLabel(label: String): Boolean {
        val compact = label.trim()
        if (compact.length <= 2) return true
        return TIME_OR_COUNTER_REGEX.matches(compact)
    }

    private fun isLauncherPackage(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p.contains("launcher") ||
            p == "com.miui.home" ||
            p == "com.mi.android.globallauncher" ||
            p == "com.oppo.launcher" ||
            p == "com.bbk.launcher2" ||
            p == "com.huawei.android.launcher" ||
            p == "com.google.android.apps.nexuslauncher"
    }

    private fun isExpectedSystemTransitionPackage(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p == "android" ||
            p.contains("systemui") ||
            p.contains("permissioncontroller") ||
            p.contains("packageinstaller") ||
            p.contains("settings") ||
            p.contains("documentsui") ||
            p.contains("media.module") ||
            p.contains("photopicker") ||
            p.contains("autofill") ||
            p.contains("inputmethod") ||
            p.contains("dialer") ||
            p.contains("camera") ||
            p.contains("telecom") ||
            p.contains("contacts") ||
            p.contains("share")
    }

    private val TIME_OR_COUNTER_REGEX = Regex("""^\d+[:./%-]?\d*(?:\s*(?:am|pm|s|m|h|%|k|mb|gb))?$""", RegexOption.IGNORE_CASE)

    private val RISKY_PHRASES = listOf(
        "factory reset",
        "erase all data",
        "clear all data",
        "delete account",
        "remove account",
        "permanently delete",
        "delete all",
        "sign out",
        "log out",
        "logout",
        "pay now",
        "proceed to pay",
        "confirm payment",
        "send money",
        "transfer money",
        "place order",
        "complete purchase",
        "buy now",
        "checkout",
        "uninstall"
    )

    private val RISKY_SINGLE_WORDS = listOf(
        "delete",
        "uninstall",
        "erase",
        "wipe",
        "pay",
        "buy"
    )

    private val SAFE_EXACT_LABELS = setOf(
        "search",
        "cancel",
        "undo",
        "backspace"
    )

    private val SAFE_PHRASE_EXCLUSIONS = listOf(
        "delete char",
        "my orders",
        "view order",
        "order history",
        "payment history",
        "payment methods"
    )

    private val TAP_REASON_SWITCH_MARKERS = listOf(
        "share",
        "browser",
        "website",
        "link",
        "url",
        "play store",
        "app store",
        "install",
        "call",
        "email",
        "mail",
        "map",
        "navigate",
        "switch to"
    )

    private val GOAL_CATEGORY_SWITCH_MARKERS = listOf(
        "play store",
        "app store",
        "browser",
        "website",
        "maps",
        "navigate",
        "email",
        "share"
    )

    private val IGNORED_PKG_SEGMENTS = setOf(
        "com", "org", "net", "app", "apps", "android", "google", "mobile", "client", "lite"
    )
}
