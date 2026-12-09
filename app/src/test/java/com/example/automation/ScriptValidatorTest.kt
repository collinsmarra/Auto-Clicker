package com.example.automation

import com.example.data.model.ActionType
import com.example.data.model.AutomationAction
import com.example.data.model.AutomationScript
import com.example.data.model.StopCondition
import com.example.data.model.ValidationResult
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptValidatorTest {

    private fun validTap() = AutomationAction(
        id = "a1",
        orderIndex = 0,
        type = ActionType.TAP,
        startX = 240f,
        startY = 640f,
        durationMs = 40L,
        delayAfterMs = 100L
    )

    private fun validScript() = AutomationScript(
        id = "s1",
        name = "Valid Script",
        actions = listOf(validTap()),
        defaultIntervalMs = 100L,
        stopCondition = StopCondition.INFINITE
    )

    @Test
    fun `valid script passes validation`() {
        assertTrue(ScriptValidator.validate(validScript()) is ValidationResult.Valid)
    }

    @Test
    fun `empty action list fails validation`() {
        val result = ScriptValidator.validate(validScript().copy(actions = emptyList()))
        assertTrue(result is ValidationResult.Invalid)
    }

    @Test
    fun `negative coordinates fail validation`() {
        val badTap = validTap().copy(startX = -5f)
        val result = ScriptValidator.validate(validScript().copy(actions = listOf(badTap)))
        assertTrue(result is ValidationResult.Invalid)
    }

    @Test
    fun `excessive gesture duration fails validation`() {
        val badTap = validTap().copy(durationMs = AutomationConstants.MAX_GESTURE_DURATION_MS + 1L)
        val result = ScriptValidator.validate(validScript().copy(actions = listOf(badTap)))
        assertTrue(result is ValidationResult.Invalid)
    }

    @Test
    fun `non-positive loop count fails when stop condition is LOOP_COUNT`() {
        val script = validScript().copy(stopCondition = StopCondition.LOOP_COUNT, maxLoops = 0)
        assertTrue(ScriptValidator.validate(script) is ValidationResult.Invalid)
    }

    @Test
    fun `non-positive maxDurationMs fails when stop condition is DURATION`() {
        val script = validScript().copy(stopCondition = StopCondition.DURATION, maxDurationMs = 0L)
        assertTrue(ScriptValidator.validate(script) is ValidationResult.Invalid)
    }

    @Test
    fun `out-of-range low battery threshold fails when enabled`() {
        val script = validScript().copy(lowBatteryStopEnabled = true, lowBatteryThresholdPercent = 0)
        assertTrue(ScriptValidator.validate(script) is ValidationResult.Invalid)
    }
}
