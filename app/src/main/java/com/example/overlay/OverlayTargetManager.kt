package com.example.overlay

import com.example.automation.AutomationConstants
import com.example.data.model.ActionType
import com.example.data.model.AutomationAction
import com.example.data.model.AutomationScript
import com.example.data.model.StopCondition

/**
 * Editable global configuration attached to the active floating overlay session.
 */
data class OverlayGlobalConfig(
    val defaultIntervalMs: Long = 200L,
    val stopCondition: StopCondition = StopCondition.INFINITE,
    val maxLoops: Int = 10,
    val maxDurationMs: Long = 60_000L,
    val batterySaverEnabled: Boolean = false,
    val stopOnScreenOff: Boolean = true,
    val lowBatteryStopEnabled: Boolean = true,
    val lowBatteryThresholdPercent: Int = AutomationConstants.DEFAULT_LOW_BATTERY_THRESHOLD_PERCENT
)

/**
 * Mutable-free snapshot representing a single overlay target (tap or linear swipe).
 * Coordinates represent center screen coordinates in physical pixels matching dispatchGesture().
 */
data class OverlayTargetItem(
    val id: String,
    val type: ActionType,
    val startX: Float,
    val startY: Float,
    val endX: Float = startX,
    val endY: Float = startY,
    val durationMs: Long = if (type == ActionType.TAP) {
        AutomationConstants.DEFAULT_TAP_HOLD_MS
    } else {
        AutomationConstants.DEFAULT_SWIPE_DURATION_MS
    },
    val delayAfterMs: Long? = null,
    val timingVariationMs: Long = 0L,
    val coordinateVariationPx: Float = 0f
)

/**
 * Pure Kotlin state manager for floating overlay tap/swipe targets and global run settings.
 * Decoupled from Android Views so target lifecycle and script generation are fully unit-testable.
 */
class OverlayTargetManager(
    initialConfig: OverlayGlobalConfig = OverlayGlobalConfig()
) {
    private val targets = mutableListOf<OverlayTargetItem>()
    private var nextIdCounter: Int = 1

    var globalConfig: OverlayGlobalConfig = initialConfig
        private set

    fun getTargets(): List<OverlayTargetItem> = targets.toList()

    fun targetCount(): Int = targets.size

    fun findTarget(id: String): OverlayTargetItem? = targets.firstOrNull { it.id == id }

    fun indexOf(id: String): Int = targets.indexOfFirst { it.id == id }

    fun addTap(centerX: Float, centerY: Float): OverlayTargetItem? {
        if (targets.size >= AutomationConstants.MAX_ACTIONS_PER_SCRIPT) {
            return null
        }
        val item = OverlayTargetItem(
            id = "target_${nextIdCounter++}",
            type = ActionType.TAP,
            startX = centerX.coerceAtLeast(0f),
            startY = centerY.coerceAtLeast(0f),
            durationMs = AutomationConstants.DEFAULT_TAP_HOLD_MS
        )
        targets.add(item)
        return item
    }

    fun addSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float
    ): OverlayTargetItem? {
        if (targets.size >= AutomationConstants.MAX_ACTIONS_PER_SCRIPT) {
            return null
        }
        val item = OverlayTargetItem(
            id = "target_${nextIdCounter++}",
            type = ActionType.SWIPE,
            startX = startX.coerceAtLeast(0f),
            startY = startY.coerceAtLeast(0f),
            endX = endX.coerceAtLeast(0f),
            endY = endY.coerceAtLeast(0f),
            durationMs = AutomationConstants.DEFAULT_SWIPE_DURATION_MS
        )
        targets.add(item)
        return item
    }

    fun updateStartPosition(id: String, centerX: Float, centerY: Float): Boolean {
        val index = targets.indexOfFirst { it.id == id }
        if (index < 0) return false
        val existing = targets[index]
        val clampedX = centerX.coerceAtLeast(0f)
        val clampedY = centerY.coerceAtLeast(0f)
        targets[index] = if (existing.type == ActionType.TAP) {
            existing.copy(startX = clampedX, startY = clampedY, endX = clampedX, endY = clampedY)
        } else {
            existing.copy(startX = clampedX, startY = clampedY)
        }
        return true
    }

    fun updateEndPosition(id: String, centerX: Float, centerY: Float): Boolean {
        val index = targets.indexOfFirst { it.id == id }
        if (index < 0) return false
        val existing = targets[index]
        if (existing.type != ActionType.SWIPE) return false
        targets[index] = existing.copy(
            endX = centerX.coerceAtLeast(0f),
            endY = centerY.coerceAtLeast(0f)
        )
        return true
    }

    fun updateTargetTiming(
        id: String,
        durationMs: Long,
        delayAfterMs: Long?,
        timingVariationMs: Long,
        coordinateVariationPx: Float
    ): Boolean {
        val index = targets.indexOfFirst { it.id == id }
        if (index < 0) return false
        val existing = targets[index]
        targets[index] = existing.copy(
            durationMs = durationMs.coerceIn(
                AutomationConstants.MIN_GESTURE_DURATION_MS,
                AutomationConstants.MAX_GESTURE_DURATION_MS
            ),
            delayAfterMs = delayAfterMs?.coerceAtLeast(0L),
            timingVariationMs = timingVariationMs.coerceAtLeast(0L),
            coordinateVariationPx = coordinateVariationPx.coerceAtLeast(0f)
        )
        return true
    }

    fun removeLastTarget(): OverlayTargetItem? {
        if (targets.isEmpty()) return null
        return targets.removeAt(targets.lastIndex)
    }

    fun removeTargetById(id: String): OverlayTargetItem? {
        val index = targets.indexOfFirst { it.id == id }
        if (index < 0) return null
        return targets.removeAt(index)
    }

    fun clearAll() {
        targets.clear()
    }

    fun updateGlobalConfig(config: OverlayGlobalConfig) {
        globalConfig = config.copy(
            defaultIntervalMs = config.defaultIntervalMs.coerceAtLeast(0L),
            maxLoops = config.maxLoops.coerceAtLeast(1),
            maxDurationMs = config.maxDurationMs.coerceAtLeast(1_000L),
            lowBatteryThresholdPercent = config.lowBatteryThresholdPercent.coerceIn(1, 100)
        )
    }

    /**
     * Converts the current ordered overlay targets and global config into an [AutomationScript]
     * ready for [com.example.automation.AutomationScheduler].
     */
    fun buildScript(
        scriptId: String = "overlay_active_session",
        scriptName: String = "Overlay Session"
    ): AutomationScript {
        val cfg = globalConfig
        val actions = targets.mapIndexed { index, item ->
            AutomationAction(
                id = item.id,
                orderIndex = index,
                type = item.type,
                startX = item.startX,
                startY = item.startY,
                endX = item.endX,
                endY = item.endY,
                durationMs = item.durationMs,
                delayAfterMs = item.delayAfterMs,
                timingVariationMs = item.timingVariationMs,
                coordinateVariationPx = item.coordinateVariationPx
            )
        }

        return AutomationScript(
            id = scriptId,
            name = scriptName,
            actions = actions,
            defaultIntervalMs = cfg.defaultIntervalMs,
            stopCondition = cfg.stopCondition,
            maxLoops = cfg.maxLoops,
            maxDurationMs = cfg.maxDurationMs,
            batterySaverEnabled = cfg.batterySaverEnabled,
            stopOnScreenOff = cfg.stopOnScreenOff,
            lowBatteryStopEnabled = cfg.lowBatteryStopEnabled,
            lowBatteryThresholdPercent = cfg.lowBatteryThresholdPercent
        )
    }
}
