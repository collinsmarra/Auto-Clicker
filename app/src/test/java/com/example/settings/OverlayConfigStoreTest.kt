package com.example.settings

import com.example.automation.AutomationConstants
import com.example.overlay.OverlayGlobalConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayConfigStoreTest {

    @Test
    fun `sanitize enforces 100ms minimum interval when battery saver is enabled`() {
        val raw = OverlayGlobalConfig(
            defaultIntervalMs = 25L,
            batterySaverEnabled = true,
            maxLoops = 0,
            maxDurationMs = 100L,
            lowBatteryThresholdPercent = 150
        )

        val sanitized = OverlayConfigStore.sanitize(raw)
        assertEquals(AutomationConstants.BATTERY_SAVER_MIN_INTERVAL_MS, sanitized.defaultIntervalMs)
        assertEquals(1, sanitized.maxLoops)
        assertEquals(1_000L, sanitized.maxDurationMs)
        assertEquals(100, sanitized.lowBatteryThresholdPercent)
    }

    @Test
    fun `sanitize clamps negative interval and out-of-range battery threshold`() {
        val raw = OverlayGlobalConfig(
            defaultIntervalMs = -10L,
            batterySaverEnabled = false,
            lowBatteryThresholdPercent = 0
        )

        val sanitized = OverlayConfigStore.sanitize(raw)
        assertEquals(0L, sanitized.defaultIntervalMs)
        assertEquals(1, sanitized.lowBatteryThresholdPercent)
    }
}
