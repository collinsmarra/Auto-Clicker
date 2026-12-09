package com.example.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lightweight, non-touchable full-screen Canvas layer that draws directional connector lines
 * between Swipe Start and Swipe End markers.
 *
 * Zero animations and zero continuous redraws: invalidates ONLY when swipe handles move or change.
 */
class SwipeConnectorOverlayView(context: Context) : View(context) {

    data class SwipeLine(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float
    )

    private val density = resources.displayMetrics.density
    private var lines: List<SwipeLine> = emptyList()
    private val viewScreenOrigin = IntArray(2)

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(215, 56, 189, 248) // Electric cyan
        pathEffect = DashPathEffect(floatArrayOf(12f * density, 8f * density), 0f)
    }

    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(235, 255, 255, 255)
    }

    fun updateLines(newLines: List<SwipeLine>) {
        lines = newLines
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (lines.isEmpty()) return

        // Convert raw display coordinates into this overlay window's local coordinates.
        getLocationOnScreen(viewScreenOrigin)
        val offsetX = viewScreenOrigin[0].toFloat()
        val offsetY = viewScreenOrigin[1].toFloat()
        val arrowLength = 14f * density

        for (i in lines.indices) {
            val line = lines[i]
            val sx = line.startX - offsetX
            val sy = line.startY - offsetY
            val ex = line.endX - offsetX
            val ey = line.endY - offsetY

            canvas.drawLine(sx, sy, ex, ey, linePaint)

            // Draw subtle directional chevron near the midpoint so swipe direction is unmistakable.
            val midX = (sx + ex) / 2f
            val midY = (sy + ey) / 2f
            val angle = atan2((ey - sy).toDouble(), (ex - sx).toDouble())
            val leftWingAngle = angle + Math.toRadians(150.0)
            val rightWingAngle = angle - Math.toRadians(150.0)

            canvas.drawLine(
                midX,
                midY,
                midX + (arrowLength * cos(leftWingAngle)).toFloat(),
                midY + (arrowLength * sin(leftWingAngle)).toFloat(),
                arrowPaint
            )
            canvas.drawLine(
                midX,
                midY,
                midX + (arrowLength * cos(rightWingAngle)).toFloat(),
                midY + (arrowLength * sin(rightWingAngle)).toFloat(),
                arrowPaint
            )
        }
    }
}
