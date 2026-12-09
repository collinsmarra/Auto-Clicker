package com.example

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.example.accessibility.AccessibilityStatusHelper
import com.example.databinding.ActivityMainBinding
import com.example.overlay.OverlayControlService
import com.example.overlay.OverlayPermissionHelper
import com.example.settings.OverlayConfigStore
import com.example.ui.ControlsFragment
import com.example.ui.HomeFragment
import com.example.ui.MainHostCallbacks
import com.example.ui.SetupFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Multi-page host activity presenting Home, Setup, and Controls pages inside a swipeable
 * [ViewPager2] synced with a Material 3 [com.google.android.material.bottomnavigation.BottomNavigationView].
 */
class MainActivity : AppCompatActivity(), MainHostCallbacks {

    private lateinit var binding: ActivityMainBinding
    private var pendingLaunchQuickMode: Boolean? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            val quickMode = pendingLaunchQuickMode
            pendingLaunchQuickMode = null
            if (quickMode != null) {
                OverlayControlService.startOverlay(this, quickMode = quickMode)
            }
            refreshSetupFragmentIfAttached()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        OverlayConfigStore.ensureLoaded(this)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyEdgeToEdgeInsets()
        setupViewPagerAndNavigation()
        setupBackNavigation()
    }

    private fun applyEdgeToEdgeInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.viewPager) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, 0)
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomNav) { view, insets ->
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            view.setPadding(0, 0, 0, navBars.bottom)
            insets
        }
    }

    private fun setupViewPagerAndNavigation() {
        binding.viewPager.adapter = object : FragmentStateAdapter(this) {
            override fun getItemCount(): Int = 3

            override fun createFragment(position: Int): Fragment = when (position) {
                MainHostCallbacks.PAGE_HOME -> HomeFragment()
                MainHostCallbacks.PAGE_SETUP -> SetupFragment()
                else -> ControlsFragment()
            }
        }
        binding.viewPager.offscreenPageLimit = 2

        binding.bottomNav.setOnItemSelectedListener { item ->
            val targetPage = when (item.itemId) {
                R.id.nav_home -> MainHostCallbacks.PAGE_HOME
                R.id.nav_setup -> MainHostCallbacks.PAGE_SETUP
                R.id.nav_controls -> MainHostCallbacks.PAGE_CONTROLS
                else -> return@setOnItemSelectedListener false
            }
            if (binding.viewPager.currentItem != targetPage) {
                binding.viewPager.setCurrentItem(targetPage, true)
            }
            true
        }

        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                val menuId = when (position) {
                    MainHostCallbacks.PAGE_HOME -> R.id.nav_home
                    MainHostCallbacks.PAGE_SETUP -> R.id.nav_setup
                    else -> R.id.nav_controls
                }
                if (binding.bottomNav.selectedItemId != menuId) {
                    binding.bottomNav.selectedItemId = menuId
                }
            }
        })
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (binding.viewPager.currentItem != MainHostCallbacks.PAGE_HOME) {
                        binding.viewPager.setCurrentItem(MainHostCallbacks.PAGE_HOME, true)
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        )
    }

    override fun navigateToPage(pageIndex: Int) {
        val clamped = pageIndex.coerceIn(0, 2)
        binding.viewPager.setCurrentItem(clamped, true)
    }

    override fun launchOverlay(quickMode: Boolean) {
        if (!AccessibilityStatusHelper.isServiceEnabled(this)) {
            showAccessibilityDisclosureDialog()
            return
        }

        if (!OverlayPermissionHelper.hasOverlayPermission(this)) {
            showOverlayOnboardingDialog()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingLaunchQuickMode = quickMode
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }

        OverlayControlService.startOverlay(this, quickMode = quickMode)
    }

    override fun closeOverlay() {
        OverlayControlService.stopOverlay(this)
    }

    override fun requestAccessibilitySetup() {
        if (AccessibilityStatusHelper.isServiceEnabled(this)) {
            openAccessibilitySettings()
        } else {
            showAccessibilityDisclosureDialog()
        }
    }

    override fun requestOverlaySetup() {
        if (OverlayPermissionHelper.hasOverlayPermission(this)) {
            openOverlayPermissionSettings()
        } else {
            showOverlayOnboardingDialog()
        }
    }

    override fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pendingLaunchQuickMode = null
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun showAccessibilityDisclosureDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.disclosure_accessibility_title)
            .setMessage(R.string.disclosure_accessibility_body)
            .setNegativeButton(R.string.disclosure_decline, null)
            .setPositiveButton(R.string.disclosure_agree_continue) { _, _ ->
                openAccessibilitySettings()
            }
            .show()
    }

    private fun showOverlayOnboardingDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.disclosure_overlay_title)
            .setMessage(R.string.disclosure_overlay_body)
            .setNegativeButton(R.string.disclosure_decline, null)
            .setPositiveButton(R.string.disclosure_open_settings) { _, _ ->
                openOverlayPermissionSettings()
            }
            .show()
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(AccessibilityStatusHelper.createAccessibilitySettingsIntent())
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                this,
                R.string.accessibility_settings_unavailable,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun openOverlayPermissionSettings() {
        val opened = OverlayPermissionHelper.navigateToOverlaySettings(this)
        if (!opened) {
            Toast.makeText(
                this,
                R.string.overlay_settings_unavailable,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun refreshSetupFragmentIfAttached() {
        supportFragmentManager.fragments
            .filterIsInstance<SetupFragment>()
            .forEach { it.refreshPermissionCards() }
    }
}
