package com.example.ui

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.R
import com.example.accessibility.AccessibilityStatusHelper
import com.example.automation.AutomationRuntime
import com.example.data.model.AutomationState
import com.example.data.model.StopReason
import com.example.databinding.FragmentHomeBinding
import com.example.overlay.OverlayControlService
import com.example.overlay.OverlayPermissionHelper
import com.example.settings.OverlayConfigStore
import kotlinx.coroutines.launch

/**
 * Page 1 (Home): Hero control card, Quick/Multi mode launcher cards,
 * setup readiness banner, and live automation engine telemetry.
 */
class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private val host: MainHostCallbacks?
        get() = activity as? MainHostCallbacks

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        OverlayConfigStore.ensureLoaded(requireContext())
        setupClickListeners()
        observeStates()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionDrivenCards()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun setupClickListeners() {
        binding.btnHeroPrimary.setOnClickListener {
            val context = requireContext()
            val allReady = isAllRequiredPermissionsReady()
            when {
                OverlayControlService.isRunning.value -> host?.closeOverlay()
                !allReady -> host?.navigateToPage(MainHostCallbacks.PAGE_SETUP)
                else -> host?.launchOverlay(quickMode = false)
            }
        }

        binding.cardSetupBanner.setOnClickListener {
            host?.navigateToPage(MainHostCallbacks.PAGE_SETUP)
        }

        binding.cardQuickMode.setOnClickListener {
            host?.launchOverlay(quickMode = true)
        }

        binding.cardMultiMode.setOnClickListener {
            host?.launchOverlay(quickMode = false)
        }

        binding.btnStopActiveRun.setOnClickListener {
            AutomationRuntime.stop(StopReason.USER_STOPPED)
        }
    }

    private fun observeStates() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    AutomationRuntime.serviceConnected.collect {
                        refreshPermissionDrivenCards()
                    }
                }
                launch {
                    OverlayControlService.isRunning.collect {
                        refreshPermissionDrivenCards()
                    }
                }
                launch {
                    AutomationRuntime.automationState.collect { state ->
                        updateEngineTelemetry(state)
                    }
                }
                launch {
                    OverlayConfigStore.config.collect { config ->
                        binding.tvMetricInterval.text =
                            getString(R.string.metric_interval_value, config.defaultIntervalMs)
                    }
                }
            }
        }
    }

    private fun isAllRequiredPermissionsReady(): Boolean {
        val ctx = context ?: return false
        return AccessibilityStatusHelper.isServiceEnabled(ctx) &&
            OverlayPermissionHelper.hasOverlayPermission(ctx)
    }

    private fun refreshPermissionDrivenCards() {
        val ctx = context ?: return
        val accessibilityReady = AccessibilityStatusHelper.isServiceEnabled(ctx)
        val overlayReady = OverlayPermissionHelper.hasOverlayPermission(ctx)
        val readyCount = (if (accessibilityReady) 1 else 0) + (if (overlayReady) 1 else 0)
        val allReady = readyCount == 2
        val overlayRunning = OverlayControlService.isRunning.value

        // Top Header Pill
        when {
            overlayRunning -> {
                binding.tvHeaderStatusPill.text = getString(R.string.status_ready_pill)
                binding.tvHeaderStatusPill.setTextColor(ContextCompat.getColor(ctx, R.color.status_active))
                binding.tvHeaderStatusPill.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_active_bg))
            }

            allReady -> {
                binding.tvHeaderStatusPill.text = getString(R.string.status_ready_pill)
                binding.tvHeaderStatusPill.setTextColor(ContextCompat.getColor(ctx, R.color.status_active))
                binding.tvHeaderStatusPill.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_active_bg))
            }

            else -> {
                binding.tvHeaderStatusPill.text = getString(R.string.status_setup_needed_pill)
                binding.tvHeaderStatusPill.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
                binding.tvHeaderStatusPill.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_warning_bg))
            }
        }

        // Hero Card Content
        when {
            overlayRunning -> {
                binding.tvHeroKicker.text = getString(R.string.hero_kicker_active)
                binding.tvHeroTitle.text = getString(R.string.hero_title_active)
                binding.tvHeroSubtitle.text = getString(R.string.hero_subtitle_active)
                binding.btnHeroPrimary.text = getString(R.string.hero_cta_close)
            }

            allReady -> {
                binding.tvHeroKicker.text = getString(R.string.hero_kicker_idle)
                binding.tvHeroTitle.text = getString(R.string.hero_title_ready)
                binding.tvHeroSubtitle.text = getString(R.string.hero_subtitle_ready)
                binding.btnHeroPrimary.text = getString(R.string.hero_cta_launch)
            }

            else -> {
                binding.tvHeroKicker.text = getString(R.string.hero_kicker_idle)
                binding.tvHeroTitle.text = getString(R.string.hero_title_setup)
                binding.tvHeroSubtitle.text = getString(R.string.hero_subtitle_setup)
                binding.btnHeroPrimary.text = getString(R.string.hero_cta_setup)
            }
        }

        // Setup Readiness Banner Card
        if (allReady) {
            binding.ivSetupBannerIcon.setImageResource(R.drawable.ic_check_circle)
            binding.ivSetupBannerIcon.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.accent_emerald_bg))
            binding.tvSetupBannerTitle.text = getString(R.string.setup_banner_ready_title)
            binding.tvSetupBannerDesc.text = getString(R.string.setup_banner_ready_desc)
            binding.cardSetupBanner.strokeColor = ContextCompat.getColor(ctx, R.color.surface_border)
        } else {
            binding.ivSetupBannerIcon.setImageResource(R.drawable.ic_notifications)
            binding.ivSetupBannerIcon.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.accent_amber_bg))
            binding.tvSetupBannerTitle.text = getString(R.string.setup_banner_missing_title, readyCount)
            binding.tvSetupBannerDesc.text = getString(R.string.setup_banner_missing_desc)
            binding.cardSetupBanner.strokeColor = ContextCompat.getColor(ctx, R.color.status_warning)
        }
    }

    private fun updateEngineTelemetry(state: AutomationState) {
        val ctx = context ?: return
        when (state) {
            AutomationState.Idle -> {
                binding.tvMetricEngine.text = getString(R.string.engine_state_idle)
                binding.tvMetricEngine.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                binding.tvMetricActions.text = "0"
                binding.btnStopActiveRun.visibility = View.GONE
            }

            is AutomationState.Running -> {
                binding.tvMetricEngine.text = getString(R.string.engine_state_running)
                binding.tvMetricEngine.setTextColor(ContextCompat.getColor(ctx, R.color.status_active))
                binding.tvMetricActions.text = state.completedActions.toString()
                binding.btnStopActiveRun.visibility = View.VISIBLE
            }

            is AutomationState.Paused -> {
                binding.tvMetricEngine.text = getString(R.string.engine_state_paused)
                binding.tvMetricEngine.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
                binding.tvMetricActions.text = state.completedActions.toString()
                binding.btnStopActiveRun.visibility = View.VISIBLE
            }

            is AutomationState.Stopped -> {
                binding.tvMetricEngine.text = getString(R.string.engine_state_stopped)
                binding.tvMetricEngine.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                binding.tvMetricActions.text = state.completedActions.toString()
                binding.btnStopActiveRun.visibility = View.GONE
            }

            is AutomationState.Error -> {
                binding.tvMetricEngine.text = getString(R.string.engine_state_error)
                binding.tvMetricEngine.setTextColor(ContextCompat.getColor(ctx, R.color.status_error))
                binding.btnStopActiveRun.visibility = View.GONE
            }
        }
    }
}
