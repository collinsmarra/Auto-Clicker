package com.example.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * Visual role of a circular marker rendered on screen.
 */
enum class MarkerRole {
    TAP,
    SWIPE_START,
    SWIPE_END
}

/**
 * Lightweight, single-View circular numbered target marker with zero child ViewGroups.
 *
 * Supports smooth dragging and tap-to-configure without unnecessary allocations during draw.
 */
class TargetMarkerView(
    context: Context,
    val targetId: String,
    val role: MarkerRole,
    initialLabel: String
) : View(context) {

    var label: String = initialLabel
        set(value) {
            if (field != value) {
                field = value
                contentDescription = buildContentDescription(value)
                invalidate()
            }
        }

    var onDragDelta: ((dx: Float, dy: Float) -> Unit)? = null
    var onDragFinished: (() -> Unit)? = null
    var onMarkerClicked: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = when (role) {
            MarkerRole.TAP -> Color.argb(145, 2, 132, 199)       // Translucent cyan
            MarkerRole.SWIPE_START -> Color.argb(165, 5, 150, 105) // Translucent emerald
            MarkerRole.SWIPE_END -> Color.argb(165, 217, 119, 6)   // Translucent amber
        }
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = Color.WHITE
    }

    private val centerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(220, 255, 255, 255)
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 13f * density
        isFakeBoldText = true
    }

    private var downRawX: Float = 0f
    private var downRawY: Float = 0f
    private var lastRawX: Float = 0f
    private var lastRawY: Float = 0f
    private var dragging: Boolean = false

    private val screenLoc = IntArray(2)

    init {
        contentDescription = buildContentDescription(initialLabel)
    }

    /**
     * Returns the exact screen center coordinates (in raw display pixels matching dispatchGesture).
     */
    fun getScreenCenter(outPoint: FloatArray) {
        getLocationOnScreen(screenLoc)
        outPoint[0] = screenLoc[0] + width / 2f
        outPoint[1] = screenLoc[1] + height / 2f
    }

    fun setExecutionPassthroughStyle(passthrough: Boolean) {
        alpha = if (passthrough) 0.45f else 1.0f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = (minOf(width, height) / 2f) - ringPaint.strokeWidth

        canvas.drawCircle(cx, cy, radius, fillPaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)

        // Subtle crosshair dot at bottom-center / exact center reference
        canvas.drawCircle(cx, cy, 2f * density, centerDotPaint)

        val textBaseline = cy - ((textPaint.descent() + textPaint.ascent()) / 2f)
        canvas.drawText(label, cx, textBaseline, textPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                dragging = false
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - lastRawX
                val dy = event.rawY - lastRawY
                if (!dragging) {
                    val totalDx = abs(event.rawX - downRawX)
                    val totalDy = abs(event.rawY - downRawY)
                    if (totalDx > touchSlop || totalDy > touchSlop) {
                        dragging = true
                    }
                }
                if (dragging) {
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    onDragDelta?.invoke(dx, dy)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    onDragFinished?.invoke()
                } else {
                    onMarkerClicked?.invoke()
                }
                dragging = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    onDragFinished?.invoke()
                }
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun buildContentDescription(currentLabel: String): String {
        return when (role) {
            MarkerRole.TAP -> "Tap target $currentLabel"
            MarkerRole.SWIPE_START -> "Swipe start handle $currentLabel"
            MarkerRole.SWIPE_END -> "Swipe end handle $currentLabel"
        }
    }
}
