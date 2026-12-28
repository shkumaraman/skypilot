package com.example.vision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Enhances outbound vision frames ONLY for photo/video editing tasks (never drawn on the user's screen).
 * Draws a crisp 0..1000 normalized coordinate ruler grid with subtle ticks and high-contrast edge labels
 * so vision LLMs can accurately estimate crop corner handles, sliders, and timeline playhead coordinates.
 */
object EditingFrameEnhancer {

    const val EDITING_MAX_EDGE = 1080
    const val EDITING_JPEG_QUALITY = 84

    data class GridLineSpec(
        val normPos: Int,
        val isMajor: Boolean,
        val isCenter: Boolean
    )

    fun gridLineSpecs(): List<GridLineSpec> {
        return (100..900 step 100).map { norm ->
            GridLineSpec(
                normPos = norm,
                isMajor = norm % 200 == 0,
                isCenter = norm == 500
            )
        }
    }

    fun computeTargetDimensions(rawWidth: Int, rawHeight: Int, maxEdge: Int): Pair<Int, Int> {
        val safeW = rawWidth.coerceAtLeast(1)
        val safeH = rawHeight.coerceAtLeast(1)
        val longest = max(safeW, safeH)
        if (longest <= maxEdge) return safeW to safeH
        val scale = maxEdge.toFloat() / longest.toFloat()
        return (safeW * scale).toInt().coerceAtLeast(160) to (safeH * scale).toInt().coerceAtLeast(160)
    }

    fun annotateWithCoordinateGrid(
        base64Jpeg: String,
        screenWidth: Int,
        screenHeight: Int
    ): String {
        if (base64Jpeg.isBlank()) return base64Jpeg
        var decoded: Bitmap? = null
        var mutable: Bitmap? = null
        return try {
            val bytes = Base64.decode(base64Jpeg, Base64.DEFAULT)
            decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return base64Jpeg
            mutable = if (decoded.isMutable && decoded.config == Bitmap.Config.ARGB_8888) {
                decoded
            } else {
                decoded.copy(Bitmap.Config.ARGB_8888, true) ?: return base64Jpeg
            }
            if (mutable !== decoded) {
                decoded.recycle()
                decoded = null
            }

            drawNormalizedGrid(mutable, screenWidth, screenHeight)

            val out = ByteArrayOutputStream()
            mutable.compress(Bitmap.CompressFormat.JPEG, EDITING_JPEG_QUALITY, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (_: Exception) {
            base64Jpeg
        } finally {
            if (mutable != null && mutable !== decoded) {
                mutable.recycle()
            }
            decoded?.recycle()
        }
    }

    private fun drawNormalizedGrid(
        bitmap: Bitmap,
        screenWidth: Int,
        screenHeight: Int
    ) {
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val minDim = min(w, h).coerceAtLeast(1f)
        val canvas = Canvas(bitmap)

        val majorStroke = (minDim * 0.0022f).coerceIn(1.2f, 2.4f)
        val minorStroke = (minDim * 0.0014f).coerceIn(0.8f, 1.6f)
        val dashLen = (minDim * 0.012f).coerceIn(6f, 14f)

        val majorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, 0, 229, 255)
            strokeWidth = majorStroke
            style = Paint.Style.STROKE
        }
        val minorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(72, 255, 255, 255)
            strokeWidth = minorStroke
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(dashLen, dashLen), 0f)
        }
        val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(145, 255, 214, 0)
            strokeWidth = majorStroke
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(dashLen * 1.2f, dashLen * 0.8f), 0f)
        }

        val textSize = (minDim * 0.025f).coerceIn(13f, 24f)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 16, 20, 26)
            style = Paint.Style.FILL
        }

        val fm = textPaint.fontMetrics
        val badgePadX = textSize * 0.35f
        val badgePadY = textSize * 0.16f
        val badgeHeight = (fm.descent - fm.ascent) + badgePadY * 2f

        for (spec in gridLineSpecs()) {
            val frac = spec.normPos / 1000f
            val x = w * frac
            val y = h * frac
            val paint = when {
                spec.isCenter -> centerPaint
                spec.isMajor -> majorPaint
                else -> minorPaint
            }

            canvas.drawLine(x, 0f, x, h, paint)
            canvas.drawLine(0f, y, w, y, paint)

            if (spec.isMajor || spec.isCenter) {
                val xPxLabel = if (screenWidth > 0) (screenWidth * frac).toInt().toString() else spec.normPos.toString()
                val yPxLabel = if (screenHeight > 0) (screenHeight * frac).toInt().toString() else spec.normPos.toString()

                drawBadgeLabel(canvas, xPxLabel, x, badgePadY * 2f, textPaint, badgePaint, fm, badgePadX, badgePadY, badgeHeight, w, h, centerX = true)
                drawBadgeLabel(canvas, yPxLabel, badgePadX * 1.2f, y - badgeHeight / 2f, textPaint, badgePaint, fm, badgePadX, badgePadY, badgeHeight, w, h, centerX = false)
            }
        }
    }

    private fun drawBadgeLabel(
        canvas: Canvas,
        label: String,
        anchorX: Float,
        anchorY: Float,
        textPaint: Paint,
        badgePaint: Paint,
        fm: Paint.FontMetrics,
        padX: Float,
        padY: Float,
        badgeHeight: Float,
        canvasW: Float,
        canvasH: Float,
        centerX: Boolean
    ) {
        val textW = textPaint.measureText(label)
        val badgeW = textW + padX * 2f
        val rawLeft = if (centerX) anchorX - badgeW / 2f else anchorX
        val left = rawLeft.coerceIn(2f, (canvasW - badgeW - 2f).coerceAtLeast(2f))
        val top = anchorY.coerceIn(2f, (canvasH - badgeHeight - 2f).coerceAtLeast(2f))
        val rect = RectF(left, top, left + badgeW, top + badgeHeight)
        val radius = badgeHeight * 0.25f
        canvas.drawRoundRect(rect, radius, radius, badgePaint)
        canvas.drawText(label, left + padX, top + padY - fm.ascent, textPaint)
    }
}
