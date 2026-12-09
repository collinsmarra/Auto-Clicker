package com.example.accessibility

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import com.example.automation.AutomationRuntime

/**
 * Helper for inspecting [AutoClickerAccessibilityService] availability and building
 * navigation intents to Android Accessibility Settings.
 */
object AccessibilityStatusHelper {

    /**
     * Checks both live runtime attachment and the system enabled-services setting.
     */
    fun isServiceEnabled(context: Context): Boolean {
        if (AutomationRuntime.serviceConnected.value) {
            return true
        }
        return isEnabledInSystemSettings(context)
    }

    fun isEnabledInSystemSettings(context: Context): Boolean {
        val expectedComponent = ComponentName(
            context.packageName,
            AutoClickerAccessibilityService::class.java.name
        )
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val componentName = ComponentName.unflattenFromString(splitter.next())
            if (componentName == expectedComponent) {
                return true
            }
        }
        return false
    }

    fun createAccessibilitySettingsIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
