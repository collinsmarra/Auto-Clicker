package com.example.automation

import com.example.data.model.ActionType
import com.example.data.model.AutomationAction
import com.example.data.model.AutomationScript
import com.example.data.model.StopCondition
import com.example.data.model.ValidationResult

/**
 * Validates [AutomationScript] definitions before execution or external JSON import.
 */
object ScriptValidator {

    fun validate(script: AutomationScript): ValidationResult {
        val errors = mutableListOf<String>()

        if (script.id.isBlank()) {
            errors.add("Script ID must not be blank.")
        }

        if (script.name.isBlank()) {
            errors.add("Script name must not be blank.")
        }

        if (script.actions.isEmpty()) {
            errors.add("Script must contain at least one action.")
        } else if (script.actions.size > AutomationConstants.MAX_ACTIONS_PER_SCRIPT) {
            errors.add("Script exceeds maximum of ${AutomationConstants.MAX_ACTIONS_PER_SCRIPT} actions.")
        }

        if (script.defaultIntervalMs < 0L) {
            errors.add("Default interval must be non-negative.")
        }

        when (script.stopCondition) {
            StopCondition.LOOP_COUNT -> {
                if (script.maxLoops <= 0) {
                    errors.add("Loop count must be greater than zero when using LOOP_COUNT stop condition.")
                }
            }
            StopCondition.DURATION -> {
                if (script.maxDurationMs <= 0L) {
                    errors.add("Execution duration must be greater than zero when using DURATION stop condition.")
                }
            }
            StopCondition.INFINITE -> Unit
        }

        if (script.lowBatteryStopEnabled && script.lowBatteryThresholdPercent !in 1..100) {
            errors.add("Low-battery threshold must be between 1% and 100%.")
        }

        script.actions.forEachIndexed { index, action ->
            validateAction(action, index, errors)
        }

        return if (errors.isEmpty()) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid(errors)
        }
    }

    private fun validateAction(
        action: AutomationAction,
        index: Int,
        errors: MutableList<String>
    ) {
        val label = "Action #${index + 1}"

        if (action.id.isBlank()) {
            errors.add("$label has a blank ID.")
        }

        if (!action.startX.isFinite() || action.startX < 0f) {
            errors.add("$label has invalid startX (${action.startX}).")
        }
        if (!action.startY.isFinite() || action.startY < 0f) {
            errors.add("$label has invalid startY (${action.startY}).")
        }

        if (action.type == ActionType.SWIPE) {
            if (!action.endX.isFinite() || action.endX < 0f) {
                errors.add("$label has invalid endX (${action.endX}).")
            }
            if (!action.endY.isFinite() || action.endY < 0f) {
                errors.add("$label has invalid endY (${action.endY}).")
            }
        }

        if (action.durationMs < AutomationConstants.MIN_GESTURE_DURATION_MS ||
            action.durationMs > AutomationConstants.MAX_GESTURE_DURATION_MS
        ) {
            errors.add(
                "$label duration (${action.durationMs}ms) must be between " +
                    "${AutomationConstants.MIN_GESTURE_DURATION_MS}ms and " +
                    "${AutomationConstants.MAX_GESTURE_DURATION_MS}ms."
            )
        }

        if (action.delayAfterMs != null && action.delayAfterMs < 0L) {
            errors.add("$label delayAfterMs must be non-negative.")
        }

        if (action.timingVariationMs < 0L) {
            errors.add("$label timingVariationMs must be non-negative.")
        }

        if (!action.coordinateVariationPx.isFinite() || action.coordinateVariationPx < 0f) {
            errors.add("$label coordinateVariationPx must be finite and non-negative.")
        }
    }
}
