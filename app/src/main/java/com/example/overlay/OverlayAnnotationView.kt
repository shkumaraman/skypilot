package com.example.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import com.example.model.AnnotationShape
import com.example.model.OverlayVisual
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

class OverlayAnnotationView(context: Context) : View(context) {

    private val density = context.resources.displayMetrics.density
    private val visuals = mutableListOf<OverlayVisual>()

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        color = BRAND_BLUE
    }

    private val fillGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = BRAND_BLUE
    }

    private val swipePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 5f * density
    }

    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeWidth = 2.5f * density
        color = COBALT
    }

    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(242, 255, 255, 255)
    }

    private val labelBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = BRAND_BLUE
    }

    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(20, 24, 31)
        textSize = 13f * density
        isFakeBoldText = true
    }

    fun showVisual(visual: OverlayVisual) {
        if (visuals.size >= MAX_VISUALS) {
            visuals.removeAt(0)
        }
        visuals.add(visual)
        invalidate()
    }

    fun clearAll() {
        visuals.clear()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = System.currentTimeMillis()
        val iterator = visuals.iterator()
        var needsNextFrame = false

        while (iterator.hasNext()) {
            val visual = iterator.next()
            val age = now - visual.createdAtMs
            if (age >= visual.durationMs) {
                iterator.remove()
                continue
            }
            val progress = (age.toFloat() / visual.durationMs.toFloat()).coerceIn(0f, 1f)
            needsNextFrame = true
            when (visual) {
                is OverlayVisual.TapRing -> drawTapRing(canvas, visual, progress)
                is OverlayVisual.DoubleTapRing -> drawDoubleTapRing(canvas, visual, progress)
                is OverlayVisual.PinchRing -> drawPinchRing(canvas, visual, progress)
                is OverlayVisual.DrawTrail -> drawFreehandTrail(canvas, visual, progress)
                is OverlayVisual.SwipeTrail -> drawSwipeTrail(canvas, visual, progress)
                is OverlayVisual.GuideMarker -> drawGuideMarker(canvas, visual, progress)
            }
        }

        if (needsNextFrame) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawTapRing(canvas: Canvas, visual: OverlayVisual.TapRing, progress: Float) {
        val alpha = ((1f - progress) * 255).toInt().coerceIn(0, 255)
        val baseRadius = (if (visual.isLongPress) 24f else 18f) * density
        val maxRadius = (if (visual.isLongPress) 76f else 56f) * density
        val r1 = baseRadius + (maxRadius - baseRadius) * progress
        val r2 = baseRadius * 0.55f + (maxRadius * 0.65f) * progress

        fillGlowPaint.color = if (visual.isLongPress) AMBER else BRAND_BLUE
        fillGlowPaint.alpha = (alpha * 0.22f).toInt()
        canvas.drawCircle(visual.x, visual.y, r1 * 0.62f, fillGlowPaint)

        ringPaint.color = if (visual.isLongPress) AMBER else BRAND_BLUE
        ringPaint.strokeWidth = 3f * density
        ringPaint.alpha = alpha
        canvas.drawCircle(visual.x, visual.y, r1, ringPaint)

        ringPaint.strokeWidth = 2f * density
        ringPaint.alpha = (alpha * 0.8f).toInt()
        canvas.drawCircle(visual.x, visual.y, r2, ringPaint)
    }

    private fun drawDoubleTapRing(canvas: Canvas, visual: OverlayVisual.DoubleTapRing, progress: Float) {
        val alpha = ((1f - progress) * 255).toInt().coerceIn(0, 255)
        val r1 = 16f * density + 58f * density * progress
        val p2 = (progress - 0.18f).coerceIn(0f, 1f)
        val r2 = 14f * density + 48f * density * p2
        ringPaint.color = AMBER
        ringPaint.strokeWidth = 3f * density
        ringPaint.alpha = alpha
        canvas.drawCircle(visual.x, visual.y, r1, ringPaint)
        if (p2 > 0f) {
            ringPaint.color = BRAND_BLUE
            ringPaint.alpha = ((1f - p2) * 230).toInt().coerceIn(0, 255)
            canvas.drawCircle(visual.x, visual.y, r2, ringPaint)
        }
    }

    private fun drawPinchRing(canvas: Canvas, visual: OverlayVisual.PinchRing, progress: Float) {
        val alpha = ((1f - progress) * 255).toInt().coerceIn(0, 255)
        val maxSpan = visual.spanPx * 0.45f
        val start = if (visual.zoomIn) 22f * density else maxSpan
        val end = if (visual.zoomIn) maxSpan else 22f * density
        val dist = start + (end - start) * progress
        val dx = dist * 0.707f
        val dy = dist * 0.707f
        val p1x = visual.x - dx
        val p1y = visual.y + dy
        val p2x = visual.x + dx
        val p2y = visual.y - dy

        swipePaint.shader = null
        swipePaint.color = BRAND_BLUE
        swipePaint.strokeWidth = 3f * density
        swipePaint.alpha = (alpha * 0.75f).toInt()
        canvas.drawLine(p1x, p1y, p2x, p2y, swipePaint)

        fillGlowPaint.color = BRAND_BLUE
        fillGlowPaint.alpha = alpha
        canvas.drawCircle(p1x, p1y, 8f * density, fillGlowPaint)
        canvas.drawCircle(p2x, p2y, 8f * density, fillGlowPaint)

        ringPaint.color = AMBER
        ringPaint.strokeWidth = 2.2f * density
        ringPaint.alpha = alpha
        canvas.drawCircle(p1x, p1y, 16f * density, ringPaint)
        canvas.drawCircle(p2x, p2y, 16f * density, ringPaint)
    }

    private fun drawFreehandTrail(canvas: Canvas, visual: OverlayVisual.DrawTrail, progress: Float) {
        val strokes = visual.strokes.ifEmpty {
            if (visual.points.size >= 2) listOf(visual.points) else emptyList()
        }
        if (strokes.isEmpty()) return
        val alpha = ((1f - progress) * 255).toInt().coerceIn(0, 255)
        val totalSegments = strokes.sumOf { (it.size - 1).coerceAtLeast(0) }.coerceAtLeast(1)
        var segmentsBudget = ((totalSegments * (progress * 2.2f)).toInt()).coerceIn(1, totalSegments)

        swipePaint.shader = null
        swipePaint.color = AMBER
        swipePaint.strokeWidth = 4.2f * density
        swipePaint.alpha = alpha

        for (strokePts in strokes) {
            if (strokePts.size < 2 || segmentsBudget <= 0) continue
            val segsHere = strokePts.size - 1
            val drawSegs = segsHere.coerceAtMost(segmentsBudget)
            val path = Path().apply {
                moveTo(strokePts[0].x.toFloat(), strokePts[0].y.toFloat())
                for (i in 1..drawSegs) {
                    lineTo(strokePts[i].x.toFloat(), strokePts[i].y.toFloat())
                }
            }
            canvas.drawPath(path, swipePaint)
            segmentsBudget -= drawSegs
        }
    }

    private fun drawSwipeTrail(canvas: Canvas, visual: OverlayVisual.SwipeTrail, progress: Float) {
        val alpha = ((1f - progress) * 255).toInt().coerceIn(0, 255)
        val drawProgress = (progress * 2.2f).coerceAtMost(1f)
        val curX = visual.x1 + (visual.x2 - visual.x1) * drawProgress
        val curY = visual.y1 + (visual.y2 - visual.y1) * drawProgress

        swipePaint.strokeWidth = 5f * density
        swipePaint.shader = LinearGradient(
            visual.x1,
            visual.y1,
            curX,
            curY,
            Color.argb((alpha * 0.2f).toInt(), 56, 189, 248),
            Color.argb(alpha, 2, 132, 199),
            Shader.TileMode.CLAMP
        )
        canvas.drawLine(visual.x1, visual.y1, curX, curY, swipePaint)

        fillGlowPaint.color = BRAND_BLUE
        fillGlowPaint.alpha = alpha
        canvas.drawCircle(curX, curY, 7f * density, fillGlowPaint)

        drawArrowHead(canvas, visual.x1, visual.y1, curX, curY, 13f * density, BRAND_BLUE, alpha)
    }

    private fun drawGuideMarker(canvas: Canvas, visual: OverlayVisual.GuideMarker, progress: Float) {
        val fadeIn = (progress / 0.12f).coerceIn(0f, 1f)
        val fadeOut = ((1f - progress) / 0.22f).coerceIn(0f, 1f)
        val alpha = (fadeIn * fadeOut * 255).toInt().coerceIn(0, 255)
        val pulse = 1f + 0.08f * sin(progress * 18f)

        ringPaint.color = COBALT
        ringPaint.strokeWidth = 3.5f * density
        ringPaint.alpha = alpha

        when (visual.shape) {
            AnnotationShape.CIRCLE, AnnotationShape.RING -> {
                val radius = 34f * density * pulse
                fillGlowPaint.color = COBALT
                fillGlowPaint.alpha = (alpha * 0.18f).toInt()
                canvas.drawCircle(visual.x, visual.y, radius, fillGlowPaint)
                canvas.drawCircle(visual.x, visual.y, radius, ringPaint)
                if (visual.shape == AnnotationShape.RING) {
                    ringPaint.strokeWidth = 1.6f * density
                    canvas.drawCircle(visual.x, visual.y, radius * 1.32f, ringPaint)
                }
            }
            AnnotationShape.ARROW -> {
                val startX = (visual.x - 58f * density).coerceAtLeast(16f * density)
                val startY = (visual.y - 68f * density).coerceAtLeast(16f * density)
                swipePaint.shader = null
                swipePaint.color = BRAND_BLUE
                swipePaint.strokeWidth = 4f * density
                swipePaint.alpha = alpha
                canvas.drawLine(startX, startY, visual.x, visual.y, swipePaint)
                drawArrowHead(canvas, startX, startY, visual.x, visual.y, 15f * density, BRAND_BLUE, alpha)
            }
            AnnotationShape.LABEL -> {
                fillGlowPaint.color = BRAND_BLUE
                fillGlowPaint.alpha = alpha
                canvas.drawCircle(visual.x, visual.y, 6f * density, fillGlowPaint)
            }
        }

        if (visual.label.isNotBlank()) {
            drawLabelPill(canvas, visual.x, visual.y - 52f * density, visual.label, alpha)
        }
    }

    private fun drawLabelPill(canvas: Canvas, cx: Float, cy: Float, text: String, alpha: Int) {
        val padH = 12f * density
        val padV = 7f * density
        val textW = labelTextPaint.measureText(text)
        val fm = labelTextPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val pillW = textW + padH * 2f
        val pillH = textH + padV * 2f
        val left = (cx - pillW / 2f).coerceIn(12f * density, (width - pillW - 12f * density).coerceAtLeast(12f * density))
        val top = cy.coerceIn(28f * density, (height - pillH - 28f * density).coerceAtLeast(28f * density))
        val rect = RectF(left, top, left + pillW, top + pillH)
        val corner = pillH / 2f

        labelBgPaint.alpha = (alpha * 0.94f).toInt()
        labelBorderPaint.alpha = alpha
        labelTextPaint.alpha = alpha

        canvas.drawRoundRect(rect, corner, corner, labelBgPaint)
        canvas.drawRoundRect(rect, corner, corner, labelBorderPaint)
        canvas.drawText(text, left + padH, top + padV - fm.ascent, labelTextPaint)
    }

    private fun drawArrowHead(
        canvas: Canvas,
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        size: Float,
        color: Int,
        alpha: Int
    ) {
        val angle = atan2((toY - fromY).toDouble(), (toX - fromX).toDouble())
        val p1x = (toX - size * cos(angle - 0.5)).toFloat()
        val p1y = (toY - size * sin(angle - 0.5)).toFloat()
        val p2x = (toX - size * cos(angle + 0.5)).toFloat()
        val p2y = (toY - size * sin(angle + 0.5)).toFloat()
        val path = Path().apply {
            moveTo(toX, toY)
            lineTo(p1x, p1y)
            lineTo(p2x, p2y)
            close()
        }
        arrowPaint.color = color
        arrowPaint.alpha = alpha
        canvas.drawPath(path, arrowPaint)
    }

    companion object {
        private const val MAX_VISUALS = 16
        private val BRAND_BLUE = Color.rgb(2, 132, 199)
        private val COBALT = Color.rgb(3, 105, 161)
        private val AMBER = Color.rgb(217, 119, 6)
    }
}
