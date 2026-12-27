package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.example.R
import com.example.model.AgentPhase
import com.example.model.AnnotationShape
import com.example.model.AppThemeMode
import com.example.model.OverlayVisual
import com.example.model.TaskPlanItem
import com.example.model.TaskPlanStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs

class OverlayManager(
    private val context: Context,
    private val onOrbTap: () -> Unit,
    private val onTogglePause: () -> Unit,
    private val onCloseOrb: () -> Unit,
    private val onConfirmApprove: () -> Unit,
    private val onConfirmCancel: () -> Unit
) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val density: Float
        get() = context.resources.displayMetrics.density

    private var annotationView: OverlayAnnotationView? = null
    private var rootContainer: LinearLayout? = null
    private var orbLayoutParams: WindowManager.LayoutParams? = null
    private var orbFrame: FrameLayout? = null
    private var orbBg: GradientDrawable? = null
    private var statusPill: LinearLayout? = null
    private var statusText: TextView? = null
    private var pauseButton: TextView? = null
    private var confirmCard: LinearLayout? = null
    private var confirmCardBg: GradientDrawable? = null
    private var confirmTitleView: TextView? = null
    private var confirmReasonView: TextView? = null
    private var confirmActionsRow: LinearLayout? = null
    private var confirmApproveView: TextView? = null
    private var statusPillBg: GradientDrawable? = null
    private var confirmApproveBg: GradientDrawable? = null
    private var closeButtonView: TextView? = null
    private var planRowsContainer: LinearLayout? = null
    private var taskPlanItems: List<TaskPlanItem> = emptyList()
    private var themeMode: AppThemeMode = AppThemeMode.SYSTEM
    private var dynamicColorEnabled: Boolean = true
    private var currentPhase: AgentPhase = AgentPhase.Idle
    private var currentStep: Int = 0
    private var currentMaxSteps: Int = 20
    private var continuousMic: Boolean = false
    private var listeningNow: Boolean = false
    private var micReadyNow: Boolean = false
    private var pausedForMediaNow: Boolean = false
    private var speakingTtsNow: Boolean = false
    private var listeningText: String = ""
    private var speechErrorText: String? = null
    private var micLevel: Float = 0f
    private var attached = false
    @Volatile
    private var gesturePassThroughActive = false
    @Volatile
    private var hiddenForCaptureActive = false
    private var captureHideCount = 0
    private var longPressTriggered = false
    private val longPressRunnable = Runnable {
        if (gesturePassThroughActive || hiddenForCaptureActive) return@Runnable
        longPressTriggered = true
        orbFrame?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onCloseOrb()
    }

    private val _isOrbVisible = MutableStateFlow(false)
    val isOrbVisible: StateFlow<Boolean> = _isOrbVisible.asStateFlow()

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    fun show() {
        mainHandler.post {
            if (!canDrawOverlays()) return@post
            if (!attached) {
                try {
                    attachAnnotationLayer()
                    attachOrbLayer()
                    attached = true
                    _isOrbVisible.value = true
                    syncOrbWindowTouchAndVisibility()
                } catch (_: Exception) {
                    hideInternal()
                    return@post
                }
            }
            renderState()
        }
    }

    fun hide() {
        mainHandler.post { hideInternal() }
    }

    suspend fun setGesturePassThrough(enabled: Boolean) {
        val shouldWait = withContext(Dispatchers.Main.immediate) {
            gesturePassThroughActive = enabled
            if (enabled) {
                mainHandler.removeCallbacks(longPressRunnable)
            }
            syncOrbWindowTouchAndVisibility()
            enabled && attached
        }
        if (shouldWait) {
            awaitNextFrameAndSettle(extraDelayMs = 45L)
        }
    }

    suspend fun <T> withOverlayHiddenForCapture(
        settleAfterFrameMs: Long = 45L,
        block: suspend () -> T
    ): T {
        val shouldWait = withContext(Dispatchers.Main.immediate) {
            captureHideCount += 1
            hiddenForCaptureActive = true
            mainHandler.removeCallbacks(longPressRunnable)
            syncOrbWindowTouchAndVisibility()
            attached
        }
        if (shouldWait) {
            awaitNextFrameAndSettle(extraDelayMs = settleAfterFrameMs)
        }
        return try {
            block()
        } finally {
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                captureHideCount = (captureHideCount - 1).coerceAtLeast(0)
                if (captureHideCount == 0) {
                    hiddenForCaptureActive = false
                    syncOrbWindowTouchAndVisibility()
                }
            }
        }
    }

    private fun syncOrbWindowTouchAndVisibility() {
        val shouldHideOrb = gesturePassThroughActive || hiddenForCaptureActive
        val shouldHideAnnotations = hiddenForCaptureActive
        val shouldPassThrough = shouldHideOrb

        annotationView?.visibility = if (shouldHideAnnotations) View.INVISIBLE else View.VISIBLE
        val root = rootContainer ?: return
        val params = orbLayoutParams ?: return
        if (!attached) return

        val desiredVisibility = if (shouldHideOrb) View.INVISIBLE else View.VISIBLE
        if (root.visibility != desiredVisibility) {
            root.visibility = desiredVisibility
        }
        val newFlags = if (shouldPassThrough) {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        if (params.flags != newFlags) {
            params.flags = newFlags
            try {
                windowManager.updateViewLayout(root, params)
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun awaitNextFrameAndSettle(extraDelayMs: Long) {
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine<Unit> { continuation ->
                var completed = false
                val timeoutRunnable = Runnable {
                    if (!completed) {
                        completed = true
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                }
                val frameCallback = Choreographer.FrameCallback {
                    if (!completed) {
                        completed = true
                        mainHandler.removeCallbacks(timeoutRunnable)
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                }
                Choreographer.getInstance().postFrameCallback(frameCallback)
                mainHandler.postDelayed(timeoutRunnable, 60L)
                continuation.invokeOnCancellation {
                    completed = true
                    mainHandler.post {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        Choreographer.getInstance().removeFrameCallback(frameCallback)
                    }
                }
            }
        }
        if (extraDelayMs > 0L) {
            delay(extraDelayMs)
        }
    }

    fun showVisual(visual: OverlayVisual) {
        mainHandler.post {
            if (!attached && canDrawOverlays()) {
                try {
                    attachAnnotationLayer()
                    attachOrbLayer()
                    attached = true
                    _isOrbVisible.value = true
                    syncOrbWindowTouchAndVisibility()
                } catch (_: Exception) {
                    return@post
                }
            }
            annotationView?.showVisual(visual)
        }
    }

    fun clearAnnotations() {
        mainHandler.post { annotationView?.clearAll() }
    }

    fun previewOverlay(label: String) {
        if (!canDrawOverlays()) return
        val (screenW, screenH) = currentScreenSize()
        val cx = screenW * 0.5f
        val cy = screenH * 0.42f
        val now = System.currentTimeMillis()
        showVisual(
            OverlayVisual.TapRing(
                id = now,
                x = cx,
                y = cy,
                isLongPress = false,
                createdAtMs = now,
                durationMs = 1100L
            )
        )
        showVisual(
            OverlayVisual.GuideMarker(
                id = now + 1L,
                x = cx,
                y = cy,
                label = label,
                shape = AnnotationShape.ARROW,
                createdAtMs = now,
                durationMs = 2400L
            )
        )
    }

    fun updatePhase(phase: AgentPhase, step: Int, maxSteps: Int) {
        mainHandler.post {
            currentPhase = phase
            currentStep = step
            currentMaxSteps = maxSteps
            if (attached) renderState()
        }
    }

    fun updateTaskPlan(items: List<TaskPlanItem>) {
        mainHandler.post {
            taskPlanItems = items
            if (attached) renderState()
        }
    }

    fun updateTheme(mode: AppThemeMode, dynamicEnabled: Boolean) {
        mainHandler.post {
            themeMode = mode
            dynamicColorEnabled = dynamicEnabled
            if (attached) renderState()
        }
    }

    fun updateListening(
        continuousMode: Boolean,
        isListening: Boolean,
        isReady: Boolean = false,
        isPausedForMedia: Boolean = false,
        isSpeakingTts: Boolean = false,
        partialText: String = "",
        errorText: String? = null
    ) {
        mainHandler.post {
            continuousMic = continuousMode
            listeningNow = isListening
            micReadyNow = isReady
            pausedForMediaNow = isPausedForMedia
            speakingTtsNow = isSpeakingTts
            listeningText = partialText
            speechErrorText = errorText
            if (!isListening || isSpeakingTts || isPausedForMedia) {
                micLevel = 0f
                orbFrame?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(120L)?.start()
            }
            if (attached) renderState()
        }
    }

    fun updateMicLevel(level: Float) {
        mainHandler.post {
            micLevel = level.coerceIn(0f, 1f)
            if (!attached || !listeningNow || speakingTtsNow) return@post
            val scale = 1f + (micLevel * 0.14f)
            orbFrame?.scaleX = scale
            orbFrame?.scaleY = scale
        }
    }

    private fun renderState() {
        val p = resolvePalette()
        val hasSpeechError = !speechErrorText.isNullOrBlank()
        val ringColor = when {
            speakingTtsNow -> p.success
            listeningNow && micReadyNow -> p.warning
            listeningNow -> p.primary
            currentPhase is AgentPhase.Thinking || currentPhase is AgentPhase.Acting -> p.primary
            currentPhase is AgentPhase.AwaitingAnswer -> p.primary
            currentPhase is AgentPhase.Paused || currentPhase is AgentPhase.AwaitingConfirm -> p.warning
            pausedForMediaNow -> p.outlineVariant
            continuousMic -> p.warning
            currentPhase is AgentPhase.Completed -> p.success
            currentPhase is AgentPhase.Error || hasSpeechError -> p.error
            else -> p.outlineVariant
        }
        orbBg?.setColor(p.surfaceContainerHigh)
        orbBg?.setStroke(
            dp(if (listeningNow || (continuousMic && !pausedForMediaNow) || speakingTtsNow || currentPhase.isActive) 3 else 1),
            ringColor
        )
        statusPillBg?.setColor(p.surfaceContainerHigh)
        statusPillBg?.setStroke(dp(1), p.outlineVariant)
        statusText?.setTextColor(p.onSurface)
        pauseButton?.setTextColor(p.warning)
        closeButtonView?.setTextColor(p.error)
        confirmCardBg?.setColor(p.surfaceContainerHigh)
        confirmReasonView?.setTextColor(p.onSurface)
        confirmApproveBg?.setColor(p.primary)
        confirmApproveView?.setTextColor(p.onPrimary)

        val showPill = listeningNow || continuousMic || speakingTtsNow || pausedForMediaNow ||
            currentPhase.isActive || currentPhase is AgentPhase.Error ||
            currentPhase is AgentPhase.Completed || hasSpeechError
        statusPill?.visibility = if (showPill) View.VISIBLE else View.GONE

        val stepPrefix = if (currentMaxSteps > 0) "S$currentStep/$currentMaxSteps" else "S$currentStep"
        statusText?.text = when {
            listeningText.isNotBlank() -> listeningText
            hasSpeechError -> speechErrorText.orEmpty()
            speakingTtsNow -> context.getString(R.string.voice_status_speaking)
            currentPhase is AgentPhase.Thinking -> "$stepPrefix · Working"
            currentPhase is AgentPhase.Acting -> "$stepPrefix · ${(currentPhase as AgentPhase.Acting).label}"
            currentPhase is AgentPhase.Paused -> "Paused"
            currentPhase is AgentPhase.AwaitingAnswer -> "Question"
            currentPhase is AgentPhase.AwaitingConfirm -> "Confirm"
            pausedForMediaNow -> context.getString(R.string.voice_status_paused_media)
            listeningNow && (micReadyNow || continuousMic) -> context.getString(R.string.console_mic_listening)
            listeningNow -> context.getString(R.string.console_mic_starting)
            continuousMic -> "Mic ON · Speak anytime"
            currentPhase is AgentPhase.Completed -> "Done · Tap icon"
            currentPhase is AgentPhase.Error -> "Tap icon to retry"
            else -> "Tap icon to speak"
        }

        val showControls = currentPhase.isActive && listeningText.isBlank()
        pauseButton?.visibility = if (showControls) View.VISIBLE else View.GONE
        pauseButton?.text = if (currentPhase is AgentPhase.Paused) {
            context.getString(R.string.overlay_resume)
        } else {
            context.getString(R.string.overlay_pause)
        }

        when (val phase = currentPhase) {
            is AgentPhase.AwaitingConfirm -> {
                confirmCardBg?.setStroke(dp(1), p.warning)
                confirmTitleView?.text = context.getString(R.string.overlay_confirm_title)
                confirmTitleView?.setTextColor(p.warning)
                confirmReasonView?.visibility = View.VISIBLE
                confirmReasonView?.text = phase.reason
                confirmReasonView?.setPadding(0, dp(4), 0, dp(8))
                planRowsContainer?.visibility = View.GONE
                confirmApproveView?.text = context.getString(R.string.overlay_approve)
                confirmActionsRow?.visibility = View.VISIBLE
                confirmCard?.visibility = View.VISIBLE
            }
            is AgentPhase.AwaitingAnswer -> {
                confirmCardBg?.setStroke(dp(1), p.primary)
                confirmTitleView?.text = context.getString(R.string.overlay_question_title)
                confirmTitleView?.setTextColor(p.primary)
                confirmReasonView?.visibility = View.VISIBLE
                confirmReasonView?.text = phase.question
                confirmReasonView?.setPadding(0, dp(4), 0, dp(4))
                planRowsContainer?.visibility = View.GONE
                confirmActionsRow?.visibility = View.GONE
                confirmCard?.visibility = View.VISIBLE
            }
            else -> {
                val showPlan = currentPhase.isActive && taskPlanItems.isNotEmpty()
                if (showPlan) {
                    confirmCardBg?.setStroke(dp(1), p.outlineVariant)
                    confirmTitleView?.text = context.getString(R.string.task_plan_title)
                    confirmTitleView?.setTextColor(p.onSurfaceVariant)
                    confirmReasonView?.visibility = View.GONE
                    confirmActionsRow?.visibility = View.GONE
                    renderPlanRows(taskPlanItems, isRunning = currentPhase.isActive, p = p)
                    planRowsContainer?.visibility = View.VISIBLE
                    confirmCard?.visibility = View.VISIBLE
                } else {
                    planRowsContainer?.visibility = View.GONE
                    confirmCard?.visibility = View.GONE
                }
            }
        }
    }

    private fun renderPlanRows(items: List<TaskPlanItem>, isRunning: Boolean, p: OverlayPalette) {
        val container = planRowsContainer ?: return
        container.removeAllViews()
        items.take(6).forEachIndexed { idx, item ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, if (idx == 0) dp(6) else dp(7), 0, if (idx == items.lastIndex) dp(6) else 0)
            }
            val showSpinner = isRunning && item.status == TaskPlanStatus.ACTIVE
            val showDone = item.status == TaskPlanStatus.DONE

            val indicatorSlot = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                    marginEnd = dp(10)
                }
            }
            when {
                showSpinner -> {
                    val spinner = ProgressBar(context).apply {
                        isIndeterminate = true
                        layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
                        indeterminateTintList = ColorStateList.valueOf(p.primary)
                    }
                    indicatorSlot.addView(spinner)
                }
                showDone -> {
                    val checkView = CircleCheckView(context, p.success).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
                    }
                    indicatorSlot.addView(checkView)
                }
                else -> {
                    val ringView = View(context).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.TRANSPARENT)
                            setStroke(dp(1), p.outlineVariant)
                        }
                    }
                    indicatorSlot.addView(ringView)
                }
            }
            row.addView(indicatorSlot)

            val textView = TextView(context).apply {
                text = item.title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(
                    when {
                        showSpinner -> p.onSurface
                        showDone -> p.onSurfaceVariant
                        else -> p.onSurfaceVariant
                    }
                )
                alpha = when {
                    showSpinner -> 1f
                    showDone -> 0.86f
                    else -> 0.65f
                }
                typeface = if (showSpinner) m3MediumTypeface else Typeface.DEFAULT
            }
            row.addView(textView)
            container.addView(row)
        }
    }

    private fun attachAnnotationLayer() {
        val overlayType = overlayWindowType()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val view = OverlayAnnotationView(context).apply {
            fitsSystemWindows = false
        }
        windowManager.addView(view, params)
        annotationView = view
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachOrbLayer() {
        val overlayType = overlayWindowType()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(10)
            y = dp(132)
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            clipChildren = false
            clipToPadding = false
        }

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            // Reserve space so the 1.14x mic pulse (~+4dp per side) and elevation shadow never clip at window edges.
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(WHITE)
            setStroke(dp(2), BORDER)
        }
        orbBg = bg

        val orb = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
            elevation = dp(8).toFloat()
            background = bg
            contentDescription = context.getString(R.string.console_mic_desc)
        }

        val logo = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(R.drawable.skypilot_logo)
            contentDescription = context.getString(R.string.app_name)
        }
        orb.addView(logo)
        orbFrame = orb

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(10)
            }
            setPadding(dp(12), dp(2), dp(6), dp(2))
            minimumHeight = dp(48)
            elevation = dp(6).toFloat()
            val pillDrawable = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(resolvePalette().surfaceContainerHigh)
                setStroke(dp(1), resolvePalette().outlineVariant)
            }
            statusPillBg = pillDrawable
            background = pillDrawable
            visibility = View.GONE
        }
        statusPill = pill

        val label = TextView(context).apply {
            setTextColor(resolvePalette().onSurface)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = m3MediumTypeface
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(170)
            setPadding(0, 0, dp(6), 0)
        }
        statusText = label

        val pause = TextView(context).apply {
            text = context.getString(R.string.overlay_pause)
            setTextColor(resolvePalette().warning)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = m3MediumTypeface
            gravity = Gravity.CENTER
            minWidth = dp(52)
            minHeight = dp(48)
            setPadding(dp(8), 0, dp(8), 0)
            visibility = View.GONE
            setOnClickListener {
                if (!gesturePassThroughActive && !hiddenForCaptureActive) onTogglePause()
            }
        }
        pauseButton = pause

        val close = TextView(context).apply {
            text = "×"
            setTextColor(resolvePalette().error)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = m3MediumTypeface
            gravity = Gravity.CENTER
            minWidth = dp(48)
            minHeight = dp(48)
            setPadding(dp(4), 0, dp(4), 0)
            contentDescription = context.getString(R.string.console_stop_all_desc)
            setOnClickListener {
                if (!gesturePassThroughActive && !hiddenForCaptureActive) onCloseOrb()
            }
        }
        closeButtonView = close

        pill.addView(label)
        pill.addView(pause)
        pill.addView(close)

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        orb.setOnTouchListener { _, event ->
            if (gesturePassThroughActive || hiddenForCaptureActive) {
                mainHandler.removeCallbacks(longPressRunnable)
                return@setOnTouchListener false
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    longPressTriggered = false
                    mainHandler.removeCallbacks(longPressRunnable)
                    mainHandler.postDelayed(longPressRunnable, LONG_PRESS_TIMEOUT_MS)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > dp(8) || abs(dy) > dp(8)) {
                        moved = true
                        mainHandler.removeCallbacks(longPressRunnable)
                        val (screenW, screenH) = currentScreenSize()
                        val maxX = (screenW - dp(74)).coerceAtLeast(dp(2))
                        val maxY = (screenH - dp(92)).coerceAtLeast(dp(16))
                        params.x = (startX + dx).coerceIn(dp(2), maxX)
                        params.y = (startY + dy).coerceIn(dp(16), maxY)
                        if (attached) {
                            try {
                                windowManager.updateViewLayout(root, params)
                            } catch (_: Exception) {
                            }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    if (!moved && !longPressTriggered) {
                        onOrbTap()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    true
                }
                else -> false
            }
        }

        val card = buildConfirmCard().apply {
            visibility = View.GONE
        }
        confirmCard = card

        topRow.addView(orb)
        topRow.addView(pill)
        root.addView(topRow)
        root.addView(card)

        windowManager.addView(root, params)
        orbLayoutParams = params
        rootContainer = root
    }

    private fun buildConfirmCard(): LinearLayout {
        val p = resolvePalette()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(276), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
            elevation = dp(6).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(12))
            val cardBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(p.surfaceContainerHigh)
                setStroke(dp(1), p.outlineVariant)
            }
            confirmCardBg = cardBg
            background = cardBg
        }

        val title = TextView(context).apply {
            text = context.getString(R.string.overlay_confirm_title)
            setTextColor(p.warning)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = m3MediumTypeface
        }
        confirmTitleView = title

        val reason = TextView(context).apply {
            setTextColor(p.onSurface)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(4), 0, dp(8))
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
        }
        confirmReasonView = reason

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        confirmActionsRow = row

        val cancel = TextView(context).apply {
            text = context.getString(R.string.overlay_cancel)
            setTextColor(p.error)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = m3MediumTypeface
            gravity = Gravity.CENTER
            minHeight = dp(48)
            minWidth = dp(76)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener {
                if (!gesturePassThroughActive && !hiddenForCaptureActive) onConfirmCancel()
            }
        }

        val approve = TextView(context).apply {
            text = context.getString(R.string.overlay_approve)
            setTextColor(p.onPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = m3MediumTypeface
            gravity = Gravity.CENTER
            minHeight = dp(48)
            minWidth = dp(92)
            setPadding(dp(16), 0, dp(16), 0)
            val approveDrawable = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(p.primary)
            }
            confirmApproveBg = approveDrawable
            background = approveDrawable
            setOnClickListener {
                if (!gesturePassThroughActive && !hiddenForCaptureActive) onConfirmApprove()
            }
        }
        confirmApproveView = approve

        val planContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        planRowsContainer = planContainer

        row.addView(cancel)
        row.addView(approve)
        card.addView(title)
        card.addView(reason)
        card.addView(planContainer)
        card.addView(row)
        return card
    }

    private fun hideInternal() {
        mainHandler.removeCallbacks(longPressRunnable)
        annotationView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        rootContainer?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        annotationView = null
        rootContainer = null
        orbLayoutParams = null
        orbFrame = null
        orbBg = null
        statusPill = null
        statusText = null
        pauseButton = null
        confirmCard = null
        confirmCardBg = null
        confirmTitleView = null
        confirmReasonView = null
        confirmActionsRow = null
        confirmApproveView = null
        confirmApproveBg = null
        statusPillBg = null
        closeButtonView = null
        planRowsContainer = null
        attached = false
        gesturePassThroughActive = false
        hiddenForCaptureActive = false
        captureHideCount = 0
        _isOrbVisible.value = false
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun currentScreenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            @Suppress("DEPRECATION")
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
        }
    }

    private val m3MediumTypeface: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private fun resolvePalette(): OverlayPalette {
        val isDark = when (themeMode) {
            AppThemeMode.DARK -> true
            AppThemeMode.LIGHT -> false
            AppThemeMode.SYSTEM ->
                (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
        }
        val canDynamic = dynamicColorEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        fun sysColor(resId: Int, fallback: Int): Int {
            return if (canDynamic) runCatching { context.getColor(resId) }.getOrDefault(fallback) else fallback
        }
        return if (isDark) {
            OverlayPalette(
                primary = sysColor(android.R.color.system_accent1_200, DARK_PRIMARY),
                onPrimary = sysColor(android.R.color.system_accent1_800, DARK_ON_PRIMARY),
                surfaceContainerHigh = sysColor(android.R.color.system_neutral1_800, DARK_SURFACE_HIGH),
                onSurface = sysColor(android.R.color.system_neutral1_100, DARK_ON_SURFACE),
                onSurfaceVariant = sysColor(android.R.color.system_neutral2_200, DARK_ON_SURFACE_VARIANT),
                outlineVariant = sysColor(android.R.color.system_neutral2_700, DARK_OUTLINE_VARIANT),
                success = DARK_SUCCESS,
                warning = DARK_WARNING,
                error = DARK_ERROR
            )
        } else {
            OverlayPalette(
                primary = sysColor(android.R.color.system_accent1_600, LIGHT_PRIMARY),
                onPrimary = Color.WHITE,
                surfaceContainerHigh = sysColor(android.R.color.system_neutral1_50, LIGHT_SURFACE_HIGH),
                onSurface = sysColor(android.R.color.system_neutral1_900, LIGHT_ON_SURFACE),
                onSurfaceVariant = sysColor(android.R.color.system_neutral2_700, LIGHT_ON_SURFACE_VARIANT),
                outlineVariant = sysColor(android.R.color.system_neutral2_200, LIGHT_OUTLINE_VARIANT),
                success = LIGHT_SUCCESS,
                warning = LIGHT_WARNING,
                error = LIGHT_ERROR
            )
        }
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    private data class OverlayPalette(
        val primary: Int,
        val onPrimary: Int,
        val surfaceContainerHigh: Int,
        val onSurface: Int,
        val onSurfaceVariant: Int,
        val outlineVariant: Int,
        val success: Int,
        val warning: Int,
        val error: Int
    )

    private class CircleCheckView(
        context: Context,
        private val strokeColor: Int
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = strokeColor
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val checkPath = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val stroke = (width.coerceAtMost(height) * 0.11f).coerceAtLeast(1.8f)
            paint.strokeWidth = stroke
            val cx = width / 2f
            val cy = height / 2f
            val radius = (width.coerceAtMost(height) - stroke) / 2f
            canvas.drawCircle(cx, cy, radius, paint)

            checkPath.reset()
            checkPath.moveTo(cx - radius * 0.38f, cy + radius * 0.02f)
            checkPath.lineTo(cx - radius * 0.10f, cy + radius * 0.30f)
            checkPath.lineTo(cx + radius * 0.42f, cy - radius * 0.26f)
            canvas.drawPath(checkPath, paint)
        }
    }

    companion object {
        private const val LONG_PRESS_TIMEOUT_MS = 650L
        private val WHITE = Color.rgb(255, 255, 255)
        private val BORDER = Color.rgb(193, 199, 206)
        private val LIGHT_PRIMARY = Color.rgb(0, 100, 148)
        private val LIGHT_SURFACE_HIGH = Color.rgb(241, 244, 248)
        private val LIGHT_ON_SURFACE = Color.rgb(24, 28, 32)
        private val LIGHT_ON_SURFACE_VARIANT = Color.rgb(65, 71, 77)
        private val LIGHT_OUTLINE_VARIANT = Color.rgb(193, 199, 206)
        private val LIGHT_SUCCESS = Color.rgb(20, 108, 46)
        private val LIGHT_WARNING = Color.rgb(140, 83, 0)
        private val LIGHT_ERROR = Color.rgb(186, 26, 26)
        private val DARK_PRIMARY = Color.rgb(142, 205, 255)
        private val DARK_ON_PRIMARY = Color.rgb(0, 52, 79)
        private val DARK_SURFACE_HIGH = Color.rgb(39, 43, 47)
        private val DARK_ON_SURFACE = Color.rgb(224, 226, 231)
        private val DARK_ON_SURFACE_VARIANT = Color.rgb(193, 199, 206)
        private val DARK_OUTLINE_VARIANT = Color.rgb(65, 71, 77)
        private val DARK_SUCCESS = Color.rgb(122, 216, 142)
        private val DARK_WARNING = Color.rgb(255, 186, 90)
        private val DARK_ERROR = Color.rgb(255, 180, 171)
    }
}
