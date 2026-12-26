package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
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
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.R
import com.example.model.AgentPhase
import com.example.model.AnnotationShape
import com.example.model.OverlayVisual
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    private var longPressTriggered = false
    private val longPressRunnable = Runnable {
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

    fun showVisual(visual: OverlayVisual) {
        mainHandler.post {
            if (!attached && canDrawOverlays()) {
                try {
                    attachAnnotationLayer()
                    attachOrbLayer()
                    attached = true
                    _isOrbVisible.value = true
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
        val hasSpeechError = !speechErrorText.isNullOrBlank()
        val ringColor = when {
            speakingTtsNow -> EMERALD
            listeningNow && micReadyNow -> AMBER
            listeningNow -> BLUE
            currentPhase is AgentPhase.Thinking || currentPhase is AgentPhase.Acting -> BLUE
            currentPhase is AgentPhase.AwaitingAnswer -> BLUE
            currentPhase is AgentPhase.Paused || currentPhase is AgentPhase.AwaitingConfirm -> AMBER_DARK
            pausedForMediaNow -> BORDER
            continuousMic -> AMBER
            currentPhase is AgentPhase.Completed -> EMERALD
            currentPhase is AgentPhase.Error || hasSpeechError -> CRIMSON
            else -> BORDER
        }
        orbBg?.setStroke(
            dp(if (listeningNow || (continuousMic && !pausedForMediaNow) || speakingTtsNow || currentPhase.isActive) 3 else 2),
            ringColor
        )

        val showPill = listeningNow || continuousMic || speakingTtsNow || pausedForMediaNow ||
            currentPhase.isActive || currentPhase is AgentPhase.Error ||
            currentPhase is AgentPhase.Completed || hasSpeechError
        statusPill?.visibility = if (showPill) View.VISIBLE else View.GONE

        statusText?.text = when {
            listeningText.isNotBlank() -> listeningText
            hasSpeechError -> speechErrorText.orEmpty()
            speakingTtsNow -> context.getString(R.string.voice_status_speaking)
            currentPhase is AgentPhase.Thinking -> "S$currentStep/$currentMaxSteps · Thinking"
            currentPhase is AgentPhase.Acting -> "S$currentStep/$currentMaxSteps · ${(currentPhase as AgentPhase.Acting).label}"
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
                confirmCardBg?.setStroke(dp(1), AMBER)
                confirmTitleView?.text = context.getString(R.string.overlay_confirm_title)
                confirmTitleView?.setTextColor(AMBER_DARK)
                confirmReasonView?.text = phase.reason
                confirmReasonView?.setPadding(0, dp(4), 0, dp(8))
                confirmApproveView?.text = context.getString(R.string.overlay_approve)
                confirmActionsRow?.visibility = View.VISIBLE
                confirmCard?.visibility = View.VISIBLE
            }
            is AgentPhase.AwaitingAnswer -> {
                confirmCardBg?.setStroke(dp(1), BLUE)
                confirmTitleView?.text = context.getString(R.string.overlay_question_title)
                confirmTitleView?.setTextColor(BLUE)
                confirmReasonView?.text = phase.question
                confirmReasonView?.setPadding(0, dp(4), 0, dp(4))
                confirmActionsRow?.visibility = View.GONE
                confirmCard?.visibility = View.VISIBLE
            }
            else -> {
                confirmCard?.visibility = View.GONE
            }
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
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = dp(140)
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
        }

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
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
                marginStart = dp(8)
            }
            setPadding(dp(12), dp(2), dp(6), dp(2))
            minimumHeight = dp(48)
            elevation = dp(6).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.argb(246, 255, 255, 255))
                setStroke(dp(1), BORDER)
            }
            visibility = View.GONE
        }
        statusPill = pill

        val label = TextView(context).apply {
            setTextColor(INK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(170)
            setPadding(0, 0, dp(6), 0)
        }
        statusText = label

        val pause = TextView(context).apply {
            text = context.getString(R.string.overlay_pause)
            setTextColor(AMBER_DARK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(52)
            minHeight = dp(48)
            setPadding(dp(8), 0, dp(8), 0)
            visibility = View.GONE
            setOnClickListener { onTogglePause() }
        }
        pauseButton = pause

        val close = TextView(context).apply {
            text = "×"
            setTextColor(CRIMSON)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(48)
            minHeight = dp(48)
            setPadding(dp(4), 0, dp(4), 0)
            contentDescription = context.getString(R.string.console_stop_all_desc)
            setOnClickListener { onCloseOrb() }
        }

        pill.addView(label)
        pill.addView(pause)
        pill.addView(close)

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        orb.setOnTouchListener { _, event ->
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
                        val maxX = (screenW - dp(66)).coerceAtLeast(dp(6))
                        val maxY = (screenH - dp(84)).coerceAtLeast(dp(24))
                        params.x = (startX + dx).coerceIn(dp(6), maxX)
                        params.y = (startY + dy).coerceIn(dp(24), maxY)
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
        rootContainer = root
    }

    private fun buildConfirmCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(270), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
            elevation = dp(8).toFloat()
            setPadding(dp(14), dp(12), dp(14), dp(8))
            val cardBg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(WHITE)
                setStroke(dp(1), AMBER)
            }
            confirmCardBg = cardBg
            background = cardBg
        }

        val title = TextView(context).apply {
            text = context.getString(R.string.overlay_confirm_title)
            setTextColor(AMBER_DARK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        confirmTitleView = title

        val reason = TextView(context).apply {
            setTextColor(INK)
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
            setTextColor(CRIMSON)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(48)
            minWidth = dp(76)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { onConfirmCancel() }
        }

        val approve = TextView(context).apply {
            text = context.getString(R.string.overlay_approve)
            setTextColor(WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(48)
            minWidth = dp(92)
            setPadding(dp(14), 0, dp(14), 0)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(BLUE)
            }
            setOnClickListener { onConfirmApprove() }
        }
        confirmApproveView = approve

        row.addView(cancel)
        row.addView(approve)
        card.addView(title)
        card.addView(reason)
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
        attached = false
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

    private fun dp(value: Int): Int = (value * density).toInt()

    companion object {
        private const val LONG_PRESS_TIMEOUT_MS = 650L
        private val WHITE = Color.rgb(255, 255, 255)
        private val BORDER = Color.rgb(220, 227, 236)
        private val INK = Color.rgb(20, 24, 31)
        private val INK_MUTED = Color.rgb(107, 114, 128)
        private val BLUE = Color.rgb(2, 132, 199)
        private val AMBER = Color.rgb(229, 160, 0)
        private val AMBER_DARK = Color.rgb(180, 83, 9)
        private val EMERALD = Color.rgb(15, 157, 88)
        private val CRIMSON = Color.rgb(220, 38, 38)
    }
}
