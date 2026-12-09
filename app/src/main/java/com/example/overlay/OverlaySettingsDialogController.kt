package com.example.overlay

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import com.example.R
import com.example.automation.AutomationConstants
import com.example.data.model.ActionType
import com.example.data.model.StopCondition
import com.example.databinding.OverlaySettingsCardBinding
import com.example.databinding.OverlayTargetConfigCardBinding

/**
 * Manages lightweight modal WindowManager cards for configuring global automation settings
 * or individual tap/swipe targets without forcing the user to leave the underlying app.
 */
class OverlaySettingsDialogController(
    private val themedContext: Context,
    private val windowManager: WindowManager
) {
    private var activeDialogView: View? = null

    fun isShowing(): Boolean = activeDialogView != null

    fun showGlobalSettings(
        current: OverlayGlobalConfig,
        onSave: (OverlayGlobalConfig) -> Unit
    ) {
        dismiss()

        val binding = OverlaySettingsCardBinding.inflate(LayoutInflater.from(themedContext))

        binding.etDefaultIntervalMs.setText(current.defaultIntervalMs.toString())
        when (current.stopCondition) {
            StopCondition.INFINITE -> binding.rbStopInfinite.isChecked = true
            StopCondition.LOOP_COUNT -> binding.rbStopLoops.isChecked = true
            StopCondition.DURATION -> binding.rbStopDuration.isChecked = true
        }
        binding.etLoopCount.setText(current.maxLoops.toString())
        binding.etDurationSeconds.setText((current.maxDurationMs / 1_000L).coerceAtLeast(1L).toString())
        binding.swBatterySaver.isChecked = current.batterySaverEnabled
        binding.swStopScreenOff.isChecked = current.stopOnScreenOff
        binding.swStopLowBattery.isChecked = current.lowBatteryStopEnabled
        binding.etLowBatteryPercent.setText(current.lowBatteryThresholdPercent.toString())

        binding.settingsBackdrop.setOnClickListener { dismiss() }
        binding.btnCancelSettings.setOnClickListener { dismiss() }

        binding.btnSaveSettings.setOnClickListener {
            val interval = binding.etDefaultIntervalMs.text?.toString()?.trim()?.toLongOrNull()
                ?: current.defaultIntervalMs
            val stopCondition = when (binding.rgStopCondition.checkedRadioButtonId) {
                R.id.rbStopLoops -> StopCondition.LOOP_COUNT
                R.id.rbStopDuration -> StopCondition.DURATION
                else -> StopCondition.INFINITE
            }
            val loops = binding.etLoopCount.text?.toString()?.trim()?.toIntOrNull()
                ?.coerceAtLeast(1) ?: current.maxLoops
            val durationSec = binding.etDurationSeconds.text?.toString()?.trim()?.toLongOrNull()
                ?.coerceAtLeast(1L) ?: (current.maxDurationMs / 1_000L).coerceAtLeast(1L)
            val lowBatteryPct = binding.etLowBatteryPercent.text?.toString()?.trim()?.toIntOrNull()
                ?.coerceIn(1, 100) ?: current.lowBatteryThresholdPercent

            val updated = OverlayGlobalConfig(
                defaultIntervalMs = interval.coerceAtLeast(0L),
                stopCondition = stopCondition,
                maxLoops = loops,
                maxDurationMs = durationSec * 1_000L,
                batterySaverEnabled = binding.swBatterySaver.isChecked,
                stopOnScreenOff = binding.swStopScreenOff.isChecked,
                lowBatteryStopEnabled = binding.swStopLowBattery.isChecked,
                lowBatteryThresholdPercent = lowBatteryPct
            )
            dismiss()
            onSave(updated)
        }

        attachDialogView(binding.root)
    }

    fun showTargetConfig(
        target: OverlayTargetItem,
        displayNumber: Int,
        onSave: (durationMs: Long, delayAfterMs: Long?, timingVariationMs: Long, coordVariationPx: Float) -> Unit,
        onDelete: () -> Unit
    ) {
        dismiss()

        val binding = OverlayTargetConfigCardBinding.inflate(LayoutInflater.from(themedContext))

        binding.tvTargetConfigTitle.text = if (target.type == ActionType.TAP) {
            themedContext.getString(R.string.target_config_tap_title, displayNumber)
        } else {
            themedContext.getString(R.string.target_config_swipe_title, displayNumber)
        }
        binding.tvDurationLabel.setText(
            if (target.type == ActionType.TAP) {
                R.string.label_tap_hold_ms
            } else {
                R.string.label_swipe_duration_ms
            }
        )

        binding.etTargetDurationMs.setText(target.durationMs.toString())
        binding.etTargetDelayMs.setText(target.delayAfterMs?.toString() ?: "")
        binding.etTimingVariationMs.setText(target.timingVariationMs.toString())
        binding.etCoordVariationPx.setText(target.coordinateVariationPx.toInt().toString())

        binding.targetConfigBackdrop.setOnClickListener { dismiss() }
        binding.btnCancelTargetConfig.setOnClickListener { dismiss() }

        binding.btnDeleteTarget.setOnClickListener {
            dismiss()
            onDelete()
        }

        binding.btnSaveTargetConfig.setOnClickListener {
            val duration = binding.etTargetDurationMs.text?.toString()?.trim()?.toLongOrNull()
                ?.coerceIn(
                    AutomationConstants.MIN_GESTURE_DURATION_MS,
                    AutomationConstants.MAX_GESTURE_DURATION_MS
                ) ?: target.durationMs
            val delayRaw = binding.etTargetDelayMs.text?.toString()?.trim()
            val delayAfter = if (delayRaw.isNullOrEmpty()) {
                null
            } else {
                delayRaw.toLongOrNull()?.coerceAtLeast(0L)
            }
            val timingVar = binding.etTimingVariationMs.text?.toString()?.trim()?.toLongOrNull()
                ?.coerceAtLeast(0L) ?: 0L
            val coordVar = binding.etCoordVariationPx.text?.toString()?.trim()?.toFloatOrNull()
                ?.coerceAtLeast(0f) ?: 0f

            dismiss()
            onSave(duration, delayAfter, timingVar, coordVar)
        }

        attachDialogView(binding.root)
    }

    fun dismiss() {
        val view = activeDialogView ?: return
        activeDialogView = null
        if (view.isAttachedToWindow) {
            try {
                windowManager.removeViewImmediate(view)
            } catch (_: IllegalArgumentException) {
                // Already detached.
            }
        }
    }

    private fun attachDialogView(view: View) {
        try {
            windowManager.addView(view, OverlayWindowFlags.createModalDialogParams())
            activeDialogView = view
        } catch (_: Throwable) {
            activeDialogView = null
        }
    }
}
