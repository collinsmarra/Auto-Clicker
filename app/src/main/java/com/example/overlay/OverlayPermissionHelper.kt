package com.example.overlay

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Outcome of attempting to check [android.Manifest.permission.SYSTEM_ALERT_WINDOW]
 * and navigate the user to Android's overlay permission settings when missing.
 */
sealed class OverlayPermissionNavigationResult {
    /** Permission is already granted; no navigation was needed. */
    data object AlreadyGranted : OverlayPermissionNavigationResult()

    /** Permission was missing and the system settings screen was launched. */
    data object NavigatedToSettings : OverlayPermissionNavigationResult()

    /** Permission was missing and no compatible system settings screen could be opened. */
    data object SettingsUnavailable : OverlayPermissionNavigationResult()
}

/**
 * Checks whether the application currently holds the [android.Manifest.permission.SYSTEM_ALERT_WINDOW]
 * ("Display over other apps") permission and provides safe, intent-based navigation to the
 * system settings screen with OEM fallbacks when missing.
 */
object OverlayPermissionHelper {

    /**
     * Returns true if this app is allowed to draw floating overlays over other apps.
     */
    fun hasOverlayPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    /**
     * Alias for [hasOverlayPermission] matching Android's [Settings.canDrawOverlays] naming.
     */
    fun canDrawOverlays(context: Context): Boolean = hasOverlayPermission(context)

    /**
     * Builds the primary intent targeting Android's "Display over other apps" settings screen
     * scoped to this application's package.
     *
     * Note: On Android 11+ (API 30+), Android always opens the general "Display over other apps"
     * list regardless of the package URI, so the user selects Auto Clicker from the list.
     */
    fun createOverlayPermissionIntent(
        packageName: String,
        addNewTaskFlag: Boolean = true
    ): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        ).apply {
            if (addNewTaskFlag) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun createOverlayPermissionIntent(context: Context): Intent =
        createOverlayPermissionIntent(
            packageName = context.packageName,
            addNewTaskFlag = context !is Activity
        )

    /**
     * Fallback intent for devices/OEMs that do not resolve a package-scoped overlay intent.
     */
    fun createGeneralOverlaySettingsIntent(addNewTaskFlag: Boolean = true): Intent {
        return Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
            if (addNewTaskFlag) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    /**
     * Secondary fallback intent opening the app's system details page.
     */
    fun createAppDetailsFallbackIntent(
        packageName: String,
        addNewTaskFlag: Boolean = true
    ): Intent {
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        ).apply {
            if (addNewTaskFlag) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    /**
     * Checks [SYSTEM_ALERT_WINDOW] permission and, if missing, navigates to Android's overlay
     * settings screen using resilient OEM fallbacks.
     */
    fun openOverlaySettingsIfMissing(context: Context): OverlayPermissionNavigationResult {
        if (hasOverlayPermission(context)) {
            return OverlayPermissionNavigationResult.AlreadyGranted
        }
        return if (navigateToOverlaySettings(context)) {
            OverlayPermissionNavigationResult.NavigatedToSettings
        } else {
            OverlayPermissionNavigationResult.SettingsUnavailable
        }
    }

    /**
     * Navigates directly to Android's "Display over other apps" settings screen,
     * falling back gracefully if an OEM does not resolve the package-scoped intent.
     *
     * @return true if a settings screen was launched, false otherwise.
     */
    fun navigateToOverlaySettings(context: Context): Boolean {
        val addNewTask = context !is Activity
        val packageName = context.packageName
        return launchWithFallbacks(
            candidateIntents = listOf(
                { createOverlayPermissionIntent(packageName, addNewTask) },
                { createGeneralOverlaySettingsIntent(addNewTask) },
                { createAppDetailsFallbackIntent(packageName, addNewTask) }
            ),
            starter = { intent -> context.startActivity(intent) }
        )
    }

    /**
     * Testable core launcher executing fallback candidates in priority order.
     */
    internal fun <T> launchWithFallbacks(
        candidateIntents: List<() -> T>,
        starter: (T) -> Unit
    ): Boolean {
        for (buildIntent in candidateIntents) {
            try {
                starter(buildIntent())
                return true
            } catch (_: ActivityNotFoundException) {
                // Try the next fallback intent.
            } catch (_: SecurityException) {
                // Try the next fallback intent.
            }
        }
        return false
    }

    /**
     * Testable decision flow combining permission check and settings launch.
     */
    internal fun evaluateAndNavigate(
        hasPermission: () -> Boolean,
        launchSettings: () -> Boolean
    ): OverlayPermissionNavigationResult {
        if (hasPermission()) {
            return OverlayPermissionNavigationResult.AlreadyGranted
        }
        return if (launchSettings()) {
            OverlayPermissionNavigationResult.NavigatedToSettings
        } else {
            OverlayPermissionNavigationResult.SettingsUnavailable
        }
    }
}
