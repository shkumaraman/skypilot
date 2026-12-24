package com.example.agent

import com.example.accessibility.SkyPilotAccessibilityService
import com.example.capture.ScreenCaptureService
import com.example.model.ActionHistoryEntry
import com.example.model.AgentAction
import com.example.model.AgentConfig
import com.example.model.AgentPhase
import com.example.model.OverlayVisual
import com.example.model.PerceptionMode
import com.example.model.StepLogEntry
import com.example.model.StepStatus
import com.example.network.ActionJsonParser
import com.example.network.AiResponse
import com.example.network.ByokAiClient
import com.example.network.ParseResult
import com.example.network.PromptBuilder
import com.example.overlay.OverlayManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

class AgentLoopController(
    private val aiClient: ByokAiClient,
    private val overlayManager: OverlayManager,
    private val configProvider: () -> AgentConfig
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val idSeq = AtomicLong(1L)
    private val history = ArrayDeque<ActionHistoryEntry>()

    private var loopJob: Job? = null
    private var confirmDeferred: CompletableDeferred<Boolean>? = null
    private var pauseGate: CompletableDeferred<Unit>? = null
    private var waitJob: Job? = null

    @Volatile
    private var currentGoal: String = ""

    @Volatile
    private var pendingBargeIn: String? = null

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
        history.clear()
        _currentStep.value = 0
        appendLog(0, "GOAL", trimmed, StepStatus.OK)
        overlayManager.show()
        setPhase(AgentPhase.Thinking(1), 1, config.maxSteps)

        loopJob = scope.launch {
            runLoop(config)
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
        appendLog(_currentStep.value, "VOICE", trimmed, StepStatus.OK, isBargeIn = true)
        waitJob?.cancel()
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
        try {
            for (step in 1..maxSteps) {
                waitIfPaused()
                _currentStep.value = step
                val service = SkyPilotAccessibilityService.instance
                if (service == null) {
                    finishWithError("Accessibility Service disconnected.", step, maxSteps)
                    return
                }

                val liveConfig = configProvider()
                setPhase(AgentPhase.Thinking(step), step, maxSteps)

                val (screenW, screenH) = service.getScreenSize()
                val nodes = service.extractUiTree()
                val fgPkg = SkyPilotAccessibilityService.foregroundPackage.value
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

                val systemPrompt = PromptBuilder.buildSystemPrompt(screenW, screenH)
                val userPrompt = PromptBuilder.buildUserPrompt(
                    goal = currentGoal,
                    latestBargeIn = bargeInNote,
                    stepNumber = step,
                    maxSteps = maxSteps,
                    foregroundPackage = fgPkg,
                    history = history.toList(),
                    nodes = nodes,
                    hasImageFrame = frame != null
                )

                val aiResult = aiClient.requestAction(liveConfig, systemPrompt, userPrompt, frame)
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

                val parsed = ActionJsonParser.parse(rawResponse, screenW, screenH)
                val action = when (parsed) {
                    is ParseResult.Success -> parsed.action
                    is ParseResult.Failure -> {
                        appendLog(step, "PARSE", parsed.error, StepStatus.ERROR, latency)
                        recordHistory(step, "invalid_json", parsed.error)
                        interruptibleDelay(450L)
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
                        setPhase(AgentPhase.Acting(step, action.actionName), step, maxSteps)
                        val outcome = executeAction(service, action)
                        val status = if (outcome.startsWith("Failed")) StepStatus.ERROR else StepStatus.OK
                        val detail = action.reason.ifBlank { action.compactSignature() }
                        appendLog(step, action.actionName.uppercase(), "$detail · $outcome", status, latency)
                        recordHistory(step, action.compactSignature(), outcome)
                        interruptibleDelay(680L)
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

    private suspend fun executeAction(
        service: SkyPilotAccessibilityService,
        action: AgentAction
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
                overlayManager.showVisual(
                    OverlayVisual.DrawTrail(
                        id = idSeq.getAndIncrement(),
                        points = action.points
                    )
                )
                if (service.drawPath(action.points, action.durationMs)) "drew ${action.points.size} pts" else "Failed draw path"
            }
            is AgentAction.TypeText -> {
                if (service.typeText(action.text)) "typed" else "Failed: no editable field"
            }
            is AgentAction.Scroll -> {
                if (service.scroll(action.direction)) "scrolled ${action.direction.wireName}" else "Failed scroll"
            }
            is AgentAction.Back -> if (service.pressBack()) "ok" else "Failed back"
            is AgentAction.Home -> if (service.pressHome()) "ok" else "Failed home"
            is AgentAction.Recents -> if (service.pressRecents()) "ok" else "Failed recents"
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
            is AgentAction.AskConfirm, is AgentAction.Done -> "ok"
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
        private const val MAX_HISTORY = 8
    }
}
