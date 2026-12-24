package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.example.MainActivity
import com.example.R
import com.example.model.AgentPhase
import com.example.model.AnnotationShape
import com.example.model.OverlayVisual
import kotlin.math.abs

class OverlayManager(
    private val context: Context,
    private val onTogglePause: () -> Unit,
    private val onStop: () -> Unit,
    private val onConfirmApprove: () -> Unit,
    private val onConfirmCancel: () -> Unit
) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density

    private var annotationView: OverlayAnnotationView? = null
    private var pillContainer: LinearLayout? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var statusDot: View? = null
    private var statusText: TextView? = null
    private var pauseButton: TextView? = null
    private var confirmCard: LinearLayout? = null
    private var confirmReasonView: TextView? = null
    private var attached = false

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    fun show() {
        mainHandler.post {
            if (!canDrawOverlays() || attached) return@post
            try {
                attachAnnotationLayer()
                attachPillLayer()
                attached = true
            } catch (_: Exception) {
                hideInternal()
            }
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
                    attachPillLayer()
                    attached = true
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
        val metrics = context.resources.displayMetrics
        val cx = metrics.widthPixels * 0.5f
        val cy = metrics.heightPixels * 0.42f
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
                durationMs = 2600L
            )
        )
    }

    fun updatePhase(phase: AgentPhase, step: Int, maxSteps: Int) {
        mainHandler.post {
            if (!attached) return@post
            val dotColor = when (phase) {
                is AgentPhase.Thinking, is AgentPhase.Acting -> CYAN
                is AgentPhase.Paused, is AgentPhase.AwaitingConfirm -> AMBER
                is AgentPhase.Completed -> EMERALD
                is AgentPhase.Error -> CRIMSON
                is AgentPhase.Idle -> SLATE
            }
            (statusDot?.background as? GradientDrawable)?.setColor(dotColor)

            statusText?.text = when (phase) {
                is AgentPhase.Thinking -> "S${phase.step}/$maxSteps · Thinking"
                is AgentPhase.Acting -> "S${phase.step}/$maxSteps · ${phase.label}"
                is AgentPhase.Paused -> "Paused"
                is AgentPhase.AwaitingConfirm -> "Confirm"
                is AgentPhase.Completed -> "Done"
                is AgentPhase.Error -> "Error"
                is AgentPhase.Idle -> "Ready $step/$maxSteps"
            }

            pauseButton?.text = if (phase is AgentPhase.Paused) {
                context.getString(R.string.overlay_resume)
            } else {
                context.getString(R.string.overlay_pause)
            }

            if (phase is AgentPhase.AwaitingConfirm) {
                confirmReasonView?.text = phase.reason
                confirmCard?.visibility = View.VISIBLE
            } else {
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
        )
        val view = OverlayAnnotationView(context)
        windowManager.addView(view, params)
        annotationView = view
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachPillLayer() {
        val overlayType = overlayWindowType()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(48)
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val card = buildConfirmCard().apply {
            visibility = View.GONE
        }
        confirmCard = card

        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(2), dp(4), dp(2))
            minimumHeight = dp(48)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.argb(238, 11, 18, 28))
                setStroke(dp(1), Color.argb(180, 34, 48, 71))
            }
        }

        val dot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                marginEnd = dp(8)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(CYAN)
            }
        }
        statusDot = dot

        val label = TextView(context).apply {
            text = "SkyPilot"
            setTextColor(ICE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(148)
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, dp(8), 0)
            setOnClickListener {
                val intent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                context.startActivity(intent)
            }
        }
        statusText = label

        val pause = TextView(context).apply {
            text = context.getString(R.string.overlay_pause)
            setTextColor(AMBER)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(56)
            minHeight = dp(48)
            setPadding(dp(10), 0, dp(10), 0)
            contentDescription = context.getString(R.string.overlay_pause)
            setOnClickListener { onTogglePause() }
        }
        pauseButton = pause

        val stop = TextView(context).apply {
            text = context.getString(R.string.overlay_stop)
            setTextColor(CRIMSON)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(52)
            minHeight = dp(48)
            setPadding(dp(10), 0, dp(12), 0)
            contentDescription = context.getString(R.string.overlay_stop)
            setOnClickListener { onStop() }
        }

        pill.addView(dot)
        pill.addView(label)
        pill.addView(pause)
        pill.addView(stop)

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        pill.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        moved = true
                        params.x = startX + dx
                        params.y = (startY + dy).coerceAtLeast(dp(16))
                        if (attached) {
                            windowManager.updateViewLayout(root, params)
                        }
                    }
                    moved
                }
                else -> moved
            }
        }

        root.addView(pill)
        root.addView(card)

        windowManager.addView(root, params)
        pillContainer = root
        pillParams = params
    }

    private fun buildConfirmCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(276), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
            setPadding(dp(14), dp(12), dp(14), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.argb(246, 15, 22, 34))
                setStroke(dp(1), AMBER)
            }
        }

        val title = TextView(context).apply {
            text = context.getString(R.string.overlay_confirm_title)
            setTextColor(AMBER)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        val reason = TextView(context).apply {
            setTextColor(ICE)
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
            setTextColor(Color.rgb(4, 16, 22))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(48)
            minWidth = dp(92)
            setPadding(dp(14), 0, dp(14), 0)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(CYAN)
            }
            setOnClickListener { onConfirmApprove() }
        }

        row.addView(cancel)
        row.addView(approve)
        card.addView(title)
        card.addView(reason)
        card.addView(row)
        return card
    }

    private fun hideInternal() {
        annotationView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        pillContainer?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        annotationView = null
        pillContainer = null
        pillParams = null
        confirmCard = null
        confirmReasonView = null
        statusDot = null
        statusText = null
        pauseButton = null
        attached = false
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    companion object {
        private val CYAN = Color.rgb(0, 229, 255)
        private val EMERALD = Color.rgb(16, 240, 160)
        private val AMBER = Color.rgb(255, 176, 32)
        private val CRIMSON = Color.rgb(255, 77, 106)
        private val ICE = Color.rgb(241, 245, 249)
        private val SLATE = Color.rgb(148, 163, 184)
    }
}
