package com.example.settings

import android.content.Context
import android.content.SharedPreferences
import com.example.automation.AutomationConstants
import com.example.data.model.StopCondition
import com.example.overlay.OverlayGlobalConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight local persistence & live [StateFlow] store for default overlay automation settings,
 * keeping the in-app Controls page and the floating [com.example.overlay.OverlayControlService]
 * synchronized at all times.
 */
object OverlayConfigStore {

    private const val PREFS_NAME = "auto_clicker_overlay_config"
    private const val KEY_DEFAULT_INTERVAL_MS = "default_interval_ms"
    private const val KEY_STOP_CONDITION = "stop_condition"
    private const val KEY_MAX_LOOPS = "max_loops"
    private const val KEY_MAX_DURATION_MS = "max_duration_ms"
    private const val KEY_BATTERY_SAVER = "battery_saver"
    private const val KEY_STOP_SCREEN_OFF = "stop_screen_off"
    private const val KEY_STOP_LOW_BATTERY = "stop_low_battery"
    private const val KEY_LOW_BATTERY_THRESHOLD = "low_battery_threshold"

    @Volatile
    private var initialized: Boolean = false

    private val _config = MutableStateFlow(OverlayGlobalConfig())
    val config: StateFlow<OverlayGlobalConfig> = _config.asStateFlow()

    fun ensureLoaded(context: Context): OverlayGlobalConfig {
        if (initialized) return _config.value
        synchronized(this) {
            if (!initialized) {
                val prefs = prefs(context)
                _config.value = readFromPrefs(prefs)
                initialized = true
            }
        }
        return _config.value
    }

    fun update(context: Context, newConfig: OverlayGlobalConfig) {
        val sanitized = sanitize(newConfig)
        synchronized(this) {
            writeToPrefs(prefs(context), sanitized)
            _config.value = sanitized
            initialized = true
        }
    }

    internal fun sanitize(config: OverlayGlobalConfig): OverlayGlobalConfig {
        val minInterval = if (config.batterySaverEnabled) {
            AutomationConstants.BATTERY_SAVER_MIN_INTERVAL_MS
        } else {
            0L
        }
        return config.copy(
            defaultIntervalMs = config.defaultIntervalMs.coerceAtLeast(minInterval),
            maxLoops = config.maxLoops.coerceAtLeast(1),
            maxDurationMs = config.maxDurationMs.coerceAtLeast(1_000L),
            lowBatteryThresholdPercent = config.lowBatteryThresholdPercent.coerceIn(1, 100)
        )
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun readFromPrefs(prefs: SharedPreferences): OverlayGlobalConfig {
        val stopName = prefs.getString(KEY_STOP_CONDITION, StopCondition.INFINITE.name)
        val stopCondition = StopCondition.entries.firstOrNull { it.name == stopName }
            ?: StopCondition.INFINITE

        return sanitize(
            OverlayGlobalConfig(
                defaultIntervalMs = prefs.getLong(KEY_DEFAULT_INTERVAL_MS, 200L),
                stopCondition = stopCondition,
                maxLoops = prefs.getInt(KEY_MAX_LOOPS, 10),
                maxDurationMs = prefs.getLong(KEY_MAX_DURATION_MS, 60_000L),
                batterySaverEnabled = prefs.getBoolean(KEY_BATTERY_SAVER, false),
                stopOnScreenOff = prefs.getBoolean(KEY_STOP_SCREEN_OFF, true),
                lowBatteryStopEnabled = prefs.getBoolean(KEY_STOP_LOW_BATTERY, true),
                lowBatteryThresholdPercent = prefs.getInt(
                    KEY_LOW_BATTERY_THRESHOLD,
                    AutomationConstants.DEFAULT_LOW_BATTERY_THRESHOLD_PERCENT
                )
            )
        )
    }

    private fun writeToPrefs(prefs: SharedPreferences, config: OverlayGlobalConfig) {
        prefs.edit()
            .putLong(KEY_DEFAULT_INTERVAL_MS, config.defaultIntervalMs)
            .putString(KEY_STOP_CONDITION, config.stopCondition.name)
            .putInt(KEY_MAX_LOOPS, config.maxLoops)
            .putLong(KEY_MAX_DURATION_MS, config.maxDurationMs)
            .putBoolean(KEY_BATTERY_SAVER, config.batterySaverEnabled)
            .putBoolean(KEY_STOP_SCREEN_OFF, config.stopOnScreenOff)
            .putBoolean(KEY_STOP_LOW_BATTERY, config.lowBatteryStopEnabled)
            .putInt(KEY_LOW_BATTERY_THRESHOLD, config.lowBatteryThresholdPercent)
            .apply()
    }
}
