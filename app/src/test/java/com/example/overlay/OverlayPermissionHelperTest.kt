package com.example.overlay

import android.content.ActivityNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayPermissionHelperTest {

    @Test
    fun `evaluateAndNavigate returns AlreadyGranted without launching settings when permitted`() {
        var launchAttempted = false
        val result = OverlayPermissionHelper.evaluateAndNavigate(
            hasPermission = { true },
            launchSettings = {
                launchAttempted = true
                true
            }
        )

        assertEquals(OverlayPermissionNavigationResult.AlreadyGranted, result)
        assertFalse(launchAttempted)
    }

    @Test
    fun `evaluateAndNavigate launches settings and returns NavigatedToSettings when missing`() {
        var launchAttempted = false
        val result = OverlayPermissionHelper.evaluateAndNavigate(
            hasPermission = { false },
            launchSettings = {
                launchAttempted = true
                true
            }
        )

        assertEquals(OverlayPermissionNavigationResult.NavigatedToSettings, result)
        assertTrue(launchAttempted)
    }

    @Test
    fun `evaluateAndNavigate returns SettingsUnavailable when all settings intents fail`() {
        val result = OverlayPermissionHelper.evaluateAndNavigate(
            hasPermission = { false },
            launchSettings = { false }
        )

        assertEquals(OverlayPermissionNavigationResult.SettingsUnavailable, result)
    }

    @Test
    fun `launchWithFallbacks falls back to next candidate when primary throws ActivityNotFoundException`() {
        val attempted = mutableListOf<String>()

        val succeeded = OverlayPermissionHelper.launchWithFallbacks(
            candidateIntents = listOf(
                { "package_scoped_overlay" },
                { "general_overlay" },
                { "app_details" }
            ),
            starter = { candidate ->
                attempted.add(candidate)
                if (candidate == "package_scoped_overlay") {
                    throw ActivityNotFoundException("Not supported")
                }
            }
        )

        assertTrue(succeeded)
        assertEquals(listOf("package_scoped_overlay", "general_overlay"), attempted)
    }

    @Test
    fun `launchWithFallbacks returns false when all candidates throw`() {
        val attempted = mutableListOf<String>()

        val succeeded = OverlayPermissionHelper.launchWithFallbacks(
            candidateIntents = listOf(
                { "package_scoped_overlay" },
                { "general_overlay" },
                { "app_details" }
            ),
            starter = { candidate ->
                attempted.add(candidate)
                throw ActivityNotFoundException("Unavailable")
            }
        )

        assertFalse(succeeded)
        assertEquals(listOf("package_scoped_overlay", "general_overlay", "app_details"), attempted)
    }
}
