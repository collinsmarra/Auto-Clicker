package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.example.automation.AutomationRuntime
import com.example.automation.GestureDispatcher
import com.example.data.model.AutomationState
import com.example.data.model.GestureCommand
import com.example.data.model.GestureResult
import com.example.data.model.StopReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Minimal-privilege [AccessibilityService] dedicated strictly to dispatching user-configured
 * taps and swipes via [dispatchGesture].
 *
 * Compliance & performance guarantees:
 * - Does NOT inspect windows, read text, or subscribe to accessibility events.
 * - Registers screen-off and battery-level receivers ONLY while automation is active.
 * - Immediately unregisters receivers and cancels coroutines when idle or unbound.
 */
class AutoClickerAccessibilityService : AccessibilityService(), GestureDispatcher {

    private var serviceScope: CoroutineScope? = null
    private var safetyReceiverRegistered: Boolean = false

    private val safetyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val script = AutomationRuntime.currentScript() ?: return
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    if (script.stopOnScreenOff) {
                        AutomationRuntime.stop(StopReason.SCREEN_OFF)
                    }
                }

                Intent.ACTION_BATTERY_CHANGED -> {
                    if (!script.lowBatteryStopEnabled) return
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL

                    if (!isCharging && level >= 0 && scale > 0) {
                        val batteryPct = (level * 100) / scale
                        if (batteryPct <= script.lowBatteryThresholdPercent) {
                            AutomationRuntime.stop(StopReason.LOW_BATTERY)
                        }
                    }
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        serviceScope = scope

        AutomationRuntime.attachDispatcher(this)

        scope.launch {
            AutomationRuntime.automationState.collectLatest { state ->
                val active = state is AutomationState.Running || state is AutomationState.Paused
                if (active) {
                    registerSafetyReceiverIfNeeded()
                } else {
                    unregisterSafetyReceiverIfNeeded()
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally no-op: this service never reads or processes accessibility events.
    }

    override fun onInterrupt() {
        if (AutomationRuntime.isSessionActive()) {
            AutomationRuntime.stop(StopReason.ACCESSIBILITY_DISABLED)
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanupResources()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanupResources()
        super.onDestroy()
    }

    override suspend fun dispatch(command: GestureCommand): GestureResult {
        val gesture = try {
            GestureBuilder.build(command)
        } catch (e: IllegalArgumentException) {
            return GestureResult.Failed(e.message ?: "Invalid gesture geometry.")
        }

        return withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                val callback = object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) {
                            continuation.resume(GestureResult.Completed)
                        }
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (continuation.isActive) {
                            continuation.resume(GestureResult.Cancelled)
                        }
                    }
                }

                val dispatched = try {
                    dispatchGesture(gesture, callback, null)
                } catch (e: Throwable) {
                    if (continuation.isActive) {
                        continuation.resume(
                            GestureResult.Failed(e.message ?: "Gesture dispatch threw an exception.")
                        )
                    }
                    return@suspendCancellableCoroutine
                }

                if (!dispatched && continuation.isActive) {
                    continuation.resume(GestureResult.Failed("System rejected dispatchGesture() call."))
                }
            }
        }
    }

    private fun registerSafetyReceiverIfNeeded() {
        if (safetyReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            safetyReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        safetyReceiverRegistered = true
    }

    private fun unregisterSafetyReceiverIfNeeded() {
        if (!safetyReceiverRegistered) return
        try {
            unregisterReceiver(safetyReceiver)
        } catch (_: IllegalArgumentException) {
            // Receiver was already unregistered by the system.
        } finally {
            safetyReceiverRegistered = false
        }
    }

    private fun cleanupResources() {
        unregisterSafetyReceiverIfNeeded()
        AutomationRuntime.detachDispatcher(this)
        serviceScope?.cancel()
        serviceScope = null
    }
}
