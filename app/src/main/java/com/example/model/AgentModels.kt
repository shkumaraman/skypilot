package com.example.model

enum class ProviderFormat(
    val label: String,
    val isWebSocket: Boolean = false
) {
    OPENAI_COMPATIBLE("OpenAI-Compatible"),
    GEMINI_NATIVE("Gemini Native"),
    GEMINI_LIVE_WS("Gemini Live (WebSocket)", isWebSocket = true),
    OPENAI_REALTIME_WS("OpenAI Realtime (WebSocket)", isWebSocket = true),
    CUSTOM_WS("Custom WebSocket", isWebSocket = true)
}

enum class PerceptionMode(val label: String) {
    UI_TREE("Fast UI Tree"),
    LIVE_FRAME("Live Frame Stream")
}

enum class AppTab {
    CONSOLE,
    API,
    SETTINGS,
    SETUP
}

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class DrawerDestination {
    SCHEDULES,
    APP_SETTINGS,
    HELP_FEEDBACK
}

enum class VoiceLanguageMode(
    val label: String,
    val languageTag: String
) {
    AUTO("Auto (Device)", ""),
    ENGLISH("English (India)", "en-IN"),
    HINDI("Hindi — हिन्दी", "hi-IN"),
    ASSAMESE("Assamese — অসমীয়া", "as-IN"),
    BENGALI("Bengali — বাংলা", "bn-IN"),
    BODO("Bodo — बर’", "brx-IN"),
    DOGRI("Dogri — डोगरी", "doi-IN"),
    GUJARATI("Gujarati — ગુજરાતી", "gu-IN"),
    KANNADA("Kannada — ಕನ್ನಡ", "kn-IN"),
    KASHMIRI("Kashmiri — कॉशुर", "ks-IN"),
    KONKANI("Konkani — कोंकणी", "kok-IN"),
    MAITHILI("Maithili — मैथिली", "mai-IN"),
    MALAYALAM("Malayalam — മലയാളം", "ml-IN"),
    MANIPURI("Manipuri — ꯃꯩꯇꯩꯂꯣꯟ", "mni-IN"),
    MARATHI("Marathi — मराठी", "mr-IN"),
    NEPALI("Nepali — नेपाली", "ne-IN"),
    ODIA("Odia — ଓଡ଼ିଆ", "or-IN"),
    PUNJABI("Punjabi — ਪੰਜਾਬੀ", "pa-IN"),
    SANSKRIT("Sanskrit — संस्कृतम्", "sa-IN"),
    SANTALI("Santali — ᱥᱟᱱᱛᱟᱲᱤ", "sat-IN"),
    SINDHI("Sindhi — سنڌي", "sd-IN"),
    TAMIL("Tamil — தமிழ்", "ta-IN"),
    TELUGU("Telugu — తెలుగు", "te-IN"),
    URDU("Urdu — اردو", "ur-IN")
}

data class EndpointPreset(
    val id: String,
    val label: String,
    val format: ProviderFormat,
    val baseUrl: String,
    val modelName: String
) {
    companion object {
        val ALL = listOf(
            EndpointPreset(
                id = "openai",
                label = "OpenAI",
                format = ProviderFormat.OPENAI_COMPATIBLE,
                baseUrl = "https://api.openai.com/v1",
                modelName = "gpt-4o"
            ),
            EndpointPreset(
                id = "openrouter",
                label = "OpenRouter",
                format = ProviderFormat.OPENAI_COMPATIBLE,
                baseUrl = "https://openrouter.ai/api/v1",
                modelName = "google/gemini-3.5-flash-lite"
            ),
            EndpointPreset(
                id = "gemini",
                label = "Gemini",
                format = ProviderFormat.GEMINI_NATIVE,
                baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                modelName = "gemini-3.5-flash-lite"
            ),
            EndpointPreset(
                id = "gemini_live_ws",
                label = "Gemini Live (WS)",
                format = ProviderFormat.GEMINI_LIVE_WS,
                baseUrl = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent",
                modelName = "gemini-4-live"
            ),
            EndpointPreset(
                id = "openai_realtime_ws",
                label = "OpenAI Realtime (WS)",
                format = ProviderFormat.OPENAI_REALTIME_WS,
                baseUrl = "wss://api.openai.com/v1/realtime",
                modelName = "gpt-4o-realtime-preview"
            ),
            EndpointPreset(
                id = "nvidia",
                label = "NVIDIA",
                format = ProviderFormat.OPENAI_COMPATIBLE,
                baseUrl = "https://integrate.api.nvidia.com/v1",
                modelName = "qwen/qwen4-35b-a3b"
            ),
            EndpointPreset(
                id = "local",
                label = "Local",
                format = ProviderFormat.OPENAI_COMPATIBLE,
                baseUrl = "http://10.0.2.2:11434/v1",
                modelName = "llama3.2-vision"
            ),
            EndpointPreset(
                id = "custom_ws",
                label = "Custom WebSocket",
                format = ProviderFormat.CUSTOM_WS,
                baseUrl = "ws://10.0.2.2:8080/ws",
                modelName = ""
            )
        )
    }
}

data class UserMemoryProfile(
    val customInstructions: String = "",
    val rememberedFacts: List<String> = emptyList()
) {
    fun hasAnyData(): Boolean {
        return customInstructions.isNotBlank() || rememberedFacts.isNotEmpty()
    }

    fun summaryCount(): Int {
        var count = rememberedFacts.size
        if (customInstructions.isNotBlank()) count += 1
        return count
    }

    companion object {
        const val MAX_FACTS = 80
    }
}

data class AgentConfig(
    val providerFormat: ProviderFormat = ProviderFormat.OPENAI_COMPATIBLE,
    val baseUrl: String = "https://api.openai.com/v1",
    val apiKey: String = "",
    val modelName: String = "gpt-4o",
    val perceptionMode: PerceptionMode = PerceptionMode.UI_TREE,
    val maxSteps: Int = DEFAULT_MAX_STEPS,
    val handsFreeMic: Boolean = true,
    val isVerified: Boolean = false,
    val lastVerifiedSignature: String = "",
    val memoryProfile: UserMemoryProfile = UserMemoryProfile(),
    val spokenRepliesEnabled: Boolean = true,
    val voiceLanguage: VoiceLanguageMode = VoiceLanguageMode.AUTO,
    val fastThinkingEnabled: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val dynamicColorEnabled: Boolean = true,
    val webSearchEnabled: Boolean = true
) {
    fun credentialSignature(): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(apiKey.trim().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
        return "${providerFormat.name}|${baseUrl.trim().trimEnd('/')}|${modelName.trim()}|$digest"
    }

    val isUnlimitedSteps: Boolean get() = maxSteps <= 0

    fun isReadyToRun(): Boolean {
        val modelSatisfied = providerFormat == ProviderFormat.CUSTOM_WS || modelName.isNotBlank()
        return isVerified &&
            baseUrl.isNotBlank() &&
            modelSatisfied &&
            lastVerifiedSignature == credentialSignature()
    }

    companion object {
        const val UNLIMITED_MAX_STEPS = 0
        const val DEFAULT_MAX_STEPS = UNLIMITED_MAX_STEPS
        const val MIN_MAX_STEPS = 5
        const val MAX_MAX_STEPS = 60

        fun normalizeMaxSteps(steps: Int): Int {
            return if (steps <= 0) UNLIMITED_MAX_STEPS else steps.coerceIn(MIN_MAX_STEPS, MAX_MAX_STEPS)
        }
    }
}

data class ScreenNode(
    val index: Int,
    val text: String,
    val contentDescription: String,
    val resourceId: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean,
    val x: Int,
    val y: Int,
    val scrollable: Boolean = false,
    val selected: Boolean = false,
    val checked: Boolean? = null,
    val enabled: Boolean = true,
    val hint: String = "",
    val left: Int = x,
    val top: Int = y,
    val right: Int = x,
    val bottom: Int = y
)

data class ScreenPoint(
    val x: Int,
    val y: Int
)

data class CanvasBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val detectedBy: String = "safe_area"
) {
    val width: Int get() = (right - left).coerceAtLeast(1)
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
}

enum class ScrollDirection(val wireName: String) {
    UP("up"),
    DOWN("down"),
    LEFT("left"),
    RIGHT("right");

    companion object {
        fun fromRaw(raw: String): ScrollDirection? {
            return when (raw.trim().lowercase()) {
                "up" -> UP
                "down" -> DOWN
                "left" -> LEFT
                "right" -> RIGHT
                else -> null
            }
        }
    }
}

enum class AnnotationShape(val wireName: String) {
    CIRCLE("circle"),
    ARROW("arrow"),
    BOX("box"),
    RING("ring"),
    LABEL("label");

    companion object {
        fun fromRaw(raw: String?): AnnotationShape {
            return when (raw?.trim()?.lowercase()) {
                "arrow" -> ARROW
                "box", "rect", "rectangle" -> BOX
                "ring" -> RING
                "label" -> LABEL
                else -> CIRCLE
            }
        }
    }
}

sealed class AgentAction {
    abstract val actionName: String
    abstract val reason: String

    data class Tap(val x: Int, val y: Int, override val reason: String = "") : AgentAction() {
        override val actionName: String = "tap"
    }

    data class DoubleTap(val x: Int, val y: Int, override val reason: String = "") : AgentAction() {
        override val actionName: String = "double_tap"
    }

    data class LongPress(val x: Int, val y: Int, override val reason: String = "") : AgentAction() {
        override val actionName: String = "long_press"
    }

    data class Swipe(
        val x1: Int,
        val y1: Int,
        val x2: Int,
        val y2: Int,
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "swipe"
    }

    data class Drag(
        val x1: Int,
        val y1: Int,
        val x2: Int,
        val y2: Int,
        val holdMs: Long = 350L,
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "drag"
    }

    data class PinchZoom(
        val x: Int,
        val y: Int,
        val zoomIn: Boolean,
        val spanPx: Int = 360,
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "pinch_zoom"
    }

    data class DrawPath(
        val points: List<ScreenPoint>,
        val durationMs: Long = 700L,
        override val reason: String = "",
        val strokes: List<List<ScreenPoint>> = if (points.size >= 2) listOf(points) else emptyList()
    ) : AgentAction() {
        override val actionName: String = "draw_path"
    }

    data class DrawText(
        val text: String,
        val cx: Int? = null,
        val cy: Int? = null,
        val fontSize: Int? = null,
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "draw_text"
    }

    data class TypeText(val text: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "type"
    }

    data class Scroll(val direction: ScrollDirection, override val reason: String = "") : AgentAction() {
        override val actionName: String = "scroll"
    }

    data class Back(override val reason: String = "") : AgentAction() {
        override val actionName: String = "back"
    }

    data class Home(override val reason: String = "") : AgentAction() {
        override val actionName: String = "home"
    }

    data class Recents(override val reason: String = "") : AgentAction() {
        override val actionName: String = "recents"
    }

    data class CloseCurrent(
        val mode: String = "auto",
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "close_current"
    }

    data class TapText(
        val query: String,
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "tap_text"
    }

    data class ScrollFind(
        val query: String,
        val direction: ScrollDirection = ScrollDirection.DOWN,
        val maxScrolls: Int = 5,
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "scroll_find"
    }

    data class OpenApp(val target: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "open_app"
    }

    data class DialNumber(val target: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "dial_number"
    }

    data class CallContact(val target: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "call_contact"
    }

    data class ToggleSpeaker(
        val mode: String = "toggle",
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "toggle_speaker"
    }

    data class SendSms(
        val phone: String,
        val message: String,
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "send_sms"
    }

    data class OpenWhatsApp(
        val target: String,
        val message: String = "",
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "open_whatsapp"
    }

    data class SetAlarm(
        val hour: Int,
        val minute: Int,
        val label: String = "",
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "set_alarm"
    }

    data class SetTimer(
        val seconds: Int,
        val label: String = "",
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "set_timer"
    }

    data class ToggleTorch(
        val mode: String = "toggle",
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "toggle_torch"
    }

    data class MediaControl(
        val command: String,
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "media_control"
    }

    data class OpenCamera(
        val mode: String = "photo",
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "open_camera"
    }

    data class OpenUrl(val url: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "open_url"
    }

    data class WebSearch(val query: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "web_search"
    }

    data class SearchWeb(val query: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "search_web"
    }

    data class ReadUrl(val url: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "read_url"
    }

    data class PressEnter(override val reason: String = "") : AgentAction() {
        override val actionName: String = "press_enter"
    }

    data class SetClipboard(val text: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "clipboard_set"
    }

    data class CopySelection(override val reason: String = "") : AgentAction() {
        override val actionName: String = "copy_selection"
    }

    data class PasteText(override val reason: String = "") : AgentAction() {
        override val actionName: String = "paste"
    }

    data class ClearText(override val reason: String = "") : AgentAction() {
        override val actionName: String = "clear_text"
    }

    data class DeleteChar(val count: Int = 1, override val reason: String = "") : AgentAction() {
        override val actionName: String = "delete_char"
    }

    data class SelectAll(override val reason: String = "") : AgentAction() {
        override val actionName: String = "select_all"
    }

    data class ShareText(val text: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "share_text"
    }

    data class AdjustVolume(val direction: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "volume"
    }

    data class OpenSettings(val section: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "open_settings"
    }

    data class OpenNotifications(override val reason: String = "") : AgentAction() {
        override val actionName: String = "notifications"
    }

    data class ReadNotifications(
        val query: String = "",
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "read_notifications"
    }

    data class ReplyNotification(
        val target: String,
        val message: String,
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "reply_notification"
    }

    data class DismissNotification(
        val target: String = "all",
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "dismiss_notification"
    }

    data class OpenQuickSettings(override val reason: String = "") : AgentAction() {
        override val actionName: String = "quick_settings"
    }

    data class TakeScreenshot(override val reason: String = "") : AgentAction() {
        override val actionName: String = "take_screenshot"
    }

    data class SeeScreen(override val reason: String = "") : AgentAction() {
        override val actionName: String = "see_screen"
    }

    data class LockScreen(override val reason: String = "") : AgentAction() {
        override val actionName: String = "lock_screen"
    }

    data class SetBrightness(
        val level: Int? = null,
        val delta: String = "",
        val auto: Boolean = false,
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "set_brightness"
    }

    data class SetDnd(
        val mode: String = "toggle",
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "set_dnd"
    }

    data class Wait(val ms: Long, override val reason: String = "") : AgentAction() {
        override val actionName: String = "wait"
    }

    data class Annotate(
        val x: Int,
        val y: Int,
        val label: String,
        val shape: AnnotationShape,
        override val reason: String = ""
    ) : AgentAction() {
        override val actionName: String = "annotate"
    }

    data class RememberFact(val fact: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "remember"
    }

    data class ForgetFact(val query: String, override val reason: String = "") : AgentAction() {
        override val actionName: String = "forget"
    }

    data class AskUser(
        val question: String,
        override val reason: String = question
    ) : AgentAction() {
        override val actionName: String = "ask_user"
    }

    data class AskConfirm(override val reason: String) : AgentAction() {
        override val actionName: String = "ask_confirm"
    }

    data class Done(val summary: String) : AgentAction() {
        override val actionName: String = "done"
        override val reason: String = summary
    }

    fun compactSignature(): String {
        return when (this) {
            is Tap -> "tap($x,$y)"
            is DoubleTap -> "double_tap($x,$y)"
            is LongPress -> "long_press($x,$y)"
            is Swipe -> "swipe($x1,$y1->$x2,$y2)"
            is Drag -> "drag($x1,$y1->$x2,$y2)"
            is PinchZoom -> "pinch_zoom($x,$y,${if (zoomIn) "in" else "out"})"
            is DrawPath -> {
                val allStrokes = strokes.ifEmpty { if (points.isNotEmpty()) listOf(points) else emptyList() }
                val totalPts = allStrokes.sumOf { it.size }
                val coordHash = allStrokes.hashCode().toUInt().toString(16).take(6)
                "draw_path(${allStrokes.size}s,${totalPts}p,#$coordHash)"
            }
            is DrawText -> "draw_text(\"${text.take(24)}\"@${cx ?: "c"},${cy ?: "c"})"
            is TypeText -> "type(\"${text.take(24)}\")"
            is Scroll -> "scroll(${direction.wireName})"
            is Back -> "back()"
            is Home -> "home()"
            is Recents -> "recents()"
            is CloseCurrent -> "close_current($mode)"
            is TapText -> "tap_text(\"${query.take(24)}\")"
            is ScrollFind -> "scroll_find(\"${query.take(20)}\",${direction.wireName})"
            is OpenApp -> "open_app($target)"
            is DialNumber -> "dial_number(${target.take(20)})"
            is CallContact -> "call_contact(${target.take(20)})"
            is ToggleSpeaker -> "toggle_speaker($mode)"
            is SendSms -> "send_sms(${phone.take(16)})"
            is OpenWhatsApp -> "open_whatsapp(${target.take(20)})"
            is SetAlarm -> "set_alarm(%02d:%02d)".format(hour, minute)
            is SetTimer -> "set_timer(${seconds}s)"
            is ToggleTorch -> "toggle_torch($mode)"
            is MediaControl -> "media_control($command)"
            is OpenCamera -> "open_camera($mode)"
            is OpenUrl -> "open_url(${url.take(28)})"
            is WebSearch -> "web_search(\"${query.take(24)}\")"
            is SearchWeb -> "search_web(\"${query.take(24)}\")"
            is ReadUrl -> "read_url(${url.take(32)})"
            is PressEnter -> "press_enter()"
            is SetClipboard -> "clipboard_set(\"${text.take(20)}\")"
            is CopySelection -> "copy_selection()"
            is PasteText -> "paste()"
            is ClearText -> "clear_text()"
            is DeleteChar -> "delete_char($count)"
            is SelectAll -> "select_all()"
            is ShareText -> "share_text(\"${text.take(20)}\")"
            is AdjustVolume -> "volume($direction)"
            is OpenSettings -> "open_settings($section)"
            is OpenNotifications -> "notifications()"
            is ReadNotifications -> "read_notifications(\"${query.take(18)}\")"
            is ReplyNotification -> "reply_notification(${target.take(16)})"
            is DismissNotification -> "dismiss_notification(${target.take(16)})"
            is OpenQuickSettings -> "quick_settings()"
            is TakeScreenshot -> "take_screenshot()"
            is SeeScreen -> "see_screen()"
            is LockScreen -> "lock_screen()"
            is SetBrightness -> "set_brightness(${if (auto) "auto" else level?.toString() ?: delta})"
            is SetDnd -> "set_dnd($mode)"
            is Wait -> "wait(${ms}ms)"
            is Annotate -> "annotate($x,$y,${shape.wireName},\"${label.take(20)}\")"
            is RememberFact -> "remember(\"${fact.take(24)}\")"
            is ForgetFact -> "forget(\"${query.take(24)}\")"
            is AskUser -> "ask_user(\"${question.take(24)}\")"
            is AskConfirm -> "ask_confirm(\"${reason.take(24)}\")"
            is Done -> "done(\"${summary.take(24)}\")"
        }
    }
}

enum class StepStatus {
    THINKING,
    EXECUTING,
    OK,
    AWAITING_CONFIRM,
    SKIPPED,
    ERROR
}

data class StepLogEntry(
    val id: Long,
    val stepNumber: Int,
    val timestampMs: Long,
    val badge: String,
    val detail: String,
    val status: StepStatus,
    val latencyMs: Long = 0L,
    val isBargeIn: Boolean = false
)

data class ActionHistoryEntry(
    val stepNumber: Int,
    val signature: String,
    val outcome: String,
    val note: String = ""
)

sealed class OverlayVisual {
    abstract val id: Long
    abstract val createdAtMs: Long
    abstract val durationMs: Long

    data class TapRing(
        override val id: Long,
        val x: Float,
        val y: Float,
        val isLongPress: Boolean = false,
        override val createdAtMs: Long = System.currentTimeMillis(),
        override val durationMs: Long = 750L
    ) : OverlayVisual()

    data class DoubleTapRing(
        override val id: Long,
        val x: Float,
        val y: Float,
        override val createdAtMs: Long = System.currentTimeMillis(),
        override val durationMs: Long = 850L
    ) : OverlayVisual()

    data class PinchRing(
        override val id: Long,
        val x: Float,
        val y: Float,
        val zoomIn: Boolean,
        val spanPx: Float = 260f,
        override val createdAtMs: Long = System.currentTimeMillis(),
        override val durationMs: Long = 900L
    ) : OverlayVisual()

    data class DrawTrail(
        override val id: Long,
        val points: List<ScreenPoint>,
        val strokes: List<List<ScreenPoint>> = if (points.size >= 2) listOf(points) else emptyList(),
        override val createdAtMs: Long = System.currentTimeMillis(),
        override val durationMs: Long = 1600L
    ) : OverlayVisual()

    data class SwipeTrail(
        override val id: Long,
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        override val createdAtMs: Long = System.currentTimeMillis(),
        override val durationMs: Long = 900L
    ) : OverlayVisual()

    data class GuideMarker(
        override val id: Long,
        val x: Float,
        val y: Float,
        val label: String,
        val shape: AnnotationShape,
        override val createdAtMs: Long = System.currentTimeMillis(),
        override val durationMs: Long = 4500L
    ) : OverlayVisual()
}

sealed class AgentPhase {
    data object Idle : AgentPhase()
    data class Thinking(val step: Int) : AgentPhase()
    data class Acting(val step: Int, val label: String) : AgentPhase()
    data object Paused : AgentPhase()
    data class AwaitingConfirm(val reason: String, val step: Int) : AgentPhase()
    data class AwaitingAnswer(val question: String, val step: Int) : AgentPhase()
    data class Completed(val summary: String) : AgentPhase()
    data class Error(val message: String) : AgentPhase()

    val isActive: Boolean
        get() = this is Thinking || this is Acting || this is Paused || this is AwaitingConfirm || this is AwaitingAnswer
}

enum class TaskPlanStatus {
    PENDING,
    ACTIVE,
    DONE
}

data class TaskPlanItem(
    val title: String,
    val status: TaskPlanStatus = TaskPlanStatus.PENDING
)

data class RecentTaskSummary(
    val goal: String,
    val outcomeSummary: String,
    val targetPackage: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

data class PermissionSnapshot(
    val accessibilityEnabled: Boolean = false,
    val overlayEnabled: Boolean = false,
    val micGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val mediaProjectionReady: Boolean = false,
    val contactsGranted: Boolean = false,
    val callPhoneGranted: Boolean = false,
    val notificationListenerEnabled: Boolean = false,
    val writeSettingsGranted: Boolean = false,
    val dndAccessGranted: Boolean = false,
    val exactAlarmGranted: Boolean = true
)
