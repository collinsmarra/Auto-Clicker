package com.example.accessibility

import com.example.automation.AutomationConstants
import com.example.data.model.GestureCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureBuilderTest {

    @Test
    fun `normalizes tap gesture coordinates and hold duration`() {
        val normalized = GestureBuilder.normalize(
            GestureCommand.Tap(x = 120f, y = 450f, holdDurationMs = 50L)
        )

        assertFalse(normalized.isSwipe)
        assertEquals(120f, normalized.startX, 0.001f)
        assertEquals(450f, normalized.startY, 0.001f)
        assertEquals(50L, normalized.durationMs)
    }

    @Test
    fun `normalizes linear swipe gesture coordinates and duration`() {
        val normalized = GestureBuilder.normalize(
            GestureCommand.Swipe(
                startX = 200f,
                startY = 800f,
                endX = 200f,
                endY = 200f,
                swipeDurationMs = 300L
            )
        )

        assertTrue(normalized.isSwipe)
        assertEquals(200f, normalized.startX, 0.001f)
        assertEquals(800f, normalized.startY, 0.001f)
        assertEquals(200f, normalized.endX, 0.001f)
        assertEquals(200f, normalized.endY, 0.001f)
        assertEquals(300L, normalized.durationMs)
    }

    @Test
    fun `clamps negative coordinates and out-of-bounds duration to Android limits`() {
        val tooShort = GestureBuilder.normalize(
            GestureCommand.Tap(x = -15f, y = -20f, holdDurationMs = 0L)
        )
        assertEquals(0f, tooShort.startX, 0.001f)
        assertEquals(0f, tooShort.startY, 0.001f)
        assertEquals(AutomationConstants.MIN_GESTURE_DURATION_MS, tooShort.durationMs)

        val tooLong = GestureBuilder.normalize(
            GestureCommand.Tap(x = 10f, y = 10f, holdDurationMs = 120_000L)
        )
        assertEquals(AutomationConstants.MAX_GESTURE_DURATION_MS, tooLong.durationMs)
    }
}
