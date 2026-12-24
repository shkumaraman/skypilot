package com.example.network

import com.example.model.AgentAction
import com.example.model.AnnotationShape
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
