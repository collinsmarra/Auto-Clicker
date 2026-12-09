package com.example.automation

import com.example.data.model.ActionType
import com.example.data.model.AutomationAction
import com.example.data.model.AutomationScript
import com.example.data.model.AutomationState
import com.example.data.model.GestureCommand
import com.example.data.model.GestureResult
import com.example.data.model.StopCondition
import com.example.data.model.StopReason
import com.example.data.model.ValidationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToLong

/**
 * Lightweight, coroutine-based sequential gesture scheduler.
 *
 * Design guarantees:
 * - Zero busy loops, zero [Thread.sleep], zero continuous polling.
 * - Single active session at a time (duplicate [start] calls are rejected safely).
 * - Pausable delays and pausable global execution timer.
 * - Enforces minimum intervals (100ms floor in Battery Saver Mode).
 * - Completely independent of Android UI and [android.accessibilityservice.AccessibilityService].
 */
class AutomationScheduler(
    private val gestureDispatcher: GestureDispatcher,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val timeProvider: TimeProvider = SystemTimeProvider,
    private val randomSource: RandomSource = DefaultRandomSource
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val lock = Any()

    private val _state = MutableStateFlow<AutomationState>(AutomationState.Idle)
    val state: StateFlow<AutomationState> = _state.asStateFlow()

    private val pausedFlow = MutableStateFlow(false)

    private var activeSessionId: Long = 0L
    private var activeScript: AutomationScript? = null
    private var executionJob: Job? = null
    private var timerJob: Job? = null

    private var accumulatedActiveMs: Long = 0L
    private var lastResumeRealtimeMs: Long = 0L
    private var completedLoops: Int = 0
    private var completedActions: Long = 0L
    private var currentActionIndex: Int = 0

    /** Returns the currently active script if running or paused, otherwise null. */
    fun currentScript(): AutomationScript? = synchronized(lock) {
        if (executionJob?.isActive == true) activeScript else null
    }

    /** Returns true if an automation session is currently running or paused. */
    fun isSessionActive(): Boolean = synchronized(lock) {
        executionJob?.isActive == true
    }

    /**
     * Validates and starts executing [script].
     *
     * @return true if the session started, false if another session is already active or
     * if [script] failed validation (in which case [state] transitions to [AutomationState.Error]).
     */
    fun start(script: AutomationScript): Boolean {
        when (val validation = ScriptValidator.validate(script)) {
            is ValidationResult.Invalid -> {
                synchronized(lock) {
                    if (executionJob?.isActive == true) {
                        return false
                    }
                    _state.value = AutomationState.Error(
                        scriptId = script.id,
                        message = validation.errors.joinToString(separator = " "),
                        reason = StopReason.INVALID_SCRIPT
                    )
                }
                return false
            }
            ValidationResult.Valid -> Unit
        }

        // Pre-sort actions once outside the hot execution loop to avoid per-iteration allocations.
        val orderedActions = script.actions.sortedBy { it.orderIndex }

        val sessionId: Long
        synchronized(lock) {
            if (executionJob?.isActive == true) {
                return false
            }

            sessionId = ++activeSessionId
            activeScript = script
            pausedFlow.value = false
            accumulatedActiveMs = 0L
            lastResumeRealtimeMs = timeProvider.elapsedRealtimeMs()
            completedLoops = 0
            completedActions = 0L
            currentActionIndex = 0

            _state.value = AutomationState.Running(
                scriptId = script.id,
                scriptName = script.name,
                currentActionIndex = 0,
                totalActions = orderedActions.size,
                completedLoops = 0,
                completedActions = 0L,
                elapsedMs = 0L
            )

            if (script.stopCondition == StopCondition.DURATION) {
                timerJob = scope.launch {
                    delayPausable(script.maxDurationMs)
                    stopInternal(expectedSessionId = sessionId, reason = StopReason.TIMER_EXPIRED)
                }
            }

            executionJob = scope.launch {
                runExecutionLoop(sessionId = sessionId, script = script, orderedActions = orderedActions)
            }
        }
        return true
    }

    /**
     * Pauses the active automation session if currently running.
     * Active timer budget and pending inter-action delays pause cleanly without polling.
     */
    fun pause(): Boolean = synchronized(lock) {
        val script = activeScript ?: return false
        if (executionJob?.isActive != true || pausedFlow.value) {
            return false
        }

        val now = timeProvider.elapsedRealtimeMs()
        accumulatedActiveMs += (now - lastResumeRealtimeMs).coerceAtLeast(0L)
        pausedFlow.value = true

        _state.value = AutomationState.Paused(
            scriptId = script.id,
            scriptName = script.name,
            currentActionIndex = currentActionIndex,
            totalActions = script.actions.size,
            completedLoops = completedLoops,
            completedActions = completedActions,
            elapsedMs = accumulatedActiveMs
        )
        return true
    }

    /**
     * Resumes a paused automation session.
     */
    fun resume(): Boolean = synchronized(lock) {
        val script = activeScript ?: return false
        if (executionJob?.isActive != true || !pausedFlow.value) {
            return false
        }

        lastResumeRealtimeMs = timeProvider.elapsedRealtimeMs()
        pausedFlow.value = false

        _state.value = AutomationState.Running(
            scriptId = script.id,
            scriptName = script.name,
            currentActionIndex = currentActionIndex,
            totalActions = script.actions.size,
            completedLoops = completedLoops,
            completedActions = completedActions,
            elapsedMs = accumulatedActiveMs
        )
        return true
    }

    /**
     * Immediately stops any active automation session with [reason].
     */
    fun stop(reason: StopReason = StopReason.USER_STOPPED) {
        stopInternal(expectedSessionId = null, reason = reason)
    }

    /**
     * Resets a terminal [AutomationState.Stopped] or [AutomationState.Error] back to [AutomationState.Idle].
     */
    fun resetToIdle() {
        synchronized(lock) {
            if (executionJob?.isActive != true) {
                _state.value = AutomationState.Idle
            }
        }
    }

    /**
     * Permanently shuts down the scheduler's coroutine scope to release resources.
     */
    fun destroy() {
        stop(StopReason.USER_STOPPED)
        scope.cancel()
    }

    private fun stopInternal(expectedSessionId: Long?, reason: StopReason) {
        val jobToCancel: Job?
        val timerToCancel: Job?
        synchronized(lock) {
            if (expectedSessionId != null && expectedSessionId != activeSessionId) {
                return
            }
            val script = activeScript
            jobToCancel = executionJob
            timerToCancel = timerJob

            if (script == null && jobToCancel == null && timerToCancel == null) {
                return
            }

            val totalElapsed = computeActiveElapsedMsLocked()
            val loops = completedLoops
            val actions = completedActions

            executionJob = null
            timerJob = null
            activeScript = null
            pausedFlow.value = false

            if (script != null) {
                _state.value = AutomationState.Stopped(
                    scriptId = script.id,
                    reason = reason,
                    completedLoops = loops,
                    completedActions = actions,
                    elapsedMs = totalElapsed
                )
            }
        }

        timerToCancel?.cancel()
        jobToCancel?.cancel()
    }

    private suspend fun runExecutionLoop(
        sessionId: Long,
        script: AutomationScript,
        orderedActions: List<AutomationAction>
    ) {
        val actionCount = orderedActions.size
        var consecutiveCancelled = 0
        var lastUiUpdateMs = 0L

        try {
            while (scope.isActive) {
                for (index in 0 until actionCount) {
                    awaitIfPaused()

                    if (isDurationExpired(script)) {
                        stopInternal(sessionId, StopReason.TIMER_EXPIRED)
                        return
                    }

                    val action = orderedActions[index]
                    synchronized(lock) {
                        if (sessionId != activeSessionId) return
                        currentActionIndex = index
                    }

                    val command = buildGestureCommand(action, script.batterySaverEnabled)
                    when (val result = gestureDispatcher.dispatch(command)) {
                        GestureResult.Completed -> {
                            consecutiveCancelled = 0
                            synchronized(lock) {
                                if (sessionId != activeSessionId) return
                                completedActions++
                                val elapsed = computeActiveElapsedMsLocked()
                                // In battery saver mode, throttle UI state emissions to reduce redraws.
                                val shouldEmit = !script.batterySaverEnabled ||
                                    (elapsed - lastUiUpdateMs >= 250L)
                                if (shouldEmit && !pausedFlow.value) {
                                    lastUiUpdateMs = elapsed
                                    _state.value = AutomationState.Running(
                                        scriptId = script.id,
                                        scriptName = script.name,
                                        currentActionIndex = index,
                                        totalActions = actionCount,
                                        completedLoops = completedLoops,
                                        completedActions = completedActions,
                                        elapsedMs = elapsed
                                    )
                                }
                            }
                        }

                        GestureResult.Cancelled -> {
                            consecutiveCancelled++
                            if (consecutiveCancelled >= AutomationConstants.MAX_CONSECUTIVE_CANCELLED_GESTURES) {
                                stopInternal(sessionId, StopReason.GESTURE_DISPATCH_FAILED)
                                return
                            }
                        }

                        is GestureResult.Failed -> {
                            stopInternal(sessionId, StopReason.GESTURE_DISPATCH_FAILED)
                            return
                        }
                    }

                    val isLastActionInPass = index == actionCount - 1
                    if (isLastActionInPass) {
                        val reachedLoopLimit = synchronized(lock) {
                            if (sessionId != activeSessionId) return
                            completedLoops++
                            script.stopCondition == StopCondition.LOOP_COUNT &&
                                completedLoops >= script.maxLoops
                        }
                        if (reachedLoopLimit) {
                            stopInternal(sessionId, StopReason.LOOP_LIMIT_REACHED)
                            return
                        }
                    }

                    if (isDurationExpired(script)) {
                        stopInternal(sessionId, StopReason.TIMER_EXPIRED)
                        return
                    }

                    val delayMs = computeEffectiveDelayMs(action, script)
                    delayPausable(delayMs)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            stopInternal(sessionId, StopReason.GESTURE_DISPATCH_FAILED)
        }
    }

    private suspend fun awaitIfPaused() {
        if (pausedFlow.value) {
            pausedFlow.first { !it }
        }
    }

    /**
     * Sleeps for [totalDelayMs] of active (unpaused) time without busy waiting or polling.
     * If paused mid-delay, suspends immediately and resumes with the exact remaining time.
     */
    private suspend fun delayPausable(totalDelayMs: Long) {
        if (totalDelayMs <= 0L) return
        var remainingMs = totalDelayMs
        while (remainingMs > 0L) {
            awaitIfPaused()
            val segmentStartMs = timeProvider.elapsedRealtimeMs()
            val interruptedByPause = withTimeoutOrNull(remainingMs) {
                pausedFlow.first { it }
                true
            } ?: false

            if (!interruptedByPause) {
                return
            }

            val elapsed = (timeProvider.elapsedRealtimeMs() - segmentStartMs).coerceAtLeast(0L)
            remainingMs = (remainingMs - elapsed).coerceAtLeast(0L)
        }
    }

    private fun isDurationExpired(script: AutomationScript): Boolean {
        if (script.stopCondition != StopCondition.DURATION) return false
        val elapsed = synchronized(lock) { computeActiveElapsedMsLocked() }
        return elapsed >= script.maxDurationMs
    }

    private fun computeActiveElapsedMsLocked(): Long {
        return if (pausedFlow.value) {
            accumulatedActiveMs
        } else {
            val delta = (timeProvider.elapsedRealtimeMs() - lastResumeRealtimeMs).coerceAtLeast(0L)
            accumulatedActiveMs + delta
        }
    }

    internal fun computeEffectiveDelayMs(
        action: AutomationAction,
        script: AutomationScript
    ): Long {
        val baseDelay = action.delayAfterMs ?: script.defaultIntervalMs
        val minInterval = if (script.batterySaverEnabled) {
            AutomationConstants.BATTERY_SAVER_MIN_INTERVAL_MS
        } else {
            AutomationConstants.DEFAULT_MIN_INTERVAL_MS
        }

        val jitterMs = if (!script.batterySaverEnabled && action.timingVariationMs > 0L) {
            (randomSource.nextSignedUnit().coerceIn(-1.0, 1.0) * action.timingVariationMs).roundToLong()
        } else {
            0L
        }

        return (baseDelay + jitterMs).coerceAtLeast(minInterval)
    }

    internal fun buildGestureCommand(
        action: AutomationAction,
        batterySaverEnabled: Boolean
    ): GestureCommand {
        val clampedDuration = action.durationMs.coerceIn(
            AutomationConstants.MIN_GESTURE_DURATION_MS,
            AutomationConstants.MAX_GESTURE_DURATION_MS
        )

        val applyJitter = !batterySaverEnabled && action.coordinateVariationPx > 0f
        val startX = if (applyJitter) {
            (action.startX + (randomSource.nextSignedUnit().coerceIn(-1.0, 1.0) * action.coordinateVariationPx).toFloat())
                .coerceAtLeast(0f)
        } else {
            action.startX.coerceAtLeast(0f)
        }
        val startY = if (applyJitter) {
            (action.startY + (randomSource.nextSignedUnit().coerceIn(-1.0, 1.0) * action.coordinateVariationPx).toFloat())
                .coerceAtLeast(0f)
        } else {
            action.startY.coerceAtLeast(0f)
        }

        return when (action.type) {
            ActionType.TAP -> GestureCommand.Tap(
                x = startX,
                y = startY,
                holdDurationMs = clampedDuration
            )
            ActionType.SWIPE -> {
                val endX = if (applyJitter) {
                    (action.endX + (randomSource.nextSignedUnit().coerceIn(-1.0, 1.0) * action.coordinateVariationPx).toFloat())
                        .coerceAtLeast(0f)
                } else {
                    action.endX.coerceAtLeast(0f)
                }
                val endY = if (applyJitter) {
                    (action.endY + (randomSource.nextSignedUnit().coerceIn(-1.0, 1.0) * action.coordinateVariationPx).toFloat())
                        .coerceAtLeast(0f)
                } else {
                    action.endY.coerceAtLeast(0f)
                }
                GestureCommand.Swipe(
                    startX = startX,
                    startY = startY,
                    endX = endX,
                    endY = endY,
                    swipeDurationMs = clampedDuration
                )
            }
        }
    }
}
