package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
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
import com.example.databinding.FragmentSetupBinding
import com.example.overlay.OverlayPermissionHelper
import kotlinx.coroutines.launch

/**
 * Page 2 (Setup): Step-by-step permission cards for Accessibility Gesture Service,
 * Floating Overlay (SYSTEM_ALERT_WINDOW), and Android 13+ foreground notifications.
 */
class SetupFragment : Fragment() {

    private var _binding: FragmentSetupBinding? = null
    private val binding get() = _binding!!

    private val host: MainHostCallbacks?
        get() = activity as? MainHostCallbacks

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSetupBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnSetupAccessibility.setOnClickListener {
            host?.requestAccessibilitySetup()
        }
        binding.btnSetupOverlay.setOnClickListener {
            host?.requestOverlaySetup()
        }
        binding.btnSetupNotification.setOnClickListener {
            host?.requestNotificationPermission()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                AutomationRuntime.serviceConnected.collect {
                    refreshPermissionCards()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionCards()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    fun refreshPermissionCards() {
        val ctx = context ?: return
        val binding = _binding ?: return

        val accessibilityReady = AccessibilityStatusHelper.isServiceEnabled(ctx)
        val overlayReady = OverlayPermissionHelper.hasOverlayPermission(ctx)
        val readyCount = (if (accessibilityReady) 1 else 0) + (if (overlayReady) 1 else 0)

        binding.tvSetupProgressLabel.text = getString(R.string.setup_progress_label, readyCount)
        binding.progressSetup.setProgressCompat(readyCount, true)

        // Accessibility Card
        if (accessibilityReady) {
            binding.tvSetupAccessibilityBadge.text = getString(R.string.status_service_connected)
            binding.tvSetupAccessibilityBadge.setTextColor(ContextCompat.getColor(ctx, R.color.status_active))
            binding.tvSetupAccessibilityBadge.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_active_bg))
            binding.tvSetupAccessibilityDesc.text = getString(R.string.service_description_connected)
            binding.btnSetupAccessibility.text = getString(R.string.action_accessibility_settings)
        } else {
            binding.tvSetupAccessibilityBadge.text = getString(R.string.status_service_disconnected)
            binding.tvSetupAccessibilityBadge.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
            binding.tvSetupAccessibilityBadge.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_warning_bg))
            binding.tvSetupAccessibilityDesc.text = getString(R.string.service_description_disconnected)
            binding.btnSetupAccessibility.text = getString(R.string.action_enable_accessibility)
        }

        // Overlay Permission Card
        if (overlayReady) {
            binding.tvSetupOverlayBadge.text = getString(R.string.status_overlay_granted)
            binding.tvSetupOverlayBadge.setTextColor(ContextCompat.getColor(ctx, R.color.status_active))
            binding.tvSetupOverlayBadge.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_active_bg))
            binding.tvSetupOverlayDesc.text = getString(R.string.overlay_description_granted)
            binding.btnSetupOverlay.text = getString(R.string.action_overlay_settings)
        } else {
            binding.tvSetupOverlayBadge.text = getString(R.string.status_overlay_missing)
            binding.tvSetupOverlayBadge.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
            binding.tvSetupOverlayBadge.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_warning_bg))
            binding.tvSetupOverlayDesc.text = getString(R.string.overlay_description_missing)
            binding.btnSetupOverlay.text = getString(R.string.action_grant_overlay)
        }

        // Notification Card (Android 13+ runtime permission)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            binding.cardSetupNotification.visibility = View.VISIBLE
            val notificationsGranted = ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

            if (notificationsGranted) {
                binding.tvSetupNotificationBadge.text = getString(R.string.status_notification_allowed)
                binding.tvSetupNotificationBadge.setTextColor(ContextCompat.getColor(ctx, R.color.status_active))
                binding.tvSetupNotificationBadge.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_active_bg))
                binding.tvSetupNotificationDesc.text = getString(R.string.notification_perm_desc_granted)
                binding.btnSetupNotification.visibility = View.GONE
            } else {
                binding.tvSetupNotificationBadge.text = getString(R.string.status_notification_optional)
                binding.tvSetupNotificationBadge.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
                binding.tvSetupNotificationBadge.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_warning_bg))
                binding.tvSetupNotificationDesc.text = getString(R.string.notification_perm_desc_missing)
                binding.btnSetupNotification.visibility = View.VISIBLE
            }
        } else {
            binding.cardSetupNotification.visibility = View.GONE
        }
    }
}
