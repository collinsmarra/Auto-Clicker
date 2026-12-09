package com.example.overlay

import com.example.automation.AutomationConstants
import com.example.automation.ScriptValidator
import com.example.data.model.ActionType
import com.example.data.model.StopCondition
import com.example.data.model.ValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayTargetManagerTest {

    @Test
    fun `adds tap and swipe targets and builds valid sequential AutomationScript`() {
        val manager = OverlayTargetManager()

        val tap = manager.addTap(250f, 500f)
        val swipe = manager.addSwipe(100f, 800f, 100f, 200f)

        assertNotNull(tap)
        assertNotNull(swipe)
        assertEquals(2, manager.targetCount())

        val script = manager.buildScript(scriptId = "s1", scriptName = "Overlay Test")
        assertTrue(ScriptValidator.validate(script) is ValidationResult.Valid)
        assertEquals(2, script.actions.size)

        assertEquals(ActionType.TAP, script.actions[0].type)
        assertEquals(0, script.actions[0].orderIndex)
        assertEquals(250f, script.actions[0].startX, 0.001f)
        assertEquals(500f, script.actions[0].startY, 0.001f)

        assertEquals(ActionType.SWIPE, script.actions[1].type)
        assertEquals(1, script.actions[1].orderIndex)
        assertEquals(100f, script.actions[1].startX, 0.001f)
        assertEquals(800f, script.actions[1].startY, 0.001f)
        assertEquals(100f, script.actions[1].endX, 0.001f)
        assertEquals(200f, script.actions[1].endY, 0.001f)
    }

    @Test
    fun `updates target positions and per-target timing settings`() {
        val manager = OverlayTargetManager()
        val swipe = manager.addSwipe(50f, 60f, 70f, 80f)!!

        assertTrue(manager.updateStartPosition(swipe.id, 120f, 340f))
        assertTrue(manager.updateEndPosition(swipe.id, 560f, 780f))
        assertTrue(
            manager.updateTargetTiming(
                id = swipe.id,
                durationMs = 450L,
                delayAfterMs = 300L,
                timingVariationMs = 25L,
                coordinateVariationPx = 6f
            )
        )

        val updated = manager.findTarget(swipe.id)!!
        assertEquals(120f, updated.startX, 0.001f)
        assertEquals(340f, updated.startY, 0.001f)
        assertEquals(560f, updated.endX, 0.001f)
        assertEquals(780f, updated.endY, 0.001f)
        assertEquals(450L, updated.durationMs)
        assertEquals(300L, updated.delayAfterMs)
        assertEquals(25L, updated.timingVariationMs)
        assertEquals(6f, updated.coordinateVariationPx, 0.001f)
    }

    @Test
    fun `removing target re-indexes remaining actions cleanly`() {
        val manager = OverlayTargetManager()
        val first = manager.addTap(10f, 10f)!!
        val second = manager.addTap(20f, 20f)!!
        val third = manager.addTap(30f, 30f)!!

        assertEquals(second.id, manager.removeTargetById(second.id)?.id)
        val script = manager.buildScript()
        assertEquals(2, script.actions.size)
        assertEquals(first.id, script.actions[0].id)
        assertEquals(0, script.actions[0].orderIndex)
        assertEquals(third.id, script.actions[1].id)
        assertEquals(1, script.actions[1].orderIndex)

        assertEquals(third.id, manager.removeLastTarget()?.id)
        assertEquals(1, manager.targetCount())
    }

    @Test
    fun `applies global config updates including battery saver and stop conditions`() {
        val manager = OverlayTargetManager()
        manager.addTap(100f, 100f)

        manager.updateGlobalConfig(
            OverlayGlobalConfig(
                defaultIntervalMs = 150L,
                stopCondition = StopCondition.LOOP_COUNT,
                maxLoops = 25,
                maxDurationMs = 90_000L,
                batterySaverEnabled = true,
                stopOnScreenOff = true,
                lowBatteryStopEnabled = true,
                lowBatteryThresholdPercent = 20
            )
        )

        val script = manager.buildScript()
        assertEquals(150L, script.defaultIntervalMs)
        assertEquals(StopCondition.LOOP_COUNT, script.stopCondition)
        assertEquals(25, script.maxLoops)
        assertTrue(script.batterySaverEnabled)
        assertEquals(20, script.lowBatteryThresholdPercent)
    }

    @Test
    fun `enforces max target ceiling`() {
        val manager = OverlayTargetManager()
        repeat(AutomationConstants.MAX_ACTIONS_PER_SCRIPT) {
            assertNotNull(manager.addTap(10f, 10f))
        }
        assertNull(manager.addTap(10f, 10f))
        assertNull(manager.addSwipe(10f, 10f, 20f, 20f))
    }
}
