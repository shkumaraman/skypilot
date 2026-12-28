package com.example.network

import com.example.device.CanvasDrawingHelper
import com.example.model.AgentAction
import com.example.model.AnnotationShape
import com.example.model.CanvasBounds
import com.example.model.ScreenPoint
import com.example.model.ScrollDirection
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types

sealed class ParseResult {
    data class Success(
        val action: AgentAction,
        val plan: List<String>? = null,
        val planStep: Int? = null
    ) : ParseResult()
    data class Failure(val error: String) : ParseResult()
}

object ActionJsonParser {

    private val moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    fun parse(
        rawText: String,
        screenWidth: Int,
        screenHeight: Int,
        canvasBounds: CanvasBounds? = null
    ): ParseResult {
        val maxW = screenWidth.coerceAtLeast(1)
        val maxH = screenHeight.coerceAtLeast(1)
        val effectiveBounds = canvasBounds ?: CanvasBounds(
            left = maxOf(48, (maxW * 0.07f).toInt()),
            top = (maxH * 0.16f).toInt(),
            right = (maxW - maxOf(48, (maxW * 0.07f).toInt())).coerceAtLeast(maxOf(49, (maxW * 0.07f).toInt() + 1)),
            bottom = (maxH * 0.82f).toInt().coerceAtLeast((maxH * 0.16f).toInt() + 1)
        )
        val jsonObject = extractJsonObject(rawText)
            ?: run {
                val preview = formatPreview(rawText)
                val msg = if (preview.isEmpty()) {
                    "No JSON object found in model response."
                } else {
                    "No JSON object found (got: \"$preview\")."
                }
                return ParseResult.Failure(msg)
            }
        val map = try {
            mapAdapter.fromJson(jsonObject)
        } catch (e: Exception) {
            val detail = e.message ?: "parse error"
            val preview = formatPreview(jsonObject)
            val msg = if (preview.isEmpty()) {
                "Invalid JSON syntax: $detail"
            } else {
                "Invalid JSON syntax: $detail (got: \"$preview\")."
            }
            return ParseResult.Failure(msg)
        } ?: return ParseResult.Failure("Empty JSON payload.")

        val actionName = (map["action"] ?: map["type"])?.toString()?.trim()?.lowercase()
            ?: return ParseResult.Failure("Missing 'action' field.")
        val reason = map["reason"]?.toString()?.trim().orEmpty()
        val parsedPlan = readPlanItems(map["plan"])
        val parsedPlanStep = readInt(map["plan_step"] ?: map["active_step"] ?: map["current_step"])
            ?.takeIf { it >= 1 }

        val actionResult: ParseResult = when (actionName) {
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
                val holdMs = (readInt(map["hold_ms"]) ?: 350).toLong().coerceIn(0L, 1200L)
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
                val rawCoordSpace = (map["coord_space"] ?: map["axis"])?.toString()?.trim()?.lowercase().orEmpty()
                val isNormalized = (map["normalized"] as? Boolean == true) ||
                    rawCoordSpace in setOf("normalized", "norm", "canvas", "0_1000")
                val limitMaxX = if (isNormalized) 1000 else maxW
                val limitMaxY = if (isNormalized) 1000 else maxH

                fun parsePointList(list: List<*>): List<ScreenPoint> {
                    return list.mapNotNull { entry ->
                        when (entry) {
                            is Map<*, *> -> {
                                val px = readInt(entry["x"]) ?: return@mapNotNull null
                                val py = readInt(entry["y"]) ?: return@mapNotNull null
                                ScreenPoint(px.coerceIn(0, limitMaxX), py.coerceIn(0, limitMaxY))
                            }
                            is List<*> -> {
                                if (entry.size < 2) return@mapNotNull null
                                val px = readInt(entry[0]) ?: return@mapNotNull null
                                val py = readInt(entry[1]) ?: return@mapNotNull null
                                ScreenPoint(px.coerceIn(0, limitMaxX), py.coerceIn(0, limitMaxY))
                            }
                            else -> null
                        }
                    }.take(200)
                }

                val parsedRawStrokes: List<List<ScreenPoint>> = when (val rawStrokes = map["strokes"]) {
                    is List<*> -> rawStrokes.mapNotNull { sub ->
                        val sublist = sub as? List<*> ?: return@mapNotNull null
                        val pts = parsePointList(sublist)
                        if (pts.size >= 2) pts else null
                    }.take(120)
                    else -> {
                        val rawPoints = map["points"] as? List<*>
                            ?: return ParseResult.Failure("draw_path requires 'points' or 'strokes' array.")
                        val pts = parsePointList(rawPoints)
                        if (pts.size >= 2) listOf(pts) else emptyList()
                    }
                }

                val finalStrokes = if (isNormalized) {
                    CanvasDrawingHelper.mapNormalizedStrokesToBounds(parsedRawStrokes, effectiveBounds)
                } else {
                    CanvasDrawingHelper.normalizeStrokeList(parsedRawStrokes)
                }

                if (finalStrokes.isEmpty()) {
                    return ParseResult.Failure("draw_path requires at least 1 stroke with 2+ valid points.")
                }
                val durationMs = (readInt(map["duration_ms"]) ?: 700).toLong().coerceIn(200L, 5000L)
                ParseResult.Success(
                    AgentAction.DrawPath(
                        points = finalStrokes.first(),
                        durationMs = durationMs,
                        reason = reason,
                        strokes = finalStrokes
                    )
                )
            }
            "draw_shape", "sketch_shape" -> {
                ParseResult.Failure(
                    "draw_shape presets are disabled. Draw it yourself using draw_path with coord_space:'normalized' (0..1000) and multi-stroke 'strokes':[[...],[...]]."
                )
            }
            "draw_text", "write_canvas", "write_text", "draw_letters" -> {
                val text = (map["text"] ?: map["content"] ?: map["words"] ?: map["word"])?.toString()?.trim().orEmpty()
                if (text.isEmpty()) {
                    ParseResult.Failure("draw_text requires 'text'.")
                } else {
                    val cx = (readInt(map["cx"]) ?: readInt(map["x"]))?.coerceIn(0, maxW)
                    val cy = (readInt(map["cy"]) ?: readInt(map["y"]))?.coerceIn(0, maxH)
                    val fontSize = (readInt(map["font_size"]) ?: readInt(map["size"]))?.coerceIn(24, (maxH * 0.45f).toInt().coerceAtLeast(60))
                    ParseResult.Success(
                        AgentAction.DrawText(
                            text = text.take(1500),
                            cx = cx,
                            cy = cy,
                            fontSize = fontSize,
                            reason = reason
                        )
                    )
                }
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
            "close_current", "close_app", "close_this", "clear_all_apps" -> {
                val rawMode = (map["mode"] ?: map["scope"])?.toString()?.trim()?.lowercase()
                    .orEmpty()
                    .ifEmpty {
                        when (actionName) {
                            "close_app" -> "app"
                            "clear_all_apps" -> "all"
                            else -> "auto"
                        }
                    }
                val mode = when (rawMode) {
                    "app", "popup", "auto", "all" -> rawMode
                    else -> "auto"
                }
                ParseResult.Success(AgentAction.CloseCurrent(mode, reason))
            }
            "tap_text", "click_text" -> {
                val query = (map["query"] ?: map["text"] ?: map["label"])?.toString()?.trim().orEmpty()
                if (query.isEmpty()) {
                    ParseResult.Failure("tap_text requires 'query'.")
                } else {
                    ParseResult.Success(AgentAction.TapText(query.take(80), reason))
                }
            }
            "scroll_find", "find_scroll" -> {
                val query = (map["query"] ?: map["text"] ?: map["target"])?.toString()?.trim().orEmpty()
                if (query.isEmpty()) {
                    ParseResult.Failure("scroll_find requires 'query'.")
                } else {
                    val rawDir = map["direction"]?.toString()?.trim().orEmpty().ifEmpty { "down" }
                    val dir = ScrollDirection.fromRaw(rawDir)
                        ?: return ParseResult.Failure("scroll_find direction must be up/down/left/right.")
                    val maxScrolls = (readInt(map["max_scrolls"]) ?: 5).coerceIn(1, 10)
                    ParseResult.Success(AgentAction.ScrollFind(query.take(80), dir, maxScrolls, reason))
                }
            }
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
            "dial_number", "dial" -> {
                val target = (map["phone"] ?: map["number"] ?: map["target"] ?: map["contact"])
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                if (target.isEmpty()) {
                    ParseResult.Failure("dial_number requires 'phone' or contact target.")
                } else {
                    ParseResult.Success(AgentAction.DialNumber(target.take(64), reason))
                }
            }
            "call_contact", "call", "call_phone" -> {
                val target = (map["target"] ?: map["contact"] ?: map["name"] ?: map["phone"] ?: map["number"])
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                if (target.isEmpty()) {
                    ParseResult.Failure("call_contact requires contact name or phone number.")
                } else {
                    ParseResult.Success(AgentAction.CallContact(target.take(64), reason))
                }
            }
            "toggle_speaker", "speakerphone", "speaker" -> {
                val rawMode = (map["mode"] ?: map["state"] ?: map["enabled"])?.toString()?.trim()?.lowercase()
                    .orEmpty()
                    .ifEmpty { "toggle" }
                val mode = when (rawMode) {
                    "on", "true", "enable" -> "on"
                    "off", "false", "disable" -> "off"
                    else -> "toggle"
                }
                ParseResult.Success(AgentAction.ToggleSpeaker(mode, reason))
            }
            "send_sms", "sms" -> {
                val phone = (map["phone"] ?: map["number"] ?: map["to"])?.toString()?.trim().orEmpty()
                val msg = (map["message"] ?: map["text"] ?: map["body"])?.toString()?.trim().orEmpty()
                if (phone.isEmpty() && msg.isEmpty()) {
                    ParseResult.Failure("send_sms requires 'phone' or 'message'.")
                } else {
                    ParseResult.Success(AgentAction.SendSms(phone.take(40), msg.take(500), reason))
                }
            }
            "open_whatsapp", "whatsapp" -> {
                val target = (map["phone"] ?: map["target"] ?: map["contact"] ?: map["name"])
                    ?.toString()
                    ?.trim()
                    .orEmpty()
                val msg = (map["message"] ?: map["text"])?.toString()?.trim().orEmpty()
                ParseResult.Success(AgentAction.OpenWhatsApp(target.take(64), msg.take(500), reason))
            }
            "set_alarm", "alarm" -> {
                val hour = readInt(map["hour"]) ?: return ParseResult.Failure("set_alarm requires numeric 'hour' (0-23).")
                val minute = readInt(map["minute"]) ?: 0
                val label = (map["label"] ?: map["message"])?.toString()?.trim().orEmpty()
                ParseResult.Success(
                    AgentAction.SetAlarm(
                        hour = hour.coerceIn(0, 23),
                        minute = minute.coerceIn(0, 59),
                        label = label.take(80),
                        reason = reason
                    )
                )
            }
            "set_timer", "timer" -> {
                val seconds = readInt(map["seconds"])
                    ?: readInt(map["minutes"])?.times(60)
                    ?: return ParseResult.Failure("set_timer requires numeric 'seconds'.")
                if (seconds <= 0) {
                    ParseResult.Failure("set_timer seconds must be > 0.")
                } else {
                    val label = (map["label"] ?: map["message"])?.toString()?.trim().orEmpty()
                    ParseResult.Success(
                        AgentAction.SetTimer(
                            seconds = seconds.coerceIn(1, 86400),
                            label = label.take(80),
                            reason = reason
                        )
                    )
                }
            }
            "toggle_torch", "flashlight", "torch" -> {
                val rawMode = (map["mode"] ?: map["state"] ?: map["enabled"])?.toString()?.trim()?.lowercase()
                    .orEmpty()
                    .ifEmpty { "toggle" }
                val mode = when (rawMode) {
                    "on", "true", "enable" -> "on"
                    "off", "false", "disable" -> "off"
                    else -> "toggle"
                }
                ParseResult.Success(AgentAction.ToggleTorch(mode, reason))
            }
            "media_control", "media" -> {
                val cmd = (map["command"] ?: map["action_type"] ?: map["mode"])?.toString()?.trim()?.lowercase()
                    .orEmpty()
                val normalized = when (cmd) {
                    "play", "pause", "play_pause", "toggle" -> "play_pause"
                    "next", "skip", "forward" -> "next"
                    "previous", "prev", "back" -> "previous"
                    "stop" -> "stop"
                    else -> return ParseResult.Failure("media_control requires play_pause/next/previous/stop.")
                }
                ParseResult.Success(AgentAction.MediaControl(normalized, reason))
            }
            "open_camera", "camera" -> {
                val rawMode = (map["mode"] ?: map["type"])?.toString()?.trim()?.lowercase().orEmpty()
                val mode = when (rawMode) {
                    "video", "record" -> "video"
                    "selfie", "front" -> "selfie"
                    else -> "photo"
                }
                ParseResult.Success(AgentAction.OpenCamera(mode, reason))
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
            "search_web", "web_lookup" -> {
                val query = (map["query"] ?: map["text"] ?: map["q"])?.toString()?.trim().orEmpty()
                if (query.isEmpty()) {
                    ParseResult.Failure("search_web requires 'query'.")
                } else {
                    ParseResult.Success(AgentAction.SearchWeb(query, reason))
                }
            }
            "read_url", "fetch_url" -> {
                val rawUrl = (map["url"] ?: map["link"] ?: map["target"])?.toString()?.trim().orEmpty()
                if (rawUrl.isEmpty()) {
                    ParseResult.Failure("read_url requires 'url'.")
                } else {
                    val hasScheme = rawUrl.contains("://") || rawUrl.matches(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:.*"))
                    val normalized = when {
                        rawUrl.startsWith("http://", ignoreCase = true) -> rawUrl
                        rawUrl.startsWith("https://", ignoreCase = true) -> rawUrl
                        hasScheme -> return ParseResult.Failure("read_url only allows http/https URLs.")
                        else -> "https://$rawUrl"
                    }
                    ParseResult.Success(AgentAction.ReadUrl(normalized, reason))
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
            "delete_char", "backspace" -> {
                val count = (readInt(map["count"]) ?: 1).coerceIn(1, 50)
                ParseResult.Success(AgentAction.DeleteChar(count, reason))
            }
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
                if (dir !in setOf("up", "down", "mute", "unmute")) {
                    ParseResult.Failure("volume requires direction 'up', 'down', 'mute', or 'unmute'.")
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
            "read_notifications", "get_notifications" -> {
                val query = (map["query"] ?: map["app"] ?: map["sender"] ?: map["filter"])?.toString()?.trim().orEmpty()
                ParseResult.Success(AgentAction.ReadNotifications(query.take(64), reason))
            }
            "reply_notification", "quick_reply" -> {
                val target = (map["target"] ?: map["sender"] ?: map["app"] ?: map["key"])?.toString()?.trim().orEmpty()
                val msg = (map["message"] ?: map["text"] ?: map["reply"])?.toString()?.trim().orEmpty()
                if (msg.isEmpty()) {
                    ParseResult.Failure("reply_notification requires 'message'.")
                } else {
                    ParseResult.Success(AgentAction.ReplyNotification(target.take(64), msg.take(400), reason))
                }
            }
            "dismiss_notification", "clear_notifications" -> {
                val target = (map["target"] ?: map["query"] ?: map["sender"] ?: map["app"])?.toString()?.trim().orEmpty()
                    .ifEmpty { "all" }
                ParseResult.Success(AgentAction.DismissNotification(target.take(64), reason))
            }
            "quick_settings" -> ParseResult.Success(AgentAction.OpenQuickSettings(reason))
            "take_screenshot" -> ParseResult.Success(AgentAction.TakeScreenshot(reason))
            "see_screen", "inspect_screen", "look_screen" -> ParseResult.Success(AgentAction.SeeScreen(reason))
            "lock_screen", "lock_phone", "lock" -> ParseResult.Success(AgentAction.LockScreen(reason))
            "set_brightness", "brightness" -> {
                val rawMode = (map["mode"] ?: map["delta"] ?: map["direction"])?.toString()?.trim()?.lowercase().orEmpty()
                val autoFlag = (map["auto"] as? Boolean == true) || rawMode == "auto"
                val level = (readInt(map["level"]) ?: readInt(map["percent"]) ?: readInt(map["value"]))?.coerceIn(0, 100)
                val delta = when (rawMode) {
                    "up", "increase", "higher", "brighter", "max" -> if (rawMode == "max") "max" else "up"
                    "down", "decrease", "lower", "dim", "min" -> if (rawMode == "min") "min" else "down"
                    else -> ""
                }
                if (!autoFlag && level == null && delta.isEmpty()) {
                    ParseResult.Failure("set_brightness requires level (0-100), mode up/down, or auto.")
                } else {
                    ParseResult.Success(AgentAction.SetBrightness(level = level, delta = delta, auto = autoFlag, reason = reason))
                }
            }
            "set_dnd", "dnd", "do_not_disturb" -> {
                val rawMode = (map["mode"] ?: map["state"] ?: map["enabled"])?.toString()?.trim()?.lowercase()
                    .orEmpty()
                    .ifEmpty { "toggle" }
                val mode = when (rawMode) {
                    "on", "true", "enable", "priority" -> "on"
                    "off", "false", "disable", "all" -> "off"
                    "alarms" -> "alarms"
                    "silent", "none" -> "silent"
                    else -> "toggle"
                }
                ParseResult.Success(AgentAction.SetDnd(mode, reason))
            }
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
            "ask_user", "ask_question", "clarify" -> {
                val question = (map["question"] ?: map["message"] ?: map["prompt"] ?: map["text"])
                    ?.toString()?.trim().orEmpty()
                    .ifEmpty { reason }
                if (question.isEmpty()) {
                    ParseResult.Failure("ask_user requires 'question'.")
                } else {
                    ParseResult.Success(
                        AgentAction.AskUser(
                            question = question.take(280),
                            reason = reason.ifEmpty { question.take(120) }
                        )
                    )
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
        return when (actionResult) {
            is ParseResult.Success -> actionResult.copy(plan = parsedPlan, planStep = parsedPlanStep)
            is ParseResult.Failure -> actionResult
        }
    }

    private fun readPlanItems(value: Any?): List<String>? {
        val rawList = value as? List<*> ?: return null
        val cleaned = rawList.mapNotNull { entry ->
            entry?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.take(60)
        }.take(6)
        return cleaned.ifEmpty { null }
    }

    fun extractJsonObject(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.contains("```")) {
            val fenceStart = trimmed.indexOf("```")
            val bodyStart = trimmed.indexOf('\n', fenceStart).takeIf { it != -1 }?.plus(1)
                ?: (fenceStart + 3)
            val fenceEnd = trimmed.indexOf("```", bodyStart)
            if (fenceEnd != -1) {
                val fenced = trimmed.substring(bodyStart, fenceEnd).trim()
                findFirstBalancedJsonObject(fenced)?.let { return it }
            }
        }
        return findFirstBalancedJsonObject(trimmed)
    }

    private fun findFirstBalancedJsonObject(text: String): String? {
        val start = text.indexOf('{')
        if (start == -1) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val ch = text[i]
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
                        return text.substring(start, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun formatPreview(raw: String): String {
        return raw.replace(Regex("\\s+"), " ").trim().take(80)
    }

    private fun readInt(value: Any?): Int? {
        return when (value) {
            is Number -> value.toDouble().takeIf { it.isFinite() }?.toInt()
            is String -> value.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt()
            else -> null
        }
    }
}
