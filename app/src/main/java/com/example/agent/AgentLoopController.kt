package com.example.agent

import com.example.accessibility.SkyPilotAccessibilityService
import com.example.accessibility.UiTreeExtractor
import com.example.capture.ScreenCaptureService
import com.example.device.CanvasDrawingHelper
import com.example.device.ContactsAndCallHelper
import com.example.device.DeviceControlHelper
import com.example.model.ActionHistoryEntry
import com.example.model.AgentAction
import com.example.model.AgentConfig
import com.example.model.AgentPhase
import com.example.model.CanvasBounds
import com.example.model.OverlayVisual
import com.example.model.PerceptionMode
import com.example.model.StepLogEntry
import com.example.model.StepStatus
import com.example.network.ActionJsonParser
import com.example.network.AiResponse
import com.example.network.ByokAiClient
import com.example.network.ParseResult
import com.example.network.PromptBuilder
import com.example.notifications.SkyPilotNotificationListenerService
import com.example.overlay.OverlayManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

class AgentLoopController(
    private val aiClient: ByokAiClient,
    private val overlayManager: OverlayManager,
    private val configProvider: () -> AgentConfig,
    private val onRememberFact: (String) -> Boolean = { false },
    private val onForgetFact: (String) -> Int = { 0 }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val idSeq = AtomicLong(1L)
    private val history = ArrayDeque<ActionHistoryEntry>()

    private var loopJob: Job? = null
    private var inFlightAiDeferred: Deferred<AiResponse>? = null
    private var confirmDeferred: CompletableDeferred<Boolean>? = null
    private var pauseGate: CompletableDeferred<Unit>? = null
    private var waitJob: Job? = null

    @Volatile
    private var currentGoal: String = ""

    @Volatile
    private var pendingBargeIn: String? = null

    @Volatile
    private var resetRepeatTracker = false

    private val _phase = MutableStateFlow<AgentPhase>(AgentPhase.Idle)
    val phase: StateFlow<AgentPhase> = _phase.asStateFlow()

    private val _activeGoal = MutableStateFlow("")
    val activeGoal: StateFlow<String> = _activeGoal.asStateFlow()

    private val _currentStep = MutableStateFlow(0)
    val currentStep: StateFlow<Int> = _currentStep.asStateFlow()

    private val _logs = MutableStateFlow<List<StepLogEntry>>(emptyList())
    val logs: StateFlow<List<StepLogEntry>> = _logs.asStateFlow()

    fun start(goal: String) {
        val trimmed = goal.trim()
        if (trimmed.isEmpty()) return
        val config = configProvider()
        if (!config.isReadyToRun()) {
            setPhase(AgentPhase.Error("Verify your API endpoint in Settings first."), 0, config.maxSteps)
            return
        }
        if (SkyPilotAccessibilityService.instance == null) {
            setPhase(AgentPhase.Error("Enable Accessibility Service in Setup first."), 0, config.maxSteps)
            return
        }

        stopInternal(resetPhase = false, hideOrb = false)
        currentGoal = trimmed
        _activeGoal.value = trimmed
        pendingBargeIn = null
        resetRepeatTracker = true
        history.clear()
        _currentStep.value = 0
        appendLog(0, "GOAL", trimmed, StepStatus.OK)
        overlayManager.show()
        setPhase(AgentPhase.Thinking(1), 1, config.maxSteps)

        loopJob = scope.launch {
            runLoop(config)
        }
    }

    fun runDirectUtility(goal: String, badge: String, runner: () -> String) {
        val trimmed = goal.trim()
        if (trimmed.isEmpty()) return
        stopInternal(resetPhase = false, hideOrb = false)
        currentGoal = trimmed
        _activeGoal.value = trimmed
        pendingBargeIn = null
        resetRepeatTracker = true
        history.clear()
        _currentStep.value = 1
        appendLog(0, "GOAL", trimmed, StepStatus.OK)
        val outcome = runner()
        val failed = outcome.startsWith("Failed")
        appendLog(1, badge, outcome, if (failed) StepStatus.ERROR else StepStatus.OK)
        if (failed) {
            setPhase(AgentPhase.Error(outcome), 1, 1)
        } else {
            val spokenOutcome = outcome.replaceFirstChar { it.uppercaseChar() }
            setPhase(AgentPhase.Completed(spokenOutcome), 1, 1)
        }
    }

    fun submitBargeIn(instruction: String) {
        val trimmed = instruction.trim()
        if (trimmed.isEmpty()) return
        if (!_phase.value.isActive) {
            start(trimmed)
            return
        }
        pendingBargeIn = trimmed
        currentGoal = trimmed
        _activeGoal.value = trimmed
        resetRepeatTracker = true
        appendLog(_currentStep.value, "VOICE", trimmed, StepStatus.OK, isBargeIn = true)
        waitJob?.cancel()
        inFlightAiDeferred?.cancel()
        if (_phase.value is AgentPhase.Paused) {
            resume()
        } else if (_phase.value is AgentPhase.AwaitingConfirm) {
            resolveConfirm(false)
        }
    }

    fun togglePause() {
        when (_phase.value) {
            is AgentPhase.Paused -> resume()
            is AgentPhase.Thinking, is AgentPhase.Acting -> pause()
            else -> Unit
        }
    }

    fun pause() {
        if (_phase.value is AgentPhase.Thinking || _phase.value is AgentPhase.Acting) {
            pauseGate = CompletableDeferred()
            setPhase(AgentPhase.Paused, _currentStep.value, configProvider().maxSteps)
            appendLog(_currentStep.value, "PAUSED", "Paused by user", StepStatus.SKIPPED)
        }
    }

    fun resume() {
        if (_phase.value is AgentPhase.Paused) {
            pauseGate?.complete(Unit)
            pauseGate = null
            val step = _currentStep.value.coerceAtLeast(1)
            setPhase(AgentPhase.Thinking(step), step, configProvider().maxSteps)
            appendLog(step, "RESUME", "Resumed session", StepStatus.OK)
        }
    }

    fun resolveConfirm(approved: Boolean) {
        val deferred = confirmDeferred ?: return
        confirmDeferred = null
        deferred.complete(approved)
    }

    fun stop(hideOrb: Boolean = false) {
        stopInternal(resetPhase = true, hideOrb = hideOrb)
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private fun stopInternal(resetPhase: Boolean, hideOrb: Boolean) {
        inFlightAiDeferred?.cancel()
        inFlightAiDeferred = null
        loopJob?.cancel()
        loopJob = null
        waitJob?.cancel()
        waitJob = null
        confirmDeferred?.complete(false)
        confirmDeferred = null
        pauseGate?.complete(Unit)
        pauseGate = null
        overlayManager.clearAnnotations()
        if (hideOrb) {
            overlayManager.hide()
        }
        if (resetPhase) {
            setPhase(AgentPhase.Idle, _currentStep.value, configProvider().maxSteps)
            appendLog(_currentStep.value, "STOP", "Session stopped", StepStatus.SKIPPED)
        }
    }

    private suspend fun runLoop(initialConfig: AgentConfig) {
        val maxSteps = initialConfig.maxSteps
        var loggedMissingFrame = false
        var previousFingerprint: String? = null
        var lastExecutedAction: AgentAction? = null
        var lastExecutedOutcome = ""
        var consecutiveRepeats = 0
        var recoveryHint: String? = null
        try {
            for (step in 1..maxSteps) {
                waitIfPaused()
                if (resetRepeatTracker) {
                    resetRepeatTracker = false
                    lastExecutedAction = null
                    lastExecutedOutcome = ""
                    consecutiveRepeats = 0
                    recoveryHint = null
                }
                _currentStep.value = step
                val service = SkyPilotAccessibilityService.instance
                if (service == null) {
                    finishWithError("Accessibility Service disconnected.", step, maxSteps)
                    return
                }

                val liveConfig = configProvider()
                setPhase(AgentPhase.Thinking(step), step, maxSteps)

                val (screenW, screenH) = service.getScreenSize()
                val (fgPkg, nodes) = service.captureScreenState()
                val canvasBounds = UiTreeExtractor.inferCanvasBounds(nodes, screenW, screenH)
                val fingerprint = buildScreenFingerprint(fgPkg, nodes)
                val screenChanged = previousFingerprint?.let { it != fingerprint }
                previousFingerprint = fingerprint

                if (screenChanged == false && lastExecutedAction != null && recoveryHint == null) {
                    if (lastExecutedAction is AgentAction.Tap || lastExecutedAction is AgentAction.TapText || lastExecutedAction is AgentAction.Scroll) {
                        val navHint = PromptBuilder.summarizeNavigationAffordances(nodes)
                        recoveryHint = buildString {
                            append("Screen did not change after ${lastExecutedAction.actionName}. ")
                            append("Explore like a human: try Search, scroll_find(down/up), switch tabs/menu, or tap Back before giving up.")
                            if (!navHint.isNullOrBlank()) {
                                append(" Available here -> $navHint")
                            }
                        }
                    }
                }

                val frame = if (liveConfig.perceptionMode == PerceptionMode.LIVE_FRAME) {
                    if (ScreenCaptureService.isCapturing.value) {
                        ScreenCaptureService.latestFrameBase64.value
                    } else {
                        if (!loggedMissingFrame) {
                            loggedMissingFrame = true
                            appendLog(step, "INFO", "Live Frame not enabled; using UI Tree", StepStatus.SKIPPED)
                        }
                        null
                    }
                } else {
                    null
                }

                val bargeInNote = pendingBargeIn
                pendingBargeIn = null

                val installedAppsHint = DeviceControlHelper.buildPromptAppsHint(service, currentGoal)
                val systemPrompt = PromptBuilder.buildSystemPrompt(screenW, screenH)
                val userPrompt = PromptBuilder.buildUserPrompt(
                    goal = currentGoal,
                    latestBargeIn = bargeInNote,
                    stepNumber = step,
                    maxSteps = maxSteps,
                    foregroundPackage = fgPkg,
                    history = history.toList(),
                    nodes = nodes,
                    hasImageFrame = frame != null,
                    screenChanged = screenChanged,
                    memoryProfile = liveConfig.memoryProfile,
                    recoveryHint = recoveryHint,
                    installedAppsHint = installedAppsHint,
                    canvasBounds = canvasBounds
                )
                recoveryHint = null

                val aiDeferred = scope.async {
                    aiClient.requestAction(liveConfig, systemPrompt, userPrompt, frame)
                }
                inFlightAiDeferred = aiDeferred
                val aiResult = try {
                    aiDeferred.await()
                } catch (_: CancellationException) {
                    if (pendingBargeIn != null) {
                        appendLog(step, "REDIRECT", "Interrupted immediately for new voice command", StepStatus.SKIPPED)
                        continue
                    }
                    throw CancellationException()
                } finally {
                    if (inFlightAiDeferred === aiDeferred) {
                        inFlightAiDeferred = null
                    }
                }

                val rawResponse: String
                val latency: Long
                when (aiResult) {
                    is AiResponse.Success -> {
                        rawResponse = aiResult.rawText
                        latency = aiResult.latencyMs
                    }
                    is AiResponse.Failure -> {
                        finishWithError(aiResult.message, step, maxSteps)
                        return
                    }
                }

                waitIfPaused()
                if (pendingBargeIn != null) {
                    appendLog(step, "REDIRECT", "Replanned for new voice command", StepStatus.SKIPPED, latency)
                    continue
                }

                val parsed = ActionJsonParser.parse(rawResponse, screenW, screenH, canvasBounds)
                val action = when (parsed) {
                    is ParseResult.Success -> parsed.action
                    is ParseResult.Failure -> {
                        appendLog(step, "PARSE", parsed.error, StepStatus.ERROR, latency)
                        recordHistory(step, "invalid_json", parsed.error)
                        recoveryHint = "Previous reply failed JSON validation (${parsed.error}). Respond with ONLY one valid JSON action object."
                        interruptibleDelay(220L)
                        continue
                    }
                }

                when (action) {
                    is AgentAction.Done -> {
                        appendLog(step, "DONE", action.summary, StepStatus.OK, latency)
                        overlayManager.clearAnnotations()
                        setPhase(AgentPhase.Completed(action.summary), step, maxSteps)
                        return
                    }
                    is AgentAction.AskConfirm -> {
                        lastExecutedAction = null
                        consecutiveRepeats = 0
                        appendLog(step, "CONFIRM", action.reason, StepStatus.AWAITING_CONFIRM, latency)
                        setPhase(AgentPhase.AwaitingConfirm(action.reason, step), step, maxSteps)
                        val deferred = CompletableDeferred<Boolean>()
                        confirmDeferred = deferred
                        val approved = deferred.await()
                        confirmDeferred = null
                        val outcome = if (approved) "approved by user" else "cancelled by user"
                        appendLog(
                            step,
                            if (approved) "APPROVED" else "CANCELLED",
                            action.reason,
                            if (approved) StepStatus.OK else StepStatus.SKIPPED
                        )
                        recordHistory(step, action.compactSignature(), outcome)
                        setPhase(AgentPhase.Thinking(step), step, maxSteps)
                        interruptibleDelay(350L)
                    }
                    else -> {
                        val prev = lastExecutedAction
                        val prevSucceeded = prev != null && !lastExecutedOutcome.startsWith("Failed")
                        if (prev != null && isEquivalentAction(prev, action)) {
                            if (prevSucceeded && isIdempotentOneShot(action)) {
                                val summary = "Completed: $lastExecutedOutcome"
                                appendLog(step, "DONE", summary, StepStatus.OK, latency)
                                overlayManager.clearAnnotations()
                                setPhase(AgentPhase.Completed(summary), step, maxSteps)
                                return
                            }
                            consecutiveRepeats += 1
                            if (consecutiveRepeats >= 2) {
                                if (prevSucceeded) {
                                    val summary = "Task completed (stopped repeating ${action.actionName})."
                                    appendLog(step, "DONE", summary, StepStatus.OK, latency)
                                    overlayManager.clearAnnotations()
                                    setPhase(AgentPhase.Completed(summary), step, maxSteps)
                                } else {
                                    finishWithError("Stopped repeating ${action.actionName}: $lastExecutedOutcome", step, maxSteps)
                                }
                                return
                            }
                        } else {
                            consecutiveRepeats = 0
                        }

                        setPhase(AgentPhase.Acting(step, action.actionName), step, maxSteps)
                        val outcome = when (action) {
                            is AgentAction.CallContact -> executeCallWithConfirm(service, action, step, maxSteps)
                            is AgentAction.ReplyNotification -> executeReplyWithConfirm(service, action, step, maxSteps)
                            else -> executeAction(service, action, canvasBounds)
                        }
                        lastExecutedAction = action
                        lastExecutedOutcome = outcome
                        val status = if (outcome.startsWith("Failed")) StepStatus.ERROR else StepStatus.OK
                        val detail = action.reason.ifBlank { action.compactSignature() }
                        appendLog(step, action.actionName.uppercase(), "$detail · $outcome", status, latency)
                        recordHistory(step, action.compactSignature(), outcome)
                        if (action is AgentAction.ScrollFind && outcome.startsWith("Failed")) {
                            val navHint = PromptBuilder.summarizeNavigationAffordances(service.extractUiTree())
                            recoveryHint = buildString {
                                append("scroll_find did not find '${action.query}'. ")
                                append("Try a Search bar/icon, switch a visible tab/menu, or press Back and look in another section.")
                                if (!navHint.isNullOrBlank()) {
                                    append(" Visible navigation -> $navHint")
                                }
                            }
                        }
                        interruptibleDelay(settleDelayMs(action))
                    }
                }
            }

            val msg = "Reached safety limit of $maxSteps steps."
            appendLog(maxSteps, "LIMIT", msg, StepStatus.SKIPPED)
            setPhase(AgentPhase.Completed(msg), maxSteps, maxSteps)
        } catch (_: CancellationException) {
        } catch (e: Exception) {
            finishWithError(e.message ?: "Unexpected agent error.", _currentStep.value, maxSteps)
        }
    }

    private fun buildScreenFingerprint(pkg: String, nodes: List<com.example.model.ScreenNode>): String {
        val summary = nodes.take(14).joinToString("|") { "${it.text}:${it.contentDescription}:${it.x},${it.y}" }
        return "$pkg#${nodes.size}#$summary"
    }

    private fun isIdempotentOneShot(action: AgentAction): Boolean {
        return when (action) {
            is AgentAction.OpenApp,
            is AgentAction.CloseCurrent,
            is AgentAction.DialNumber,
            is AgentAction.CallContact,
            is AgentAction.ToggleSpeaker,
            is AgentAction.SendSms,
            is AgentAction.ReplyNotification,
            is AgentAction.DismissNotification,
            is AgentAction.SetAlarm,
            is AgentAction.SetTimer,
            is AgentAction.ToggleTorch,
            is AgentAction.MediaControl,
            is AgentAction.OpenCamera,
            is AgentAction.LockScreen,
            is AgentAction.SetBrightness,
            is AgentAction.SetDnd,
            is AgentAction.OpenUrl,
            is AgentAction.WebSearch,
            is AgentAction.OpenSettings,
            is AgentAction.TakeScreenshot,
            is AgentAction.SetClipboard,
            is AgentAction.ShareText,
            is AgentAction.RememberFact,
            is AgentAction.ForgetFact,
            is AgentAction.DrawPath,
            is AgentAction.DrawShape,
            is AgentAction.DrawText -> true
            else -> false
        }
    }

    private fun isEquivalentAction(a: AgentAction, b: AgentAction): Boolean {
        if (a.compactSignature() == b.compactSignature()) return true
        return when {
            a is AgentAction.Tap && b is AgentAction.Tap ->
                kotlin.math.abs(a.x - b.x) <= 32 && kotlin.math.abs(a.y - b.y) <= 32
            a is AgentAction.DoubleTap && b is AgentAction.DoubleTap ->
                kotlin.math.abs(a.x - b.x) <= 32 && kotlin.math.abs(a.y - b.y) <= 32
            a is AgentAction.LongPress && b is AgentAction.LongPress ->
                kotlin.math.abs(a.x - b.x) <= 32 && kotlin.math.abs(a.y - b.y) <= 32
            a is AgentAction.OpenApp && b is AgentAction.OpenApp ->
                a.target.equals(b.target, ignoreCase = true)
            a is AgentAction.TapText && b is AgentAction.TapText ->
                a.query.equals(b.query, ignoreCase = true)
            a is AgentAction.ScrollFind && b is AgentAction.ScrollFind ->
                a.query.equals(b.query, ignoreCase = true) && a.direction == b.direction
            a is AgentAction.OpenUrl && b is AgentAction.OpenUrl ->
                a.url.equals(b.url, ignoreCase = true)
            a is AgentAction.OpenSettings && b is AgentAction.OpenSettings ->
                a.section.equals(b.section, ignoreCase = true)
            else -> false
        }
    }

    private fun settleDelayMs(action: AgentAction): Long {
        return when (action) {
            is AgentAction.OpenApp,
            is AgentAction.OpenUrl,
            is AgentAction.WebSearch,
            is AgentAction.OpenSettings,
            is AgentAction.DialNumber,
            is AgentAction.CallContact,
            is AgentAction.SendSms,
            is AgentAction.OpenWhatsApp,
            is AgentAction.OpenCamera -> 950L
            is AgentAction.CloseCurrent,
            is AgentAction.ScrollFind,
            is AgentAction.TypeText,
            is AgentAction.ClearText,
            is AgentAction.SelectAll,
            is AgentAction.CopySelection,
            is AgentAction.PasteText,
            is AgentAction.SetClipboard,
            is AgentAction.AdjustVolume,
            is AgentAction.ToggleSpeaker,
            is AgentAction.ReadNotifications,
            is AgentAction.ReplyNotification,
            is AgentAction.DismissNotification,
            is AgentAction.SetAlarm,
            is AgentAction.SetTimer,
            is AgentAction.ToggleTorch,
            is AgentAction.MediaControl,
            is AgentAction.LockScreen,
            is AgentAction.SetBrightness,
            is AgentAction.SetDnd,
            is AgentAction.TakeScreenshot,
            is AgentAction.Annotate,
            is AgentAction.RememberFact,
            is AgentAction.ForgetFact -> 380L
            else -> 600L
        }
    }

    private suspend fun executeCallWithConfirm(
        service: SkyPilotAccessibilityService,
        action: AgentAction.CallContact,
        step: Int,
        maxSteps: Int
    ): String {
        val target = action.target.trim()
        if (target.isEmpty()) return "Failed: empty call target"
        val isRawNumber = ContactsAndCallHelper.looksLikePhoneNumber(target)
        val matches = ContactsAndCallHelper.resolveCallTarget(service, target)
        if (matches.isEmpty()) {
            return if (!ContactsAndCallHelper.hasContactsPermission(service)) {
                "Failed: Grant Contacts permission in Setup to call '$target'"
            } else {
                "Failed: No contact found matching '$target'"
            }
        }
        val exactMatch = matches.firstOrNull { it.displayName.equals(target, ignoreCase = true) }
        if (!isRawNumber && exactMatch == null && matches.size > 1) {
            val preview = matches.take(3).joinToString("; ") { "${it.displayName} (${it.phoneNumber})" }
            return "Multiple contacts matched '$target': $preview"
        }
        val chosen = exactMatch ?: matches.first()
        val display = if (chosen.displayName == chosen.phoneNumber) {
            chosen.phoneNumber
        } else {
            "${chosen.displayName} (${chosen.phoneNumber})"
        }
        val approved = awaitUserConfirmation(step, maxSteps, "Call $display?")
        return if (approved) {
            val callOutcome = ContactsAndCallHelper.placeDirectCall(service, chosen.phoneNumber)
            if (chosen.displayName != chosen.phoneNumber && !callOutcome.startsWith("Failed")) {
                "$callOutcome (${chosen.displayName})"
            } else {
                callOutcome
            }
        } else {
            "Cancelled call to $display"
        }
    }

    private suspend fun executeReplyWithConfirm(
        service: SkyPilotAccessibilityService,
        action: AgentAction.ReplyNotification,
        step: Int,
        maxSteps: Int
    ): String {
        if (!SkyPilotNotificationListenerService.isEnabled(service)) {
            return "Failed: Enable Notification Reader access in Setup first"
        }
        val match = SkyPilotNotificationListenerService.findBestReplyableNotification(action.target)
            ?: return "Failed: No replyable notification found for '${action.target}'"
        val prompt = "Reply to ${match.title} (${match.appLabel}): \"${action.message}\"?"
        val approved = awaitUserConfirmation(step, maxSteps, prompt)
        return if (approved) {
            SkyPilotNotificationListenerService.sendReply(service, match.key, action.message)
        } else {
            "Cancelled reply to ${match.title}"
        }
    }

    private suspend fun awaitUserConfirmation(step: Int, maxSteps: Int, reason: String): Boolean {
        appendLog(step, "CONFIRM", reason, StepStatus.AWAITING_CONFIRM)
        setPhase(AgentPhase.AwaitingConfirm(reason, step), step, maxSteps)
        val deferred = CompletableDeferred<Boolean>()
        confirmDeferred = deferred
        val approved = deferred.await()
        confirmDeferred = null
        appendLog(
            step,
            if (approved) "APPROVED" else "CANCELLED",
            reason,
            if (approved) StepStatus.OK else StepStatus.SKIPPED
        )
        setPhase(AgentPhase.Acting(step, "confirm"), step, maxSteps)
        return approved
    }

    private suspend fun executeAction(
        service: SkyPilotAccessibilityService,
        action: AgentAction,
        canvasBounds: CanvasBounds
    ): String {
        return when (action) {
            is AgentAction.Tap -> {
                overlayManager.showVisual(
                    OverlayVisual.TapRing(
                        id = idSeq.getAndIncrement(),
                        x = action.x.toFloat(),
                        y = action.y.toFloat(),
                        isLongPress = false
                    )
                )
                if (service.tap(action.x, action.y)) "ok" else "Failed tap"
            }
            is AgentAction.DoubleTap -> {
                overlayManager.showVisual(
                    OverlayVisual.DoubleTapRing(
                        id = idSeq.getAndIncrement(),
                        x = action.x.toFloat(),
                        y = action.y.toFloat()
                    )
                )
                if (service.doubleTap(action.x, action.y)) "double tapped" else "Failed double tap"
            }
            is AgentAction.LongPress -> {
                overlayManager.showVisual(
                    OverlayVisual.TapRing(
                        id = idSeq.getAndIncrement(),
                        x = action.x.toFloat(),
                        y = action.y.toFloat(),
                        isLongPress = true
                    )
                )
                if (service.longPress(action.x, action.y)) "ok" else "Failed long press"
            }
            is AgentAction.Swipe -> {
                overlayManager.showVisual(
                    OverlayVisual.SwipeTrail(
                        id = idSeq.getAndIncrement(),
                        x1 = action.x1.toFloat(),
                        y1 = action.y1.toFloat(),
                        x2 = action.x2.toFloat(),
                        y2 = action.y2.toFloat()
                    )
                )
                if (service.swipe(action.x1, action.y1, action.x2, action.y2)) "ok" else "Failed swipe"
            }
            is AgentAction.Drag -> {
                overlayManager.showVisual(
                    OverlayVisual.SwipeTrail(
                        id = idSeq.getAndIncrement(),
                        x1 = action.x1.toFloat(),
                        y1 = action.y1.toFloat(),
                        x2 = action.x2.toFloat(),
                        y2 = action.y2.toFloat()
                    )
                )
                if (service.drag(action.x1, action.y1, action.x2, action.y2, action.holdMs)) "dragged" else "Failed drag"
            }
            is AgentAction.PinchZoom -> {
                overlayManager.showVisual(
                    OverlayVisual.PinchRing(
                        id = idSeq.getAndIncrement(),
                        x = action.x.toFloat(),
                        y = action.y.toFloat(),
                        zoomIn = action.zoomIn,
                        spanPx = action.spanPx.toFloat()
                    )
                )
                if (service.pinchZoom(action.x, action.y, action.zoomIn, action.spanPx)) {
                    if (action.zoomIn) "zoomed in" else "zoomed out"
                } else {
                    "Failed pinch zoom"
                }
            }
            is AgentAction.DrawPath -> {
                val strokes = action.strokes.ifEmpty {
                    if (action.points.size >= 2) listOf(action.points) else emptyList()
                }
                if (strokes.isEmpty()) return "Failed draw path: empty points"
                overlayManager.showVisual(
                    OverlayVisual.DrawTrail(
                        id = idSeq.getAndIncrement(),
                        points = strokes.first(),
                        strokes = strokes,
                        durationMs = (strokes.size * 500L).coerceIn(1400L, 4200L)
                    )
                )
                val singleDuration = if (strokes.size == 1) action.durationMs else 0L
                if (service.drawStrokes(strokes, singleDuration)) {
                    "drew ${strokes.size} stroke(s)"
                } else {
                    "Failed draw path"
                }
            }
            is AgentAction.DrawShape -> {
                val strokes = CanvasDrawingHelper.buildShapeStrokes(
                    rawShape = action.shape,
                    bounds = canvasBounds,
                    cx = action.cx,
                    cy = action.cy,
                    size = action.size
                )
                if (strokes.isEmpty()) return "Failed draw shape: invalid bounds"
                overlayManager.showVisual(
                    OverlayVisual.DrawTrail(
                        id = idSeq.getAndIncrement(),
                        points = strokes.first(),
                        strokes = strokes,
                        durationMs = (strokes.size * 360L).coerceIn(1600L, 4500L)
                    )
                )
                if (service.drawStrokes(strokes)) {
                    "drew ${action.shape} (${strokes.size} stroke(s))"
                } else {
                    "Failed draw ${action.shape}"
                }
            }
            is AgentAction.DrawText -> {
                val strokes = CanvasDrawingHelper.buildTextStrokes(
                    rawText = action.text,
                    bounds = canvasBounds,
                    cx = action.cx,
                    cy = action.cy,
                    fontSize = action.fontSize
                )
                if (strokes.isEmpty()) return "Failed draw text: no drawable characters"
                overlayManager.showVisual(
                    OverlayVisual.DrawTrail(
                        id = idSeq.getAndIncrement(),
                        points = strokes.first(),
                        strokes = strokes,
                        durationMs = (strokes.size * 240L).coerceIn(1800L, 5000L)
                    )
                )
                if (service.drawStrokes(strokes)) {
                    "wrote '${action.text}' (${strokes.size} stroke(s))"
                } else {
                    "Failed draw text"
                }
            }
            is AgentAction.TypeText -> {
                if (service.typeText(action.text)) {
                    "typed"
                } else {
                    val editableNode = service.extractUiTree().firstOrNull { it.editable }
                    if (editableNode != null && service.tap(editableNode.x, editableNode.y)) {
                        interruptibleDelay(240L)
                        if (service.typeText(action.text)) "typed" else "Failed: no editable field"
                    } else {
                        "Failed: no editable field"
                    }
                }
            }
            is AgentAction.Scroll -> {
                if (service.scroll(action.direction)) "scrolled ${action.direction.wireName}" else "Failed scroll"
            }
            is AgentAction.Back -> if (service.pressBack()) "ok" else "Failed back"
            is AgentAction.Home -> if (service.pressHome()) "ok" else "Failed home"
            is AgentAction.Recents -> if (service.pressRecents()) "ok" else "Failed recents"
            is AgentAction.CloseCurrent -> service.closeCurrent(action.mode)
            is AgentAction.TapText -> {
                val (ok, pt) = service.tapText(action.query)
                if (pt != null) {
                    overlayManager.showVisual(
                        OverlayVisual.TapRing(
                            id = idSeq.getAndIncrement(),
                            x = pt.x.toFloat(),
                            y = pt.y.toFloat(),
                            isLongPress = false
                        )
                    )
                }
                if (ok) "tapped '${action.query}'" else "Failed: '${action.query}' not found on screen"
            }
            is AgentAction.ScrollFind -> service.scrollFind(action.query, action.direction, action.maxScrolls)
            is AgentAction.OpenNotifications -> if (service.openNotifications()) "opened notifications" else "Failed notifications"
            is AgentAction.OpenQuickSettings -> if (service.openQuickSettings()) "opened quick settings" else "Failed quick settings"
            is AgentAction.TakeScreenshot -> if (service.takeScreenshotAction()) "screenshot taken" else "Failed screenshot"
            is AgentAction.PressEnter -> if (service.pressEnter()) "entered" else "Failed enter"
            is AgentAction.SetClipboard -> if (service.setClipboard(action.text)) "copied" else "Failed clipboard"
            is AgentAction.CopySelection -> if (service.copySelection()) "copied selection" else "Failed copy"
            is AgentAction.PasteText -> if (service.pasteText()) "pasted" else "Failed paste"
            is AgentAction.ClearText -> if (service.clearText()) "cleared text" else "Failed clear"
            is AgentAction.SelectAll -> if (service.selectAll()) "selected all" else "Failed select all"
            is AgentAction.ShareText -> if (service.shareText(action.text)) "opened share sheet" else "Failed share"
            is AgentAction.AdjustVolume -> if (service.adjustVolume(action.direction)) "volume ${action.direction}" else "Failed volume"
            is AgentAction.OpenUrl -> if (service.openUrl(action.url)) "opened url" else "Failed open url"
            is AgentAction.WebSearch -> if (service.webSearch(action.query)) "searching web" else "Failed web search"
            is AgentAction.OpenSettings -> if (service.openSettings(action.section)) "opened ${action.section} settings" else "Failed settings"
            is AgentAction.Wait -> {
                interruptibleDelay(action.ms)
                "waited ${action.ms}ms"
            }
            is AgentAction.OpenApp -> {
                if (service.openApp(action.target)) "opened ${action.target}" else "Failed: app not found"
            }
            is AgentAction.DialNumber -> service.dialNumber(action.target)
            is AgentAction.ToggleSpeaker -> service.toggleSpeakerphone(action.mode)
            is AgentAction.SendSms -> service.sendSms(action.phone, action.message)
            is AgentAction.OpenWhatsApp -> service.openWhatsApp(action.target, action.message)
            is AgentAction.ReadNotifications -> service.readNotifications(action.query)
            is AgentAction.DismissNotification -> service.dismissNotifications(action.target)
            is AgentAction.SetAlarm -> service.setAlarm(action.hour, action.minute, action.label)
            is AgentAction.SetTimer -> service.setTimer(action.seconds, action.label)
            is AgentAction.ToggleTorch -> service.toggleTorch(action.mode)
            is AgentAction.MediaControl -> service.mediaControl(action.command)
            is AgentAction.OpenCamera -> service.openCamera(action.mode)
            is AgentAction.LockScreen -> service.lockScreen()
            is AgentAction.SetBrightness -> service.setBrightness(action.level, action.delta, action.auto)
            is AgentAction.SetDnd -> service.setDnd(action.mode)
            is AgentAction.Annotate -> {
                overlayManager.showVisual(
                    OverlayVisual.GuideMarker(
                        id = idSeq.getAndIncrement(),
                        x = action.x.toFloat(),
                        y = action.y.toFloat(),
                        label = action.label,
                        shape = action.shape
                    )
                )
                "highlighted"
            }
            is AgentAction.RememberFact -> {
                if (onRememberFact(action.fact)) "saved to memory" else "already in memory"
            }
            is AgentAction.ForgetFact -> {
                val removed = onForgetFact(action.query)
                if (removed > 0) "forgot $removed note(s)" else "no matching memory note"
            }
            is AgentAction.CallContact, is AgentAction.ReplyNotification, is AgentAction.AskConfirm, is AgentAction.Done -> "ok"
        }
    }

    private suspend fun waitIfPaused() {
        val gate = pauseGate ?: return
        gate.await()
    }

    private suspend fun interruptibleDelay(ms: Long) {
        val job = scope.launch { delay(ms) }
        waitJob = job
        try {
            job.join()
        } finally {
            if (waitJob === job) waitJob = null
        }
    }

    private fun recordHistory(step: Int, signature: String, outcome: String) {
        history.addLast(ActionHistoryEntry(step, signature, outcome))
        while (history.size > MAX_HISTORY) {
            history.removeFirst()
        }
    }

    private fun appendLog(
        step: Int,
        badge: String,
        detail: String,
        status: StepStatus,
        latencyMs: Long = 0L,
        isBargeIn: Boolean = false
    ) {
        val entry = StepLogEntry(
            id = idSeq.getAndIncrement(),
            stepNumber = step,
            timestampMs = System.currentTimeMillis(),
            badge = badge,
            detail = detail,
            status = status,
            latencyMs = latencyMs,
            isBargeIn = isBargeIn
        )
        _logs.value = (_logs.value + entry).takeLast(60)
    }

    private fun setPhase(phase: AgentPhase, step: Int, maxSteps: Int) {
        _phase.value = phase
        overlayManager.updatePhase(phase, step, maxSteps)
    }

    private fun finishWithError(message: String, step: Int, maxSteps: Int) {
        appendLog(step, "ERROR", message, StepStatus.ERROR)
        setPhase(AgentPhase.Error(message), step, maxSteps)
    }

    companion object {
        private const val MAX_HISTORY = 14
    }
}
