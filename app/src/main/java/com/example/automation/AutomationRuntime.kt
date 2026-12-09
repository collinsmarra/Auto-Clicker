package com.example.automation

import com.example.data.model.AutomationScript
import com.example.data.model.AutomationState
import com.example.data.model.GestureCommand
import com.example.data.model.GestureResult
import com.example.data.model.StopReason
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight process-scoped coordinator linking the active [GestureDispatcher]
 * (provided by [com.example.accessibility.AutoClickerAccessibilityService]) with a single
 * [AutomationScheduler] instance.
 *
 * Holds no Activity or View references to prevent memory leaks.
 */
object AutomationRuntime {
    private val lock = Any()

    @Volatile
    private var activeDispatcher: GestureDispatcher? = null

    private val _serviceConnected = MutableStateFlow(false)
    val serviceConnected: StateFlow<Boolean> = _serviceConnected.asStateFlow()

    private val delegatingDispatcher = GestureDispatcher { command ->
        val dispatcher = activeDispatcher
            ?: return@GestureDispatcher GestureResult.Failed("Accessibility gesture service is not connected.")
        dispatcher.dispatch(command)
    }

    private val scheduler = AutomationScheduler(gestureDispatcher = delegatingDispatcher)

    val automationState: StateFlow<AutomationState> = scheduler.state

    fun attachDispatcher(dispatcher: GestureDispatcher) {
        synchronized(lock) {
            activeDispatcher = dispatcher
            _serviceConnected.value = true
        }
    }

    fun detachDispatcher(dispatcher: GestureDispatcher) {
        val shouldStop: Boolean
        synchronized(lock) {
            if (activeDispatcher !== dispatcher) return
            activeDispatcher = null
            _serviceConnected.value = false
            shouldStop = scheduler.isSessionActive()
        }
        if (shouldStop) {
            scheduler.stop(StopReason.ACCESSIBILITY_DISABLED)
        }
    }

    fun start(script: AutomationScript): Boolean {
        if (!_serviceConnected.value) {
            return false
        }
        return scheduler.start(script)
    }

    fun pause(): Boolean = scheduler.pause()

    fun resume(): Boolean = scheduler.resume()

    fun stop(reason: StopReason = StopReason.USER_STOPPED) {
        scheduler.stop(reason)
    }

    fun currentScript(): AutomationScript? = scheduler.currentScript()

    fun isSessionActive(): Boolean = scheduler.isSessionActive()

    internal fun dispatchDirectlyForDiagnostics(command: GestureCommand): GestureDispatcher? =
        activeDispatcher
}
