package com.example.data.model

import com.squareup.moshi.JsonClass

/**
 * Type of user-configured gesture action.
 */
enum class ActionType {
    TAP,
    SWIPE
}

/**
 * Stop rule governing when an automation session terminates automatically.
 */
enum class StopCondition {
    /** Run until manually stopped or interrupted by safety triggers. */
    INFINITE,

    /** Stop after completing [AutomationScript.maxLoops] full passes of all actions. */
    LOOP_COUNT,

    /** Stop after [AutomationScript.maxDurationMs] of active (unpaused) execution time. */
    DURATION
}

/**
 * Explicit reason why an automation session stopped.
 */
enum class StopReason {
    USER_STOPPED,
    LOOP_LIMIT_REACHED,
    TIMER_EXPIRED,
    SCREEN_OFF,
    LOW_BATTERY,
    ACCESSIBILITY_DISABLED,
    GESTURE_DISPATCH_FAILED,
    INVALID_SCRIPT
}

/**
 * A single user-configured tap or linear swipe step inside an [AutomationScript].
 *
 * Coordinates are stored in screen pixels matching Android's display coordinate space.
 */
@JsonClass(generateAdapter = true)
data class AutomationAction(
    val id: String,
    val orderIndex: Int,
    val type: ActionType,
    val startX: Float,
    val startY: Float,
    val endX: Float = startX,
    val endY: Float = startY,
    /** Tap hold duration for [ActionType.TAP] or travel duration for [ActionType.SWIPE], in ms. */
    val durationMs: Long,
    /**
     * Optional per-action delay after this action completes, in ms.
     * When null, [AutomationScript.defaultIntervalMs] is used.
     */
    val delayAfterMs: Long? = null,
    /** Optional random timing jitter applied as +/- [timingVariationMs] when not in battery saver mode. */
    val timingVariationMs: Long = 0L,
    /** Optional random coordinate jitter applied as +/- [coordinateVariationPx] when not in battery saver mode. */
    val coordinateVariationPx: Float = 0f
)

/**
 * Complete configuration for a repeatable automation sequence.
 */
@JsonClass(generateAdapter = true)
data class AutomationScript(
    val id: String,
    val name: String,
    val actions: List<AutomationAction>,
    val defaultIntervalMs: Long = 100L,
    val stopCondition: StopCondition = StopCondition.INFINITE,
    val maxLoops: Int = 1,
    val maxDurationMs: Long = 0L,
    val batterySaverEnabled: Boolean = false,
    val stopOnScreenOff: Boolean = true,
    val lowBatteryStopEnabled: Boolean = true,
    val lowBatteryThresholdPercent: Int = 15,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

/**
 * Observable lifecycle state of the automation scheduler.
 */
sealed class AutomationState {
    data object Idle : AutomationState()

    data class Running(
        val scriptId: String,
        val scriptName: String,
        val currentActionIndex: Int,
        val totalActions: Int,
        val completedLoops: Int,
        val completedActions: Long,
        val elapsedMs: Long
    ) : AutomationState()

    data class Paused(
        val scriptId: String,
        val scriptName: String,
        val currentActionIndex: Int,
        val totalActions: Int,
        val completedLoops: Int,
        val completedActions: Long,
        val elapsedMs: Long
    ) : AutomationState()

    data class Stopped(
        val scriptId: String,
        val reason: StopReason,
        val completedLoops: Int,
        val completedActions: Long,
        val elapsedMs: Long
    ) : AutomationState()

    data class Error(
        val scriptId: String?,
        val message: String,
        val reason: StopReason
    ) : AutomationState()
}

/**
 * Concrete low-level gesture command sent to the AccessibilityService dispatcher.
 */
sealed class GestureCommand {
    data class Tap(
        val x: Float,
        val y: Float,
        val holdDurationMs: Long
    ) : GestureCommand()

    data class Swipe(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val swipeDurationMs: Long
    ) : GestureCommand()
}

/**
 * Result returned by the gesture dispatcher after Android processes (or rejects) a gesture.
 */
sealed class GestureResult {
    data object Completed : GestureResult()
    data object Cancelled : GestureResult()
    data class Failed(val reason: String) : GestureResult()
}

/**
 * Outcome of validating an [AutomationScript] before execution or import.
 */
sealed class ValidationResult {
    data object Valid : ValidationResult()
    data class Invalid(val errors: List<String>) : ValidationResult()
}
