package com.example.accessibility

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import com.example.automation.AutomationConstants
import com.example.data.model.GestureCommand

/**
 * Pure normalized geometry produced prior to creating an Android [GestureDescription].
 * Separated so coordinate and duration clamping can be unit-tested on the JVM without Android SDK runtime.
 */
data class NormalizedGesture(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val durationMs: Long,
    val isSwipe: Boolean
)

/**
 * Translates platform-independent [GestureCommand] instances into Android [GestureDescription]
 * objects suitable for [android.accessibilityservice.AccessibilityService.dispatchGesture].
 *
 * Compatible with Android 7.0 (API 24) and above.
 */
object GestureBuilder {

    fun normalize(
        command: GestureCommand,
        maxSystemDurationMs: Long = AutomationConstants.MAX_GESTURE_DURATION_MS
    ): NormalizedGesture {
        val maxDuration = maxSystemDurationMs
            .coerceAtMost(AutomationConstants.MAX_GESTURE_DURATION_MS)
            .coerceAtLeast(AutomationConstants.MIN_GESTURE_DURATION_MS)

        return when (command) {
            is GestureCommand.Tap -> {
                val x = command.x.coerceAtLeast(0f)
                val y = command.y.coerceAtLeast(0f)
                NormalizedGesture(
                    startX = x,
                    startY = y,
                    endX = x,
                    endY = y,
                    durationMs = command.holdDurationMs.coerceIn(
                        AutomationConstants.MIN_GESTURE_DURATION_MS,
                        maxDuration
                    ),
                    isSwipe = false
                )
            }

            is GestureCommand.Swipe -> {
                NormalizedGesture(
                    startX = command.startX.coerceAtLeast(0f),
                    startY = command.startY.coerceAtLeast(0f),
                    endX = command.endX.coerceAtLeast(0f),
                    endY = command.endY.coerceAtLeast(0f),
                    durationMs = command.swipeDurationMs.coerceIn(
                        AutomationConstants.MIN_GESTURE_DURATION_MS,
                        maxDuration
                    ),
                    isSwipe = true
                )
            }
        }
    }

    fun build(command: GestureCommand): GestureDescription {
        val normalized = normalize(command, GestureDescription.getMaxGestureDuration())
        val path = Path().apply {
            moveTo(normalized.startX, normalized.startY)
            if (normalized.isSwipe) {
                lineTo(normalized.endX, normalized.endY)
            }
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, normalized.durationMs)
        return GestureDescription.Builder()
            .addStroke(stroke)
            .build()
    }
}
