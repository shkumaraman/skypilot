package com.example.network

import com.example.model.AgentAction
import com.example.model.AnnotationShape
import com.example.model.ScreenPoint
import com.example.model.ScrollDirection
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types

sealed class ParseResult {
    data class Success(val action: AgentAction) : ParseResult()
    data class Failure(val error: String) : ParseResult()
}

object ActionJsonParser {

    private val moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    fun parse(rawText: String, screenWidth: Int, screenHeight: Int): ParseResult {
        val maxW = screenWidth.coerceAtLeast(1)
        val maxH = screenHeight.coerceAtLeast(1)
        val jsonObject = extractJsonObject(rawText)
            ?: return ParseResult.Failure("No JSON object found in model response.")
        val map = try {
            mapAdapter.fromJson(jsonObject)
        } catch (e: Exception) {
            return ParseResult.Failure("Invalid JSON syntax: ${e.message ?: "parse error"}")
        } ?: return ParseResult.Failure("Empty JSON payload.")

        val actionName = (map["action"] ?: map["type"])?.toString()?.trim()?.lowercase()
            ?: return ParseResult.Failure("Missing 'action' field.")
        val reason = map["reason"]?.toString()?.trim().orEmpty()

        return when (actionName) {
            "tap" -> {
                val x = readInt(map["x"]) ?: return ParseResult.Failure("tap requires numeric 'x'.")
                val y = readInt(map["y"]) ?: return ParseResult.Failure("tap requires numeric 'y'.")
                ParseResult.Success(AgentAction.Tap(x.coerceIn(0, maxW), y.coerceIn(0, maxH), reason))
            }
            "double_tap" -> {
                val x = readInt(map["x"]) ?: return ParseResult.Failure("double_tap requires numeric 'x'.")
                val y = readInt(map["y"]) ?: return ParseResult.Failure("double_tap requires numeric 'y'.")
                ParseResult.Success(AgentAction.DoubleTap(x.coerceIn(0, maxW), y.coerceIn(0, maxH), reason))
            }
            "long_press" -> {
                val x = readInt(map["x"]) ?: return ParseResult.Failure("long_press requires numeric 'x'.")
                val y = readInt(map["y"]) ?: return ParseResult.Failure("long_press requires numeric 'y'.")
                ParseResult.Success(AgentAction.LongPress(x.coerceIn(0, maxW), y.coerceIn(0, maxH), reason))
            }
            "swipe" -> {
                val x1 = readInt(map["x1"]) ?: return ParseResult.Failure("swipe requires numeric 'x1'.")
                val y1 = readInt(map["y1"]) ?: return ParseResult.Failure("swipe requires numeric 'y1'.")
                val x2 = readInt(map["x2"]) ?: return ParseResult.Failure("swipe requires numeric 'x2'.")
                val y2 = readInt(map["y2"]) ?: return ParseResult.Failure("swipe requires numeric 'y2'.")
                ParseResult.Success(
                    AgentAction.Swipe(
                        x1.coerceIn(0, maxW),
                        y1.coerceIn(0, maxH),
                        x2.coerceIn(0, maxW),
                        y2.coerceIn(0, maxH),
                        reason
                    )
                )
            }
            "drag" -> {
                val x1 = readInt(map["x1"]) ?: return ParseResult.Failure("drag requires numeric 'x1'.")
                val y1 = readInt(map["y1"]) ?: return ParseResult.Failure("drag requires numeric 'y1'.")
                val x2 = readInt(map["x2"]) ?: return ParseResult.Failure("drag requires numeric 'x2'.")
                val y2 = readInt(map["y2"]) ?: return ParseResult.Failure("drag requires numeric 'y2'.")
                val holdMs = (readInt(map["hold_ms"]) ?: 350).toLong().coerceIn(80L, 1200L)
                ParseResult.Success(
                    AgentAction.Drag(
                        x1.coerceIn(0, maxW),
                        y1.coerceIn(0, maxH),
                        x2.coerceIn(0, maxW),
                        y2.coerceIn(0, maxH),
                        holdMs,
                        reason
                    )
                )
            }
            "pinch_zoom" -> {
                val x = readInt(map["x"]) ?: (maxW / 2)
                val y = readInt(map["y"]) ?: (maxH / 2)
                val rawDir = (map["direction"] ?: map["mode"])?.toString()?.trim()?.lowercase().orEmpty()
                val zoomIn = when (rawDir) {
                    "in", "zoom_in", "expand", "spread" -> true
                    "out", "zoom_out", "shrink", "pinch" -> false
                    else -> return ParseResult.Failure("pinch_zoom requires direction 'in' or 'out'.")
                }
                val spanPx = (readInt(map["span"]) ?: 360).coerceIn(120, (minOf(maxW, maxH) * 0.85f).toInt().coerceAtLeast(160))
                ParseResult.Success(
                    AgentAction.PinchZoom(
                        x.coerceIn(0, maxW),
                        y.coerceIn(0, maxH),
                        zoomIn,
                        spanPx,
                        reason
                    )
                )
            }
            "draw_path" -> {
                val rawPoints = map["points"] as? List<*>
                    ?: return ParseResult.Failure("draw_path requires 'points' array.")
                val points = rawPoints.mapNotNull { entry ->
                    when (entry) {
                        is Map<*, *> -> {
                            val px = readInt(entry["x"]) ?: return@mapNotNull null
                            val py = readInt(entry["y"]) ?: return@mapNotNull null
                            ScreenPoint(px.coerceIn(0, maxW), py.coerceIn(0, maxH))
                        }
                        is List<*> -> {
                            if (entry.size < 2) return@mapNotNull null
                            val px = readInt(entry[0]) ?: return@mapNotNull null
                            val py = readInt(entry[1]) ?: return@mapNotNull null
                            ScreenPoint(px.coerceIn(0, maxW), py.coerceIn(0, maxH))
                        }
                        else -> null
                    }
                }.take(60)
                if (points.size < 2) {
                    return ParseResult.Failure("draw_path requires at least 2 valid points.")
                }
                val durationMs = (readInt(map["duration_ms"]) ?: 700).toLong().coerceIn(200L, 2500L)
                ParseResult.Success(AgentAction.DrawPath(points, durationMs, reason))
            }
            "type" -> {
                val text = map["text"]?.toString()
                    ?: return ParseResult.Failure("type requires 'text'.")
                ParseResult.Success(AgentAction.TypeText(text, reason))
            }
            "scroll" -> {
                val rawDir = map["direction"]?.toString().orEmpty()
                val dir = ScrollDirection.fromRaw(rawDir)
                    ?: return ParseResult.Failure("scroll requires direction up/down/left/right.")
                ParseResult.Success(AgentAction.Scroll(dir, reason))
            }
            "back" -> ParseResult.Success(AgentAction.Back(reason))
            "home" -> ParseResult.Success(AgentAction.Home(reason))
            "recents" -> ParseResult.Success(AgentAction.Recents(reason))
            "open_app" -> {
                val target = (map["name_or_package"] ?: map["package"] ?: map["name"] ?: map["target"])
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                if (target.isEmpty()) {
                    ParseResult.Failure("open_app requires 'name_or_package'.")
                } else {
                    ParseResult.Success(AgentAction.OpenApp(target, reason))
                }
            }
            "open_url" -> {
                val rawUrl = (map["url"] ?: map["link"] ?: map["target"])?.toString()?.trim().orEmpty()
                if (rawUrl.isEmpty()) {
                    ParseResult.Failure("open_url requires 'url'.")
                } else {
                    val hasScheme = rawUrl.contains("://") || rawUrl.matches(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:.*"))
                    val normalized = when {
                        rawUrl.startsWith("http://", ignoreCase = true) -> rawUrl
                        rawUrl.startsWith("https://", ignoreCase = true) -> rawUrl
                        hasScheme -> return ParseResult.Failure("open_url only allows http/https URLs.")
                        else -> "https://$rawUrl"
                    }
                    ParseResult.Success(AgentAction.OpenUrl(normalized, reason))
                }
            }
            "web_search" -> {
                val query = (map["query"] ?: map["text"] ?: map["q"])?.toString()?.trim().orEmpty()
                if (query.isEmpty()) {
                    ParseResult.Failure("web_search requires 'query'.")
                } else {
                    ParseResult.Success(AgentAction.WebSearch(query, reason))
                }
            }
            "press_enter" -> ParseResult.Success(AgentAction.PressEnter(reason))
            "clipboard_set" -> {
                val text = map["text"]?.toString()
                    ?: return ParseResult.Failure("clipboard_set requires 'text'.")
                ParseResult.Success(AgentAction.SetClipboard(text, reason))
            }
            "copy_selection", "copy" -> ParseResult.Success(AgentAction.CopySelection(reason))
            "paste" -> ParseResult.Success(AgentAction.PasteText(reason))
            "clear_text", "clear" -> ParseResult.Success(AgentAction.ClearText(reason))
            "select_all" -> ParseResult.Success(AgentAction.SelectAll(reason))
            "share_text", "share" -> {
                val text = map["text"]?.toString()?.trim().orEmpty()
                if (text.isEmpty()) {
                    ParseResult.Failure("share_text requires 'text'.")
                } else {
                    ParseResult.Success(AgentAction.ShareText(text, reason))
                }
            }
            "volume" -> {
                val dir = (map["direction"] ?: map["mode"])?.toString()?.trim()?.lowercase().orEmpty()
                if (dir !in setOf("up", "down", "mute")) {
                    ParseResult.Failure("volume requires direction 'up', 'down', or 'mute'.")
                } else {
                    ParseResult.Success(AgentAction.AdjustVolume(dir, reason))
                }
            }
            "open_settings" -> {
                val section = (map["section"] ?: map["page"] ?: map["name"])?.toString()?.trim()?.lowercase()
                    .orEmpty()
                    .ifEmpty { "main" }
                ParseResult.Success(AgentAction.OpenSettings(section, reason))
            }
            "notifications" -> ParseResult.Success(AgentAction.OpenNotifications(reason))
            "quick_settings" -> ParseResult.Success(AgentAction.OpenQuickSettings(reason))
            "take_screenshot" -> ParseResult.Success(AgentAction.TakeScreenshot(reason))
            "wait" -> {
                val ms = (readInt(map["ms"]) ?: 1200).toLong().coerceIn(200L, 5000L)
                ParseResult.Success(AgentAction.Wait(ms, reason))
            }
            "annotate" -> {
                val x = readInt(map["x"]) ?: return ParseResult.Failure("annotate requires numeric 'x'.")
                val y = readInt(map["y"]) ?: return ParseResult.Failure("annotate requires numeric 'y'.")
                val label = map["label"]?.toString()?.trim().orEmpty().ifEmpty { "Look here" }
                val shape = AnnotationShape.fromRaw(map["shape"]?.toString())
                ParseResult.Success(
                    AgentAction.Annotate(
                        x.coerceIn(0, maxW),
                        y.coerceIn(0, maxH),
                        label.take(64),
                        shape,
                        reason
                    )
                )
            }
            "remember" -> {
                val fact = (map["fact"] ?: map["text"] ?: map["memory"])?.toString()?.trim().orEmpty()
                if (fact.isEmpty()) {
                    ParseResult.Failure("remember requires 'fact'.")
                } else {
                    ParseResult.Success(AgentAction.RememberFact(fact.take(240), reason))
                }
            }
            "forget" -> {
                val query = (map["query"] ?: map["fact"] ?: map["text"])?.toString()?.trim().orEmpty()
                if (query.isEmpty()) {
                    ParseResult.Failure("forget requires 'query'.")
                } else {
                    ParseResult.Success(AgentAction.ForgetFact(query.take(120), reason))
                }
            }
            "ask_confirm" -> {
                val confirmReason = reason.ifEmpty {
                    map["message"]?.toString()?.trim().orEmpty()
                }.ifEmpty { "Approve this sensitive action?" }
                ParseResult.Success(AgentAction.AskConfirm(confirmReason))
            }
            "done" -> {
                val summary = map["summary"]?.toString()?.trim().orEmpty()
                    .ifEmpty { reason }
                    .ifEmpty { "Task completed." }
                ParseResult.Success(AgentAction.Done(summary))
            }
            else -> ParseResult.Failure("Unsupported action '$actionName'.")
        }
    }

    fun extractJsonObject(raw: String): String? {
        val trimmed = raw.trim()
        val unfenced = if (trimmed.contains("```")) {
            val fenceStart = trimmed.indexOf("```")
            val bodyStart = trimmed.indexOf('\n', fenceStart).takeIf { it != -1 }?.plus(1)
                ?: (fenceStart + 3)
            val fenceEnd = trimmed.indexOf("```", bodyStart)
            if (fenceEnd != -1) trimmed.substring(bodyStart, fenceEnd).trim() else trimmed
        } else {
            trimmed
        }

        val start = unfenced.indexOf('{')
        if (start == -1) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until unfenced.length) {
            val ch = unfenced[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') {
                    depth++
                } else if (ch == '}') {
                    depth--
                    if (depth == 0) {
                        return unfenced.substring(start, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun readInt(value: Any?): Int? {
        return when (value) {
            is Number -> value.toDouble().toInt()
            is String -> value.trim().toDoubleOrNull()?.toInt()
            else -> null
        }
    }
}
