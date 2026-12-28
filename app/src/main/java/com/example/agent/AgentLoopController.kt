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
import com.example.model.TaskPlanItem
import com.example.model.TaskPlanStatus
import com.example.network.ActionJsonParser
import com.example.network.AiResponse
import com.example.network.ByokAiClient
import com.example.network.ParseResult
import com.example.network.PromptBuilder
import com.example.network.PromptRagEngine
import com.example.network.WebSearchClient
import com.example.notifications.SkyPilotNotificationListenerService
import com.example.overlay.OverlayManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

class AgentLoopController(
    private val aiClient: ByokAiClient,
    private val overlayManager: OverlayManager,
    private val configProvider: () -> AgentConfig,
    private val onRememberFact: (String) -> Boolean = { false },
    private val onForgetFact: (String) -> Int = { 0 },
    private val skillCache: AppSkillCache? = null,
    private val webSearchClient: WebSearchClient = WebSearchClient(),
    private val semanticMemoryIndex: com.example.network.SemanticMemoryIndex? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val idSeq = AtomicLong(1L)
    private val history = ArrayDeque<ActionHistoryEntry>()
    private val recentTasks = ArrayDeque<com.example.model.RecentTaskSummary>()

    private var loopJob: Job? = null
    private var inFlightAiDeferred: Deferred<AiResponse>? = null
    private var confirmDeferred: CompletableDeferred<Boolean>? = null
    private var answerDeferred: CompletableDeferred<String>? = null
    private var pauseGate: CompletableDeferred<Unit>? = null
    private var waitJob: Job? = null

    @Volatile
    private var currentGoal: String = ""

    @Volatile
    private var pendingBargeIn: String? = null

    @Volatile
    private var resetRepeatTracker = false

    @Volatile
    private var unattendedRun = false

    private val _phase = MutableStateFlow<AgentPhase>(AgentPhase.Idle)
    val phase: StateFlow<AgentPhase> = _phase.asStateFlow()

    private val _activeGoal = MutableStateFlow("")
    val activeGoal: StateFlow<String> = _activeGoal.asStateFlow()

    private val _currentStep = MutableStateFlow(0)
    val currentStep: StateFlow<Int> = _currentStep.asStateFlow()

    private val _logs = MutableStateFlow<List<StepLogEntry>>(emptyList())
    val logs: StateFlow<List<StepLogEntry>> = _logs.asStateFlow()

    private val _taskPlan = MutableStateFlow<List<TaskPlanItem>>(emptyList())
    val taskPlan: StateFlow<List<TaskPlanItem>> = _taskPlan.asStateFlow()

    fun start(goal: String, unattended: Boolean = false) {
        val trimmed = goal.trim()
        if (trimmed.isEmpty()) return
        val config = configProvider()
        if (!config.isReadyToRun()) {
            setPhase(AgentPhase.Error("Verify your API endpoint in the API tab first."), 0, config.maxSteps)
            return
        }
        if (SkyPilotAccessibilityService.instance == null) {
            setPhase(AgentPhase.Error("Enable Accessibility Service in Setup first."), 0, config.maxSteps)
            return
        }

        stopInternal(resetPhase = false, hideOrb = false)
        unattendedRun = unattended
        currentGoal = trimmed
        _activeGoal.value = trimmed
        pendingBargeIn = null
        resetRepeatTracker = true
        history.clear()
        _currentStep.value = 0
        _taskPlan.value = emptyList()
        overlayManager.updateTaskPlan(emptyList())
        appendLog(0, if (unattended) "SCHEDULE" else "GOAL", trimmed, StepStatus.OK)
        overlayManager.show()
        setPhase(AgentPhase.Thinking(1), 1, config.maxSteps)

        loopJob = scope.launch {
            runLoop(config)
        }
    }

    suspend fun runGoalAndAwait(goal: String, unattended: Boolean = true): AgentPhase {
        start(goal, unattended = unattended)
        val initial = _phase.value
        if (initial is AgentPhase.Error || initial is AgentPhase.Completed || initial is AgentPhase.Idle) {
            return initial
        }
        val activeJob = loopJob
        val result = _phase.first { phase ->
            phase is AgentPhase.Completed || phase is AgentPhase.Error || phase is AgentPhase.Idle
        }
        activeJob?.join()
        return result
    }

    fun submitBargeIn(instruction: String) {
        val trimmed = instruction.trim()
        if (trimmed.isEmpty()) return
        if (!_phase.value.isActive) {
            start(trimmed)
            return
        }
        if (_phase.value is AgentPhase.AwaitingAnswer) {
            resolveAnswer(trimmed)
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
            waitJob?.cancel()
            inFlightAiDeferred?.cancel()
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

    fun resolveAnswer(answer: String) {
        val deferred = answerDeferred ?: return
        answerDeferred = null
        deferred.complete(answer.trim())
    }

    fun stop(hideOrb: Boolean = false, reason: String = "Session stopped") {
        stopInternal(resetPhase = true, hideOrb = hideOrb, reason = reason)
    }

    fun recordLocalCompletion(goal: String, badge: String, detail: String, summary: String) {
        _activeGoal.value = goal
        _currentStep.value = 1
        appendLog(0, "GOAL", goal, StepStatus.OK)
        appendLog(1, badge, "$detail (0 tokens)", StepStatus.OK, latencyMs = 0L)
        setPhase(AgentPhase.Completed(summary), 1, 1)
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun reportError(message: String) {
        finishWithError(message, _currentStep.value, configProvider().maxSteps)
    }

    private fun stopInternal(
        resetPhase: Boolean,
        hideOrb: Boolean,
        reason: String = "Session stopped"
    ) {
        inFlightAiDeferred?.cancel()
        inFlightAiDeferred = null
        loopJob?.cancel()
        loopJob = null
        waitJob?.cancel()
        waitJob = null
        confirmDeferred?.complete(false)
        confirmDeferred = null
        answerDeferred?.complete("")
        answerDeferred = null
        pauseGate?.complete(Unit)
        pauseGate = null
        overlayManager.clearAnnotations()
        if (hideOrb) {
            overlayManager.hide()
        }
        if (resetPhase) {
            unattendedRun = false
            clearActivePlanSpinner()
            val wasActive = _phase.value.isActive
            setPhase(AgentPhase.Idle, _currentStep.value, configProvider().maxSteps)
            if (wasActive) {
                appendLog(_currentStep.value, "STOP", reason, StepStatus.SKIPPED)
            }
        }
    }

    private suspend fun runLoop(initialConfig: AgentConfig) {
        val maxSteps = initialConfig.maxSteps
        val isUnlimited = maxSteps <= 0
        var loggedMissingFrame = false
        var previousFingerprint: String? = null
        var previousFrameFingerprint: String? = null
        var previousPackage: String? = null
        var previousNodes: List<com.example.model.ScreenNode> = emptyList()
        var lastExecutedAction: AgentAction? = null
        var lastExecutedOutcome = ""
        var lastStepExecutedAction = false
        var consecutiveRepeats = 0
        var consecutiveNoProgress = 0
        var consecutiveParseFailures = 0
        var recoveryHint: String? = null
        var latestUserAnswer: String? = null
        val taskInstructions = mutableListOf<String>()
        var requestedVisualNextStep = false
        var startStep = 1
        var usedAskOrBargeIn = false
        var unattendedAskCount = 0
        var semanticFactScores: Map<String, Double> = emptyMap()
        var semanticTaskScores: Map<String, Double> = emptyMap()
        var semanticTargetQuery = currentGoal
        var semanticComputedForQuery: String? = null
        val executedActions = mutableListOf<AgentAction>()
        val approvedRiskyLabels = mutableSetOf<String>()
        val autoBackedTransitions = mutableSetOf<String>()
        ScreenCaptureService.setAgentActive(true)
        try {
            val initService = SkyPilotAccessibilityService.instance
            val initialPkg = initService?.captureScreenState()?.first.orEmpty()
            val cachedSkill = if (pendingBargeIn == null) {
                skillCache?.findExactReplayableSkill(currentGoal, initialPkg)
            } else {
                null
            }
            if (cachedSkill != null) {
                if (initService != null) {
                    val (w0, h0) = initService.getScreenSize()
                    var allCachedOk = true
                    for ((idx, stepJson) in cachedSkill.replayJsonSteps.withIndex()) {
                        waitIfPaused()
                        if (pendingBargeIn != null) {
                            usedAskOrBargeIn = true
                            allCachedOk = false
                            break
                        }
                        val cachedStepNum = idx + 1
                        if (!isUnlimited && cachedStepNum > maxSteps) {
                            allCachedOk = false
                            break
                        }
                        _currentStep.value = cachedStepNum
                        val parsedCached = ActionJsonParser.parse(stepJson, w0, h0)
                        val cachedAction = (parsedCached as? ParseResult.Success)?.action
                        if (cachedAction == null) {
                            allCachedOk = false
                            break
                        }
                        setPhase(AgentPhase.Acting(cachedStepNum, cachedAction.actionName), cachedStepNum, maxSteps)
                        val (_, preNodes) = initService.captureScreenState()
                        val preBounds = UiTreeExtractor.inferCanvasBounds(preNodes, w0, h0)
                        val cachedOutcome = executeAction(initService, cachedAction, preBounds)
                        lastExecutedAction = cachedAction
                        lastExecutedOutcome = cachedOutcome
                        recordHistory(cachedStepNum, cachedAction.compactSignature(), cachedOutcome, "cached")
                        val failed = cachedOutcome.startsWith("Failed")
                        appendLog(
                            cachedStepNum,
                            "CACHE",
                            "${cachedAction.compactSignature()} · $cachedOutcome (0 tokens)",
                            if (failed) StepStatus.ERROR else StepStatus.OK,
                            latencyMs = 0L
                        )
                        if (failed) {
                            recoveryHint = "Cached step '${cachedAction.compactSignature()}' failed ($cachedOutcome); adapt from current screen."
                            startStep = if (isUnlimited) cachedStepNum + 1 else (cachedStepNum + 1).coerceAtMost(maxSteps)
                            allCachedOk = false
                            break
                        }
                        interruptibleDelay(settleDelayMs(cachedAction))
                    }
                    if (allCachedOk && pendingBargeIn == null) {
                        val doneSummary = cachedSkill.doneSummary.ifBlank { "Done" }
                        recordRecentTask(currentGoal, doneSummary, initialPkg)
                        appendLog(cachedSkill.replayJsonSteps.size, "DONE", "$doneSummary (0 tokens)", StepStatus.OK, latencyMs = 0L)
                        overlayManager.clearAnnotations()
                        setPhase(AgentPhase.Completed(doneSummary), cachedSkill.replayJsonSteps.size, maxSteps)
                        return
                    }
                }
            }

            var step = startStep - 1
            while (isUnlimited || step < maxSteps) {
                step += 1
                waitIfPaused()
                if (resetRepeatTracker) {
                    resetRepeatTracker = false
                    lastExecutedAction = null
                    lastExecutedOutcome = ""
                    lastStepExecutedAction = false
                    consecutiveRepeats = 0
                    consecutiveNoProgress = 0
                    consecutiveParseFailures = 0
                    recoveryHint = null
                    requestedVisualNextStep = false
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
                val keyboardBounds = service.getKeyboardBounds()
                val canvasBounds = UiTreeExtractor.inferCanvasBounds(nodes, screenW, screenH)
                val fingerprint = buildScreenFingerprint(fgPkg, nodes)
                val uiChanged = previousFingerprint?.let { it != fingerprint }
                previousFingerprint = fingerprint
                var screenChanged = uiChanged

                val hasRealCanvas = canvasBounds.detectedBy == "canvas_view" ||
                    PromptRagEngine.needsDrawing(currentGoal, fgPkg)
                val effectiveCanvasBounds = if (hasRealCanvas) canvasBounds else null

                val isEditingTask = PromptRagEngine.needsEditing(currentGoal, fgPkg)
                ScreenCaptureService.setHighResMode(isEditingTask)

                val needVision = isEditingTask || PromptBuilder.shouldAttachScreenshot(
                    goal = currentGoal,
                    foregroundPackage = fgPkg,
                    nodes = nodes,
                    canvasBounds = effectiveCanvasBounds,
                    screenChanged = uiChanged,
                    lastActionName = lastExecutedAction?.actionName,
                    requestedVisual = requestedVisualNextStep,
                    ownPackageName = service.packageName
                )
                requestedVisualNextStep = false

                val isCasting = ScreenCaptureService.isCapturing.value
                val captureSource = PromptBuilder.resolveVisionCaptureSource(
                    perceptionMode = liveConfig.perceptionMode,
                    isScreenCasting = isCasting,
                    needVision = needVision
                )
                if (!isCasting && liveConfig.perceptionMode == PerceptionMode.LIVE_FRAME && !loggedMissingFrame) {
                    loggedMissingFrame = true
                    appendLog(step, "INFO", "Screen Cast is off; using UI Tree + on-demand vision", StepStatus.SKIPPED)
                }

                val rawFrame = if (captureSource == PromptBuilder.VisionCaptureSource.NONE) {
                    null
                } else {
                    if (captureSource == PromptBuilder.VisionCaptureSource.ON_DEMAND_ACCESSIBILITY) {
                        service.awaitOnDemandScreenshotThrottle()
                    }
                    val isCastCapture = captureSource == PromptBuilder.VisionCaptureSource.SCREEN_CAST_LIVE ||
                        captureSource == PromptBuilder.VisionCaptureSource.ON_DEMAND_CAST
                    overlayManager.withOverlayHiddenForCapture(
                        settleAfterFrameMs = if (isCastCapture) 16L else 45L
                    ) {
                        when (captureSource) {
                            PromptBuilder.VisionCaptureSource.SCREEN_CAST_LIVE,
                            PromptBuilder.VisionCaptureSource.ON_DEMAND_CAST -> {
                                val baseline = ScreenCaptureService.armFreshFrame()
                                ScreenCaptureService.awaitFrameAfter(baseline, maxWaitMs = 450L)
                            }
                            PromptBuilder.VisionCaptureSource.ON_DEMAND_ACCESSIBILITY ->
                                service.captureOnDemandScreenshotBase64(highRes = isEditingTask)
                            PromptBuilder.VisionCaptureSource.NONE -> null
                        }
                    }
                }

                val frameFingerprint = buildFrameFingerprint(rawFrame)
                val frameChanged = if (frameFingerprint != null && previousFrameFingerprint != null) {
                    frameFingerprint != previousFrameFingerprint
                } else {
                    false
                }
                if (frameFingerprint != null) {
                    previousFrameFingerprint = frameFingerprint
                }
                val frame = if (isEditingTask && rawFrame != null) {
                    com.example.vision.EditingFrameEnhancer.annotateWithCoordinateGrid(rawFrame, screenW, screenH)
                } else {
                    rawFrame
                }
                if (frameChanged) {
                    screenChanged = true
                }

                if (screenChanged == true) {
                    consecutiveNoProgress = 0
                } else if (
                    screenChanged == false &&
                    lastStepExecutedAction &&
                    lastExecutedAction != null &&
                    isScreenChangingAction(lastExecutedAction)
                ) {
                    consecutiveNoProgress += 1
                    if (consecutiveNoProgress >= 6) {
                        finishWithError(
                            "Stopped: screen did not change for $consecutiveNoProgress steps in a row. Check the screen or guide me.",
                            step,
                            maxSteps
                        )
                        return
                    }
                    if (recoveryHint == null) {
                        recoveryHint = if (consecutiveNoProgress >= 3) {
                            "Screen unchanged for $consecutiveNoProgress steps after ${lastExecutedAction.actionName}. Try see_screen, scrolling, Back, another control, ask_user, or done if finished."
                        } else {
                            "Screen did not change after ${lastExecutedAction.actionName}. Check the UI tree/image (or call see_screen) for other controls, search, tabs, scroll directions, or Back."
                        }
                    }
                } else if (screenChanged == false && lastStepExecutedAction && lastExecutedAction != null && recoveryHint == null) {
                    if (isEditingTask && (lastExecutedAction is AgentAction.Drag || lastExecutedAction is AgentAction.Swipe)) {
                        recoveryHint = "Editing gesture did not visibly move the handle/timeline. Read the exact pixel grid on the screenshot, start right on the handle center, and drag with hold_ms:0."
                    } else if (lastExecutedAction is AgentAction.Tap || lastExecutedAction is AgentAction.TapText || lastExecutedAction is AgentAction.Scroll) {
                        recoveryHint = "Screen did not change after ${lastExecutedAction.actionName}. Check the UI tree/image (or call see_screen) for other controls, search, tabs, scroll directions, or Back."
                    }
                }
                lastStepExecutedAction = false

                val bargeInNote = pendingBargeIn
                pendingBargeIn = null
                if (bargeInNote != null) {
                    usedAskOrBargeIn = true
                    recordTaskInstruction(taskInstructions, bargeInNote)
                }
                val userAnswerNote = latestUserAnswer
                latestUserAnswer = null

                val shouldIncludeAppsHint = step == 1 ||
                    fgPkg == service.packageName ||
                    fgPkg.contains("launcher", ignoreCase = true) ||
                    recoveryHint != null
                val installedAppsHint = if (shouldIncludeAppsHint) {
                    DeviceControlHelper.buildPromptAppsHint(service, currentGoal)
                } else {
                    ""
                }
                val cachedFlowHint = if (step == 1 || recoveryHint != null) {
                    skillCache?.findSimilarFlowHint(currentGoal, fgPkg)
                } else {
                    null
                }
                val systemPrompt = PromptBuilder.buildSmartSystemPrompt(
                    screenWidth = screenW,
                    screenHeight = screenH,
                    goal = currentGoal,
                    foregroundPackage = fgPkg,
                    nodes = nodes,
                    hasCanvas = hasRealCanvas,
                    stepNumber = step,
                    recoveryHint = recoveryHint,
                    ownPackageName = service.packageName
                )
                val activeRecentTasks = if (unattendedRun) {
                    emptyList()
                } else {
                    synchronized(recentTasks) { recentTasks.toList() }
                }
                if (!bargeInNote.isNullOrBlank()) {
                    semanticTargetQuery = "$currentGoal | $bargeInNote".take(500)
                } else if (!userAnswerNote.isNullOrBlank()) {
                    semanticTargetQuery = "$currentGoal | $userAnswerNote".take(500)
                }
                if (semanticMemoryIndex != null && semanticComputedForQuery != semanticTargetQuery) {
                    val fetchedFacts = if (liveConfig.memoryProfile.rememberedFacts.isNotEmpty()) {
                        semanticMemoryIndex.retrieveFactScores(
                            config = liveConfig,
                            query = semanticTargetQuery,
                            facts = liveConfig.memoryProfile.rememberedFacts
                        )
                    } else {
                        emptyMap()
                    }
                    val fetchedTasks = if (activeRecentTasks.isNotEmpty()) {
                        semanticMemoryIndex.retrieveRecentTaskScores(
                            config = liveConfig,
                            query = semanticTargetQuery,
                            tasks = activeRecentTasks
                        )
                    } else {
                        emptyMap()
                    }
                    semanticFactScores = fetchedFacts
                    semanticTaskScores = fetchedTasks
                    semanticComputedForQuery = semanticTargetQuery
                }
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
                    canvasBounds = effectiveCanvasBounds,
                    latestUserAnswer = userAnswerNote,
                    previousPackage = previousPackage,
                    previousNodes = previousNodes,
                    cachedFlowHint = cachedFlowHint,
                    enableRagMemory = true,
                    enableUiDelta = false,
                    taskInstructions = taskInstructions.toList(),
                    taskPlan = _taskPlan.value,
                    keyboardTopPx = keyboardBounds?.top,
                    recentTasks = activeRecentTasks,
                    semanticFactScores = semanticFactScores,
                    semanticTaskScores = semanticTaskScores,
                    editingGridAttached = isEditingTask && frame != null
                )
                previousPackage = fgPkg
                previousNodes = nodes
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
                    if (_phase.value is AgentPhase.Paused || pauseGate != null) {
                        waitIfPaused()
                        continue
                    }
                    throw CancellationException()
                } finally {
                    if (inFlightAiDeferred === aiDeferred) {
                        inFlightAiDeferred = null
                    }
                }

                waitIfPaused()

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

                if (pendingBargeIn != null) {
                    appendLog(step, "REDIRECT", "Replanned for new voice command", StepStatus.SKIPPED, latency)
                    continue
                }

                val parsed = ActionJsonParser.parse(rawResponse, screenW, screenH, canvasBounds)
                val action = when (parsed) {
                    is ParseResult.Success -> {
                        consecutiveParseFailures = 0
                        applyPlanUpdate(parsed.plan, parsed.planStep)
                        parsed.action
                    }
                    is ParseResult.Failure -> {
                        consecutiveParseFailures += 1
                        appendLog(step, "PARSE", parsed.error, StepStatus.ERROR, latency)
                        recordHistory(step, "invalid_json", parsed.error)
                        if (consecutiveParseFailures >= MAX_CONSECUTIVE_PARSE_FAILURES) {
                            finishWithError(
                                "Stopped: model returned invalid JSON $consecutiveParseFailures times in a row (${parsed.error}). Try another model or endpoint.",
                                step,
                                maxSteps
                            )
                            return
                        }
                        recoveryHint = "Previous reply failed JSON validation (${parsed.error}). Respond with ONLY one valid JSON action object."
                        interruptibleDelay(220L)
                        continue
                    }
                }

                when (action) {
                    is AgentAction.Done -> {
                        if (!usedAskOrBargeIn && executedActions.isNotEmpty() &&
                            !lastExecutedOutcome.startsWith("Failed") &&
                            !isBlockedOrCancelledOutcome(lastExecutedOutcome)
                        ) {
                            skillCache?.recordSuccessfulFlow(
                                goal = currentGoal,
                                targetPackage = fgPkg,
                                executedActions = executedActions.toList(),
                                doneSummary = action.summary
                            )
                        }
                        recordRecentTask(currentGoal, action.summary, fgPkg)
                        completeTaskPlan()
                        appendLog(step, "DONE", action.summary, StepStatus.OK, latency)
                        overlayManager.clearAnnotations()
                        setPhase(AgentPhase.Completed(action.summary), step, maxSteps)
                        return
                    }
                    is AgentAction.AskUser -> {
                        if (unattendedRun) {
                            unattendedAskCount += 1
                            if (unattendedAskCount >= 3) {
                                finishWithError(
                                    "Unattended task needed input: ${action.question}",
                                    step,
                                    maxSteps
                                )
                                return
                            }
                            appendLog(step, "AUTO", "No user present for question: ${action.question}", StepStatus.SKIPPED, latency)
                            recordHistory(step, action.compactSignature(), "unattended: user unavailable", action.question)
                            recoveryHint = "Unattended scheduled run: no user is present to answer '${action.question}'. Make the best safe choice to complete the task, or call done explaining what could not be determined."
                            setPhase(AgentPhase.Thinking(step), step, maxSteps)
                            interruptibleDelay(180L)
                            continue
                        }
                        usedAskOrBargeIn = true
                        lastExecutedAction = null
                        consecutiveRepeats = 0
                        consecutiveNoProgress = 0
                        appendLog(step, "QUESTION", action.question, StepStatus.AWAITING_CONFIRM, latency)
                        setPhase(AgentPhase.AwaitingAnswer(action.question, step), step, maxSteps)
                        val deferred = CompletableDeferred<String>()
                        answerDeferred = deferred
                        val answer = deferred.await().trim()
                        answerDeferred = null
                        if (answer.isEmpty()) {
                            appendLog(step, "CANCELLED", "Question cancelled", StepStatus.SKIPPED)
                            setPhase(AgentPhase.Idle, step, maxSteps)
                            return
                        }
                        appendLog(step, "ANSWER", answer, StepStatus.OK)
                        recordHistory(step, action.compactSignature(), "user answered: $answer", action.question)
                        latestUserAnswer = answer
                        val persistedAnswer = if (answer.length <= 18 && action.question.isNotBlank()) {
                            "${action.question.trim().take(55)} => $answer"
                        } else {
                            answer
                        }
                        recordTaskInstruction(taskInstructions, persistedAnswer)
                        setPhase(AgentPhase.Thinking(step), step, maxSteps)
                        interruptibleDelay(250L)
                    }
                    is AgentAction.AskConfirm -> {
                        if (unattendedRun) {
                            appendLog(step, "AUTO", "${action.reason} (scheduled)", StepStatus.OK, latency)
                            recordHistory(step, action.compactSignature(), "auto-approved for unattended schedule", action.reason)
                            setPhase(AgentPhase.Thinking(step), step, maxSteps)
                            interruptibleDelay(180L)
                            continue
                        }
                        usedAskOrBargeIn = true
                        lastExecutedAction = null
                        consecutiveRepeats = 0
                        consecutiveNoProgress = 0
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
                        recordHistory(step, action.compactSignature(), outcome, action.reason)
                        setPhase(AgentPhase.Thinking(step), step, maxSteps)
                        interruptibleDelay(350L)
                    }
                    else -> {
                        val prev = lastExecutedAction
                        val prevFailed = prev != null && lastExecutedOutcome.startsWith("Failed")
                        if (prev != null && isEquivalentAction(prev, action)) {
                            consecutiveRepeats += 1
                            if (consecutiveRepeats >= 4 && (prevFailed || screenChanged == false)) {
                                finishWithError(
                                    "Stopped: stuck repeating ${action.actionName}. Check the screen or rephrase your command.",
                                    step,
                                    maxSteps
                                )
                                return
                            }
                        } else {
                            consecutiveRepeats = 0
                        }

                        setPhase(AgentPhase.Acting(step, action.actionName), step, maxSteps)
                        val guardBlockReason = checkTapSafetyGuard(
                            service = service,
                            action = action,
                            plannedPkg = fgPkg,
                            plannedNodes = nodes,
                            step = step,
                            maxSteps = maxSteps,
                            approvedRiskyLabels = approvedRiskyLabels
                        )
                        val outcome = if (guardBlockReason != null) {
                            guardBlockReason
                        } else {
                            when (action) {
                                is AgentAction.CallContact -> executeCallWithConfirm(service, action, step, maxSteps)
                                is AgentAction.ReplyNotification -> executeReplyWithConfirm(service, action, step, maxSteps)
                                else -> executeAction(service, action, canvasBounds)
                            }
                        }
                        lastExecutedAction = action
                        lastExecutedOutcome = outcome
                        lastStepExecutedAction = guardBlockReason == null
                        val isError = outcome.startsWith("Failed")
                        val isBlockedOrCancelled = isBlockedOrCancelledOutcome(outcome)
                        if (!isError && !isBlockedOrCancelled) {
                            executedActions.add(action)
                        }
                        val needsPostEditCheck = isEditingTask && !isError && !isBlockedOrCancelled &&
                            (action is AgentAction.Drag || action is AgentAction.Swipe || action is AgentAction.PinchZoom)
                        if (action is AgentAction.SeeScreen || action is AgentAction.TakeScreenshot || needsPostEditCheck) {
                            requestedVisualNextStep = true
                            ScreenCaptureService.requestFreshFrame()
                        }
                        val status = when {
                            isError -> StepStatus.ERROR
                            isBlockedOrCancelled -> StepStatus.SKIPPED
                            else -> StepStatus.OK
                        }
                        val badge = if (outcome.startsWith("Blocked:")) "GUARD" else action.actionName.uppercase()
                        val detail = action.reason.ifBlank { action.compactSignature() }
                        appendLog(step, badge, "$detail · $outcome", status, latency)
                        recordHistory(step, action.compactSignature(), outcome, action.reason)
                        if (outcome.startsWith("Blocked:")) {
                            recoveryHint = outcome.removePrefix("Blocked:").trim()
                        } else if (outcome.startsWith("Cancelled risky tap")) {
                            recoveryHint = "User cancelled the risky tap ($outcome). Do NOT retry that button — choose a safe alternative or ask_user."
                        } else if (action is AgentAction.ScrollFind && outcome.startsWith("Failed")) {
                            recoveryHint = "scroll_find did not find '${action.query}'. Try another direction, Search, switching tabs/menus, going Back, or ask_user if unsure."
                        } else if (consecutiveRepeats >= 1) {
                            recoveryHint = "Action ${action.actionName} just repeated (${consecutiveRepeats + 1}x). Check if the goal is already done (if so, return done), use ask_user if you need clarification, or try a different approach."
                        }
                        if (guardBlockReason == null) {
                            interruptibleDelay(settleDelayMs(action))
                            if (!isError && !isBlockedOrCancelled && isTapAction(action)) {
                                val afterPkg = service.captureScreenState().first
                                if (afterPkg.isNotBlank() && afterPkg != fgPkg) {
                                    val afterLabel = DeviceControlHelper.resolveAppLabelForPackage(service, afterPkg)
                                    val transitionKey = "$fgPkg->$afterPkg"
                                    if (!autoBackedTransitions.contains(transitionKey) &&
                                        ActionSafetyGuard.shouldAutoBackOnUnexpectedApp(
                                            action = action,
                                            beforePackage = fgPkg,
                                            afterPackage = afterPkg,
                                            goal = currentGoal,
                                            ownPackageName = service.packageName,
                                            afterAppLabel = afterLabel
                                        )
                                    ) {
                                        autoBackedTransitions.add(transitionKey)
                                        if (service.pressBack()) {
                                            interruptibleDelay(350L)
                                            val beforeLabel = DeviceControlHelper.resolveAppLabelForPackage(service, fgPkg)
                                                .ifBlank { fgPkg }
                                            val displayAfter = afterLabel.ifBlank { afterPkg }
                                            appendLog(
                                                step,
                                                "ROLLBACK",
                                                "Unexpected jump to $displayAfter — pressed Back to return to $beforeLabel",
                                                StepStatus.SKIPPED
                                            )
                                            recoveryHint = "Previous tap unexpectedly opened $displayAfter, so I pressed Back to return to $beforeLabel. Try a different control or ask_user if you meant to open $displayAfter."
                                        }
                                    }
                                }
                            }
                            if (liveConfig.perceptionMode == PerceptionMode.LIVE_FRAME && ScreenCaptureService.isCapturing.value) {
                                ScreenCaptureService.requestFreshFrame()
                            }
                        }
                    }
                }
            }

            if (!isUnlimited) {
                val msg = "Reached limit of $maxSteps steps before finishing. Turn on Unlimited Steps in Settings or give a follow-up."
                finishWithError(msg, maxSteps, maxSteps)
            }
        } catch (_: CancellationException) {
        } catch (e: Exception) {
            finishWithError(e.message ?: "Unexpected agent error.", _currentStep.value, maxSteps)
        } finally {
            ScreenCaptureService.setAgentActive(false)
            ScreenCaptureService.setHighResMode(false)
        }
    }

    private fun recordTaskInstruction(list: MutableList<String>, raw: String) {
        val clean = raw.trim().take(160)
        if (clean.isEmpty()) return
        list.removeAll { it.equals(clean, ignoreCase = true) }
        list.add(clean)
        if (list.size > 12) {
            list.removeAt(0)
        }
    }

    private fun isScreenChangingAction(action: AgentAction): Boolean {
        return when (action) {
            is AgentAction.SearchWeb,
            is AgentAction.ReadUrl,
            is AgentAction.Wait,
            is AgentAction.SeeScreen,
            is AgentAction.TakeScreenshot,
            is AgentAction.DrawPath,
            is AgentAction.DrawText,
            is AgentAction.ReplyNotification,
            is AgentAction.RememberFact,
            is AgentAction.ForgetFact,
            is AgentAction.SetClipboard,
            is AgentAction.CopySelection,
            is AgentAction.Annotate,
            is AgentAction.ReadNotifications,
            is AgentAction.DismissNotification,
            is AgentAction.AdjustVolume,
            is AgentAction.SetBrightness,
            is AgentAction.SetDnd,
            is AgentAction.ToggleTorch,
            is AgentAction.ToggleSpeaker,
            is AgentAction.MediaControl -> false
            else -> true
        }
    }

    private fun isTapAction(action: AgentAction): Boolean {
        return action is AgentAction.Tap ||
            action is AgentAction.DoubleTap ||
            action is AgentAction.LongPress ||
            action is AgentAction.TapText
    }

    private suspend fun checkTapSafetyGuard(
        service: SkyPilotAccessibilityService,
        action: AgentAction,
        plannedPkg: String,
        plannedNodes: List<com.example.model.ScreenNode>,
        step: Int,
        maxSteps: Int,
        approvedRiskyLabels: MutableSet<String>
    ): String? {
        if (!isTapAction(action)) return null
        val (livePkg, liveNodes) = service.captureScreenState()
        val targetNode = when (action) {
            is AgentAction.Tap -> {
                val check = ActionSafetyGuard.verifyTapTarget(
                    action.x, action.y, plannedPkg, plannedNodes, livePkg, liveNodes
                )
                if (check is ActionSafetyGuard.TapCheckResult.Block) {
                    return "Blocked: ${check.reason}"
                }
                ActionSafetyGuard.findNodeAtPoint(liveNodes, action.x, action.y)
            }
            is AgentAction.DoubleTap -> {
                val check = ActionSafetyGuard.verifyTapTarget(
                    action.x, action.y, plannedPkg, plannedNodes, livePkg, liveNodes
                )
                if (check is ActionSafetyGuard.TapCheckResult.Block) {
                    return "Blocked: ${check.reason}"
                }
                ActionSafetyGuard.findNodeAtPoint(liveNodes, action.x, action.y)
            }
            is AgentAction.LongPress -> {
                val check = ActionSafetyGuard.verifyTapTarget(
                    action.x, action.y, plannedPkg, plannedNodes, livePkg, liveNodes
                )
                if (check is ActionSafetyGuard.TapCheckResult.Block) {
                    return "Blocked: ${check.reason}"
                }
                ActionSafetyGuard.findNodeAtPoint(liveNodes, action.x, action.y)
            }
            is AgentAction.TapText -> {
                val pkgCheck = ActionSafetyGuard.verifyPackageMatch(plannedPkg, livePkg)
                if (pkgCheck is ActionSafetyGuard.TapCheckResult.Block) {
                    return "Blocked: ${pkgCheck.reason}"
                }
                ActionSafetyGuard.findNodeForTapText(liveNodes, action.query)
            }
            else -> null
        }

        if (!unattendedRun) {
            val riskyLabel = ActionSafetyGuard.detectRiskyTapLabel(targetNode, action)
            if (riskyLabel != null) {
                val key = riskyLabel.lowercase()
                if (!approvedRiskyLabels.contains(key)) {
                    val approved = awaitUserConfirmation(step, maxSteps, "Confirm risky tap on '$riskyLabel'?")
                    if (approved) {
                        approvedRiskyLabels.add(key)
                    } else {
                        return "Cancelled risky tap on '$riskyLabel'"
                    }
                }
            }
        }
        return null
    }

    private fun isBlockedOrCancelledOutcome(outcome: String): Boolean {
        return outcome.startsWith("Cancelled") ||
            outcome.startsWith("Blocked:") ||
            outcome.startsWith("Multiple contacts matched")
    }

    private fun buildScreenFingerprint(pkg: String, nodes: List<com.example.model.ScreenNode>): String {
        var h1 = 1125899906842597L
        var h2 = -3750763034362895579L
        for (node in nodes) {
            h1 = h1 * 31L + node.text.hashCode()
            h1 = h1 * 31L + node.contentDescription.hashCode()
            h1 = h1 * 31L + node.hint.hashCode()
            h1 = h1 * 31L + node.x * 397 + node.y
            h2 = h2 * 1099511628211L xor ((if (node.selected) 1L else 0L) or
                (if (node.enabled) 2L else 0L) or
                (when (node.checked) { true -> 4L; false -> 8L; null -> 0L }))
            h2 = h2 * 1099511628211L xor node.text.length.toLong()
        }
        return "$pkg#${nodes.size}#${h1.toULong().toString(16)}#${h2.toULong().toString(16)}"
    }

    private fun buildFrameFingerprint(frameBase64: String?): String? {
        if (frameBase64.isNullOrEmpty()) return null
        val len = frameBase64.length
        val step = (len / 48).coerceAtLeast(1)
        var hash = len.toLong() * 1315423911L
        var idx = 0
        while (idx < len) {
            hash = hash * 31L + frameBase64[idx].code
            idx += step
        }
        return "${len}_${hash.toULong().toString(16)}"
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
            is AgentAction.DeleteChar,
            is AgentAction.ClearText,
            is AgentAction.SelectAll,
            is AgentAction.CopySelection,
            is AgentAction.PasteText,
            is AgentAction.SetClipboard,
            is AgentAction.AdjustVolume,
            is AgentAction.ToggleSpeaker,
            is AgentAction.ReadNotifications,
            is AgentAction.ReplyNotification,
            is AgentAction.SearchWeb,
            is AgentAction.ReadUrl,
            is AgentAction.DismissNotification,
            is AgentAction.SetAlarm,
            is AgentAction.SetTimer,
            is AgentAction.ToggleTorch,
            is AgentAction.MediaControl,
            is AgentAction.LockScreen,
            is AgentAction.SetBrightness,
            is AgentAction.SetDnd,
            is AgentAction.SeeScreen -> 60L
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
        val approved = if (unattendedRun) true else awaitUserConfirmation(step, maxSteps, "Call $display?")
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
        val approved = if (unattendedRun) true else awaitUserConfirmation(step, maxSteps, prompt)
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

    private fun usesScreenTouchGesture(action: AgentAction): Boolean {
        return when (action) {
            is AgentAction.Tap,
            is AgentAction.DoubleTap,
            is AgentAction.LongPress,
            is AgentAction.Swipe,
            is AgentAction.Drag,
            is AgentAction.PinchZoom,
            is AgentAction.DrawPath,
            is AgentAction.DrawText,
            is AgentAction.TypeText,
            is AgentAction.Scroll,
            is AgentAction.TapText,
            is AgentAction.ScrollFind,
            is AgentAction.CloseCurrent -> true
            else -> false
        }
    }

    private suspend fun executeAction(
        service: SkyPilotAccessibilityService,
        action: AgentAction,
        canvasBounds: CanvasBounds
    ): String {
        val guardOrb = usesScreenTouchGesture(action)
        if (guardOrb) {
            overlayManager.setGesturePassThrough(true)
        }
        return try {
            executeActionInternal(service, action, canvasBounds)
        } finally {
            if (guardOrb) {
                withContext(NonCancellable) {
                    delay(50L)
                    overlayManager.setGesturePassThrough(false)
                }
            }
        }
    }

    private suspend fun executeActionInternal(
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
                val safeSwipe = service.resolveKeyboardSafeSwipe(action.x1, action.y1, action.x2, action.y2)
                if (safeSwipe == null) {
                    val dy = action.y2 - action.y1
                    val dx = action.x2 - action.x1
                    val fallbackDir = if (kotlin.math.abs(dy) >= kotlin.math.abs(dx)) {
                        if (dy < 0) com.example.model.ScrollDirection.DOWN else com.example.model.ScrollDirection.UP
                    } else {
                        if (dx < 0) com.example.model.ScrollDirection.RIGHT else com.example.model.ScrollDirection.LEFT
                    }
                    if (service.performAccessibilityScroll(fallbackDir)) {
                        "scrolled ${fallbackDir.wireName} (avoided keyboard)"
                    } else {
                        "Failed: keyboard covers swipe area — press back to hide keyboard or use scroll"
                    }
                } else {
                    overlayManager.showVisual(
                        OverlayVisual.SwipeTrail(
                            id = idSeq.getAndIncrement(),
                            x1 = safeSwipe.x1.toFloat(),
                            y1 = safeSwipe.y1.toFloat(),
                            x2 = safeSwipe.x2.toFloat(),
                            y2 = safeSwipe.y2.toFloat()
                        )
                    )
                    val ok = service.swipe(
                        safeSwipe.x1,
                        safeSwipe.y1,
                        safeSwipe.x2,
                        safeSwipe.y2,
                        skipKeyboardGuard = true
                    )
                    when {
                        !ok -> "Failed swipe"
                        safeSwipe.adjustedForKeyboard -> "ok (shifted above keyboard)"
                        else -> "ok"
                    }
                }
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
                        durationMs = (strokes.size * 130L).coerceIn(1800L, 18000L)
                    )
                )
                if (service.drawStrokes(strokes)) {
                    val label = if (action.text.length > 32) "${action.text.take(28)}…" else action.text
                    "wrote '$label' (${strokes.size} stroke(s))"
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
            is AgentAction.SeeScreen -> "captured screen image for next step"
            is AgentAction.TakeScreenshot -> if (service.takeScreenshotAction()) "screenshot taken" else "Failed screenshot"
            is AgentAction.PressEnter -> if (service.pressEnter()) "entered" else "Failed enter"
            is AgentAction.SetClipboard -> if (service.setClipboard(action.text)) "copied" else "Failed clipboard"
            is AgentAction.CopySelection -> if (service.copySelection()) "copied selection" else "Failed copy"
            is AgentAction.PasteText -> if (service.pasteText()) "pasted" else "Failed paste"
            is AgentAction.ClearText -> if (service.clearText()) "cleared text" else "Failed clear"
            is AgentAction.DeleteChar -> if (service.deleteChars(action.count)) "deleted ${action.count} char(s)" else "Failed delete_char"
            is AgentAction.SelectAll -> if (service.selectAll()) "selected all" else "Failed select all"
            is AgentAction.ShareText -> if (service.shareText(action.text)) "opened share sheet" else "Failed share"
            is AgentAction.AdjustVolume -> if (service.adjustVolume(action.direction)) "volume ${action.direction}" else "Failed volume"
            is AgentAction.OpenUrl -> if (service.openUrl(action.url)) "opened url" else "Failed open url"
            is AgentAction.WebSearch -> if (service.webSearch(action.query)) "searching web" else "Failed web search"
            is AgentAction.SearchWeb -> {
                if (!configProvider().webSearchEnabled) {
                    "Failed: Web search is disabled in Preferences."
                } else {
                    webSearchClient.search(action.query).fold(
                        onSuccess = { results -> WebSearchClient.formatResultsForAgent(action.query, results) },
                        onFailure = { err -> "Failed web search: ${err.message ?: "unavailable"}" }
                    )
                }
            }
            is AgentAction.ReadUrl -> {
                if (!configProvider().webSearchEnabled) {
                    "Failed: Web search is disabled in Preferences."
                } else {
                    webSearchClient.readUrl(action.url).fold(
                        onSuccess = { text ->
                            if (text.isBlank()) "Page loaded but contained no readable text."
                            else "Page text (${action.url}): $text"
                        },
                        onFailure = { err -> "Failed read_url: ${err.message ?: "unavailable"}" }
                    )
                }
            }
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
            is AgentAction.CallContact, is AgentAction.ReplyNotification, is AgentAction.AskUser, is AgentAction.AskConfirm, is AgentAction.Done -> "ok"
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

    private fun recordHistory(step: Int, signature: String, outcome: String, note: String = "") {
        history.addLast(ActionHistoryEntry(step, signature, outcome, note))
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

    private fun applyPlanUpdate(planTitles: List<String>?, planStep: Int?) {
        if (planTitles == null && planStep == null) return
        val baseTitles = planTitles ?: _taskPlan.value.map { it.title }
        if (baseTitles.isEmpty()) return
        val currentActiveIndex = _taskPlan.value.indexOfFirst { it.status == TaskPlanStatus.ACTIVE }
            .takeIf { it >= 0 } ?: 0
        val activeZeroBased = if (planStep != null) {
            (planStep - 1).coerceIn(0, baseTitles.lastIndex)
        } else {
            currentActiveIndex.coerceIn(0, baseTitles.lastIndex)
        }
        val updated = baseTitles.mapIndexed { idx, title ->
            val status = when {
                idx < activeZeroBased -> TaskPlanStatus.DONE
                idx == activeZeroBased -> TaskPlanStatus.ACTIVE
                else -> TaskPlanStatus.PENDING
            }
            TaskPlanItem(title = title, status = status)
        }
        _taskPlan.value = updated
        overlayManager.updateTaskPlan(updated)
    }

    private fun completeTaskPlan() {
        val current = _taskPlan.value
        if (current.isEmpty()) return
        val completed = current.map { it.copy(status = TaskPlanStatus.DONE) }
        _taskPlan.value = completed
        overlayManager.updateTaskPlan(completed)
    }

    private fun clearActivePlanSpinner() {
        val current = _taskPlan.value
        if (current.none { it.status == TaskPlanStatus.ACTIVE }) return
        val cleared = current.map { item ->
            if (item.status == TaskPlanStatus.ACTIVE) item.copy(status = TaskPlanStatus.PENDING) else item
        }
        _taskPlan.value = cleared
        overlayManager.updateTaskPlan(cleared)
    }

    private fun setPhase(phase: AgentPhase, step: Int, maxSteps: Int) {
        _phase.value = phase
        overlayManager.updatePhase(phase, step, maxSteps)
    }

    private fun finishWithError(message: String, step: Int, maxSteps: Int) {
        clearActivePlanSpinner()
        appendLog(step, "ERROR", message, StepStatus.ERROR)
        setPhase(AgentPhase.Error(message), step, maxSteps)
    }

    private fun recordRecentTask(goal: String, summary: String, targetPackage: String) {
        if (unattendedRun) return
        val cleanGoal = goal.trim().take(80)
        val cleanSummary = summary.trim().take(110)
        if (cleanGoal.isEmpty() || cleanSummary.isEmpty()) return
        synchronized(recentTasks) {
            recentTasks.addLast(
                com.example.model.RecentTaskSummary(
                    goal = cleanGoal,
                    outcomeSummary = cleanSummary,
                    targetPackage = targetPackage.trim(),
                    timestampMs = System.currentTimeMillis()
                )
            )
            while (recentTasks.size > MAX_RECENT_TASKS) {
                recentTasks.removeFirst()
            }
        }
    }

    companion object {
        private const val MAX_HISTORY = 12
        private const val MAX_RECENT_TASKS = 5
        private const val MAX_CONSECUTIVE_PARSE_FAILURES = 5
    }
}
