package com.example.automation

import com.example.data.model.ActionType
import com.example.data.model.AutomationAction
import com.example.data.model.AutomationScript
import com.example.data.model.AutomationState
import com.example.data.model.GestureCommand
import com.example.data.model.GestureResult
import com.example.data.model.StopCondition
import com.example.data.model.StopReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutomationSchedulerTest {

    private data class RecordedGesture(
        val timestampMs: Long,
        val command: GestureCommand
    )

    private fun tapAction(
        id: String = "tap_1",
        orderIndex: Int = 0,
        x: Float = 100f,
        y: Float = 200f,
        holdMs: Long = 40L,
        delayAfterMs: Long? = null,
        timingVariationMs: Long = 0L,
        coordinateVariationPx: Float = 0f
    ) = AutomationAction(
        id = id,
        orderIndex = orderIndex,
        type = ActionType.TAP,
        startX = x,
        startY = y,
        durationMs = holdMs,
        delayAfterMs = delayAfterMs,
        timingVariationMs = timingVariationMs,
        coordinateVariationPx = coordinateVariationPx
    )

    private fun swipeAction(
        id: String = "swipe_1",
        orderIndex: Int = 1,
        startX: Float = 100f,
        startY: Float = 500f,
        endX: Float = 100f,
        endY: Float = 150f,
        durationMs: Long = 250L,
        delayAfterMs: Long? = null
    ) = AutomationAction(
        id = id,
        orderIndex = orderIndex,
        type = ActionType.SWIPE,
        startX = startX,
        startY = startY,
        endX = endX,
        endY = endY,
        durationMs = durationMs,
        delayAfterMs = delayAfterMs
    )

    @Test
    fun `executes tap and swipe sequentially by orderIndex and respects loop count`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val recorded = mutableListOf<RecordedGesture>()

        val scheduler = AutomationScheduler(
            gestureDispatcher = GestureDispatcher { command ->
                recorded.add(RecordedGesture(testScheduler.currentTime, command))
                GestureResult.Completed
            },
            dispatcher = dispatcher,
            timeProvider = TimeProvider { testScheduler.currentTime },
            randomSource = RandomSource { 0.0 }
        )

        // Intentionally supply actions out of order to verify orderIndex sorting.
        val script = AutomationScript(
            id = "script_seq",
            name = "Sequential Tap and Swipe",
            actions = listOf(
                swipeAction(id = "second", orderIndex = 1, delayAfterMs = 200L),
                tapAction(id = "first", orderIndex = 0, x = 50f, y = 60f, holdMs = 35L, delayAfterMs = 150L)
            ),
            stopCondition = StopCondition.LOOP_COUNT,
            maxLoops = 2
        )

        assertTrue(scheduler.start(script))
        advanceUntilIdle()

        assertEquals(4, recorded.size)
        assertEquals(GestureCommand.Tap(50f, 60f, 35L), recorded[0].command)
        assertEquals(GestureCommand.Swipe(100f, 500f, 100f, 150f, 250L), recorded[1].command)
        assertEquals(GestureCommand.Tap(50f, 60f, 35L), recorded[2].command)
        assertEquals(GestureCommand.Swipe(100f, 500f, 100f, 150f, 250L), recorded[3].command)

        // Verify per-action intervals: 0ms -> +150ms -> +200ms -> +150ms
        assertEquals(0L, recorded[0].timestampMs)
        assertEquals(150L, recorded[1].timestampMs)
        assertEquals(350L, recorded[2].timestampMs)
        assertEquals(500L, recorded[3].timestampMs)

        val finalState = scheduler.state.value
        assertTrue(finalState is AutomationState.Stopped)
        finalState as AutomationState.Stopped
        assertEquals(StopReason.LOOP_LIMIT_REACHED, finalState.reason)
        assertEquals(2, finalState.completedLoops)
        assertEquals(4L, finalState.completedActions)

        scheduler.destroy()
    }

    @Test
    fun `falls back to script defaultIntervalMs when action delayAfterMs is null`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val timestamps = mutableListOf<Long>()

        val scheduler = AutomationScheduler(
            gestureDispatcher = GestureDispatcher {
                timestamps.add(testScheduler.currentTime)
                GestureResult.Completed
            },
            dispatcher = dispatcher,
            timeProvider = TimeProvider { testScheduler.currentTime },
            randomSource = RandomSource { 0.0 }
        )

        val script = AutomationScript(
            id = "script_default_interval",
            name = "Default Interval",
            actions = listOf(tapAction(delayAfterMs = null)),
            defaultIntervalMs = 250L,
            stopCondition = StopCondition.LOOP_COUNT,
            maxLoops = 3
        )

        assertTrue(scheduler.start(script))
        advanceUntilIdle()

        assertEquals(listOf(0L, 250L, 500L), timestamps)
        scheduler.destroy()
    }

    @Test
    fun `stops automatically when global execution timer expires`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val recorded = mutableListOf<RecordedGesture>()

        val scheduler = AutomationScheduler(
            gestureDispatcher = GestureDispatcher { command ->
                recorded.add(RecordedGesture(testScheduler.currentTime, command))
                GestureResult.Completed
            },
            dispatcher = dispatcher,
            timeProvider = TimeProvider { testScheduler.currentTime },
            randomSource = RandomSource { 0.0 }
        )

        val script = AutomationScript(
            id = "script_timer",
            name = "Timed Run",
            actions = listOf(tapAction(delayAfterMs = 100L)),
            stopCondition = StopCondition.DURATION,
            maxDurationMs = 350L
        )

        assertTrue(scheduler.start(script))
        advanceUntilIdle()

        // Taps at 0, 100, 200, 300; timer expires at 350ms before tap at 400ms.
        assertEquals(4, recorded.size)
        val finalState = scheduler.state.value
        assertTrue(finalState is AutomationState.Stopped)
        assertEquals(StopReason.TIMER_EXPIRED, (finalState as AutomationState.Stopped).reason)

        scheduler.destroy()
    }

    @Test
    fun `pause halts execution and timer budget until resumed`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val timestamps = mutableListOf<Long>()

        val scheduler = AutomationScheduler(
            gestureDispatcher = GestureDispatcher {
                timestamps.add(testScheduler.currentTime)
                GestureResult.Completed
            },
            dispatcher = dispatcher,
            timeProvider = TimeProvider { testScheduler.currentTime },
            randomSource = RandomSource { 0.0 }
        )

        val script = AutomationScript(
            id = "script_pause",
            name = "Pause Resume Test",
            actions = listOf(tapAction(delayAfterMs = 100L)),
            stopCondition = StopCondition.DURATION,
            maxDurationMs = 250L
        )

        assertTrue(scheduler.start(script))
        // Advance 150ms: taps at 0ms and 100ms, currently halfway through 100ms->200ms delay.
        advanceTimeBy(150L)
        runCurrent()
        assertEquals(listOf(0L, 100L), timestamps)

        // Pause for 1,000ms: no gestures should fire and timer should not expire.
        assertTrue(scheduler.pause())
        assertTrue(scheduler.state.value is AutomationState.Paused)
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(listOf(0L, 100L), timestamps)
        assertTrue(scheduler.state.value is AutomationState.Paused)

        // Resume: remaining delay (50ms) fires tap at 1200ms, timer expires at 1250ms (250ms active total).
        assertTrue(scheduler.resume())
        advanceUntilIdle()

        assertEquals(listOf(0L, 100L, 1200L), timestamps)
        val finalState = scheduler.state.value
        assertTrue(finalState is AutomationState.Stopped)
        finalState as AutomationState.Stopped
        assertEquals(StopReason.TIMER_EXPIRED, finalState.reason)
        assertEquals(250L, finalState.elapsedMs)

        scheduler.destroy()
    }

    @Test
    fun `stop immediately cancels infinite execution and prevents further gestures`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var count = 0

        val scheduler = AutomationScheduler(
            gestureDispatcher = GestureDispatcher {
                count++
                GestureResult.Completed
            },
            dispatcher = dispatcher,
            timeProvider = TimeProvider { testScheduler.currentTime },
            randomSource = RandomSource { 0.0 }
        )

        val script = AutomationScript(
            id = "script_infinite",
            name = "Infinite Tap",
            actions = listOf(tapAction(delayAfterMs = 100L)),
            stopCondition = StopCondition.INFINITE
        )

        assertTrue(scheduler.start(script))
        advanceTimeBy(250L)
        runCurrent()
        assertEquals(3, count)

        scheduler.stop(StopReason.USER_STOPPED)
        advanceTimeBy(1_000L)
        runCurrent()

        assertEquals(3, count)
        val finalState = scheduler.state.value
        assertTrue(finalState is AutomationState.Stopped)
        assertEquals(StopReason.USER_STOPPED, (finalState as AutomationState.Stopped).reason)

        scheduler.destroy()
    }

    @Test
    fun `rejects invalid script and reports Error state without dispatching gestures`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var dispatched = false

        val scheduler = AutomationScheduler(
            gestureDispatcher = GestureDispatcher {
                dispatched = true
                GestureResult.Completed
            },
            dispatcher = dispatcher,
            timeProvider = TimeProvider { testScheduler.currentTime }
        )

        val invalidScript = AutomationScript(
            id = "bad_script",
            name = "Empty Script",
            actions = emptyList()
        )

        assertFalse(scheduler.start(invalidScript))
        advanceUntilIdle()

        assertFalse(dispatched)
        val state = scheduler.state.value
        assertTrue(state is AutomationState.Error)
        assertEquals(StopReason.INVALID_SCRIPT, (state as AutomationState.Error).reason)

        scheduler.destroy()
    }

    @Test
    fun `enforces standard minimum interval floor when configured interval is zero`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val timestamps = mutableListOf<Long>()

        val scheduler = AutomationScheduler(
            gestureDispatcher = GestureDispatcher {
                timestamps.add(testScheduler.currentTime)
                GestureResult.Completed
            },
            dispatcher = dispatcher,
            timeProvider = TimeProvider { testScheduler.currentTime },
            randomSource = RandomSource { 0.0 }
        )

        val script = AutomationScript(
            id = "min_interval_script",
            name = "Zero Interval",
            actions = listOf(tapAction(delayAfterMs = 0L)),
            stopCondition = StopCondition.LOOP_COUNT,
            maxLoops = 3,
            batterySaverEnabled = false
        )

        assertTrue(scheduler.start(script))
        advanceUntilIdle()

        val minFloor = AutomationConstants.DEFAULT_MIN_INTERVAL_MS
        assertEquals(listOf(0L, minFloor, minFloor * 2), timestamps)
        scheduler.destroy()
    }

    @Test
    fun `battery saver mode enforces 100ms minimum interval and disables jitter`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val recorded = mutableListOf<RecordedGesture>()

        val scheduler = AutomationScheduler(
            gestureDispatcher = GestureDispatcher { command ->
                recorded.add(RecordedGesture(testScheduler.currentTime, command))
                GestureResult.Completed
            },
            dispatcher = dispatcher,
            timeProvider = TimeProvider { testScheduler.currentTime },
            // Non-zero random source verifies jitter is suppressed in battery saver mode.
            randomSource = RandomSource { 1.0 }
        )

        val script = AutomationScript(
            id = "battery_saver_script",
            name = "Battery Saver",
            actions = listOf(
                tapAction(
                    x = 300f,
                    y = 400f,
                    delayAfterMs = 25L,
                    timingVariationMs = 50L,
                    coordinateVariationPx = 20f
                )
            ),
            stopCondition = StopCondition.LOOP_COUNT,
            maxLoops = 3,
            batterySaverEnabled = true
        )

        assertTrue(scheduler.start(script))
        advanceUntilIdle()

        assertEquals(listOf(0L, 100L, 200L), recorded.map { it.timestampMs })
        recorded.forEach { entry ->
            val tap = entry.command as GestureCommand.Tap
            assertEquals(300f, tap.x, 0.001f)
            assertEquals(400f, tap.y, 0.001f)
        }
        scheduler.destroy()
    }

    @Test
    fun `applies timing and coordinate variation when battery saver is disabled`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val recorded = mutableListOf<RecordedGesture>()

        val scheduler = AutomationScheduler(
            gestureDispatcher = GestureDispatcher { command ->
                recorded.add(RecordedGesture(testScheduler.currentTime, command))
                GestureResult.Completed
            },
            dispatcher = dispatcher,
            timeProvider = TimeProvider { testScheduler.currentTime },
            randomSource = RandomSource { 0.5 }
        )

        val script = AutomationScript(
            id = "variation_script",
            name = "Jitter Enabled",
            actions = listOf(
                tapAction(
                    x = 100f,
                    y = 200f,
                    delayAfterMs = 100L,
                    timingVariationMs = 40L,
                    coordinateVariationPx = 10f
                )
            ),
            stopCondition = StopCondition.LOOP_COUNT,
            maxLoops = 2,
            batterySaverEnabled = false
        )

        assertTrue(scheduler.start(script))
        advanceUntilIdle()

        assertEquals(2, recorded.size)
        // +0.5 * 40ms = +20ms => 120ms delay
        assertEquals(0L, recorded[0].timestampMs)
        assertEquals(120L, recorded[1].timestampMs)
        // +0.5 * 10px = +5px
        val firstTap = recorded[0].command as GestureCommand.Tap
        assertEquals(105f, firstTap.x, 0.001f)
        assertEquals(205f, firstTap.y, 0.001f)

        scheduler.destroy()
    }

    @Test
    fun `prevents duplicate concurrent scheduler instances`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var dispatches = 0

        val scheduler = AutomationScheduler(
            gestureDispatcher = GestureDispatcher {
                dispatches++
                GestureResult.Completed
            },
            dispatcher = dispatcher,
            timeProvider = TimeProvider { testScheduler.currentTime }
        )

        val script = AutomationScript(
            id = "dup_test",
            name = "Single Instance",
            actions = listOf(tapAction(delayAfterMs = 100L)),
            stopCondition = StopCondition.INFINITE
        )

        assertTrue(scheduler.start(script))
        assertFalse(scheduler.start(script))

        advanceTimeBy(150L)
        runCurrent()
        // Only taps at 0ms and 100ms from the single active instance.
        assertEquals(2, dispatches)

        scheduler.destroy()
    }

    @Test
    fun `stops safely on gesture dispatch failure`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)

        val scheduler = AutomationScheduler(
            gestureDispatcher = GestureDispatcher {
                GestureResult.Failed("Service disconnected")
            },
            dispatcher = dispatcher,
            timeProvider = TimeProvider { testScheduler.currentTime }
        )

        val script = AutomationScript(
            id = "fail_script",
            name = "Dispatch Failure",
            actions = listOf(tapAction(delayAfterMs = 100L)),
            stopCondition = StopCondition.INFINITE
        )

        assertTrue(scheduler.start(script))
        advanceUntilIdle()

        val state = scheduler.state.value
        assertTrue(state is AutomationState.Stopped)
        assertEquals(StopReason.GESTURE_DISPATCH_FAILED, (state as AutomationState.Stopped).reason)

        scheduler.destroy()
    }

    @Test
    fun `stops safely after consecutive cancelled gestures reach threshold`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var attempts = 0

        val scheduler = AutomationScheduler(
            gestureDispatcher = GestureDispatcher {
                attempts++
                GestureResult.Cancelled
            },
            dispatcher = dispatcher,
            timeProvider = TimeProvider { testScheduler.currentTime }
        )

        val script = AutomationScript(
            id = "cancelled_script",
            name = "Cancelled Threshold",
            actions = listOf(tapAction(delayAfterMs = 50L)),
            stopCondition = StopCondition.INFINITE
        )

        assertTrue(scheduler.start(script))
        advanceUntilIdle()

        assertEquals(AutomationConstants.MAX_CONSECUTIVE_CANCELLED_GESTURES, attempts)
        val state = scheduler.state.value
        assertTrue(state is AutomationState.Stopped)
        assertEquals(StopReason.GESTURE_DISPATCH_FAILED, (state as AutomationState.Stopped).reason)

        scheduler.destroy()
    }
}
