package com.example.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.R
import com.example.data.model.StopCondition
import com.example.databinding.FragmentControlsBinding
import com.example.overlay.OverlayGlobalConfig
import com.example.settings.OverlayConfigStore
import kotlinx.coroutines.launch

/**
 * Page 3 (Controls): Card-based default timing presets, execution limits,
 * Battery Saver Mode, and safety triggers persisted to [OverlayConfigStore].
 */
class ControlsFragment : Fragment() {

    private var _binding: FragmentControlsBinding? = null
    private val binding get() = _binding!!

    private var isPopulating: Boolean = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentControlsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val initial = OverlayConfigStore.ensureLoaded(requireContext())
        populateUi(initial)

        setupListeners()
        observeConfigUpdates()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun setupListeners() {
        binding.chipGroupIntervalPresets.setOnCheckedStateChangeListener { _, checkedIds ->
            if (isPopulating) return@setOnCheckedStateChangeListener
            val presetMs = when (checkedIds.firstOrNull()) {
                R.id.chip100ms -> 100L
                R.id.chip250ms -> 250L
                R.id.chip500ms -> 500L
                R.id.chip1000ms -> 1000L
                else -> null
            }
            if (presetMs != null) {
                binding.etControlsIntervalMs.setText(presetMs.toString())
            }
        }

        binding.btnSaveControlDefaults.setOnClickListener {
            saveCurrentInputs()
        }
    }

    private fun observeConfigUpdates() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                OverlayConfigStore.config.collect { config ->
                    populateUi(config)
                }
            }
        }
    }

    private fun populateUi(config: OverlayGlobalConfig) {
        val binding = _binding ?: return
        isPopulating = true
        try {
            binding.etControlsIntervalMs.setText(config.defaultIntervalMs.toString())
            when (config.defaultIntervalMs) {
                100L -> binding.chip100ms.isChecked = true
                250L -> binding.chip250ms.isChecked = true
                500L -> binding.chip500ms.isChecked = true
                1000L -> binding.chip1000ms.isChecked = true
                else -> binding.chipGroupIntervalPresets.clearCheck()
            }

            when (config.stopCondition) {
                StopCondition.INFINITE -> binding.rbControlsInfinite.isChecked = true
                StopCondition.LOOP_COUNT -> binding.rbControlsLoops.isChecked = true
                StopCondition.DURATION -> binding.rbControlsDuration.isChecked = true
            }

            binding.etControlsLoopCount.setText(config.maxLoops.toString())
            binding.etControlsDurationSec.setText((config.maxDurationMs / 1_000L).coerceAtLeast(1L).toString())
            binding.swControlsBatterySaver.isChecked = config.batterySaverEnabled
            binding.swControlsScreenOff.isChecked = config.stopOnScreenOff
            binding.swControlsLowBattery.isChecked = config.lowBatteryStopEnabled
            binding.etControlsLowBatteryPct.setText(config.lowBatteryThresholdPercent.toString())
        } finally {
            isPopulating = false
        }
    }

    private fun saveCurrentInputs() {
        val current = OverlayConfigStore.config.value
        val intervalMs = binding.etControlsIntervalMs.text?.toString()?.trim()?.toLongOrNull()
            ?: current.defaultIntervalMs
        val stopCondition = when (binding.rgControlsStopCondition.checkedRadioButtonId) {
            R.id.rbControlsLoops -> StopCondition.LOOP_COUNT
            R.id.rbControlsDuration -> StopCondition.DURATION
            else -> StopCondition.INFINITE
        }
        val loopCount = binding.etControlsLoopCount.text?.toString()?.trim()?.toIntOrNull()
            ?.coerceAtLeast(1) ?: current.maxLoops
        val durationSec = binding.etControlsDurationSec.text?.toString()?.trim()?.toLongOrNull()
            ?.coerceAtLeast(1L) ?: (current.maxDurationMs / 1_000L).coerceAtLeast(1L)
        val lowBatteryPct = binding.etControlsLowBatteryPct.text?.toString()?.trim()?.toIntOrNull()
            ?.coerceIn(1, 100) ?: current.lowBatteryThresholdPercent

        val updated = OverlayGlobalConfig(
            defaultIntervalMs = intervalMs,
            stopCondition = stopCondition,
            maxLoops = loopCount,
            maxDurationMs = durationSec * 1_000L,
            batterySaverEnabled = binding.swControlsBatterySaver.isChecked,
            stopOnScreenOff = binding.swControlsScreenOff.isChecked,
            lowBatteryStopEnabled = binding.swControlsLowBattery.isChecked,
            lowBatteryThresholdPercent = lowBatteryPct
        )

        OverlayConfigStore.update(requireContext(), updated)
        Toast.makeText(requireContext(), R.string.toast_defaults_saved, Toast.LENGTH_SHORT).show()
    }
}
