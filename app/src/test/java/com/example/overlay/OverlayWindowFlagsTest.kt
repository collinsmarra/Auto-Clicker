package com.example.overlay

import android.os.Build
import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayWindowFlagsTest {

    @Test
    fun `resolves TYPE_APPLICATION_OVERLAY on API 26+ and TYPE_PHONE on API 24-25`() {
        @Suppress("DEPRECATION")
        assertEquals(
            WindowManager.LayoutParams.TYPE_PHONE,
            OverlayWindowFlags.resolveOverlayWindowType(Build.VERSION_CODES.N)
        )
        @Suppress("DEPRECATION")
        assertEquals(
            WindowManager.LayoutParams.TYPE_PHONE,
            OverlayWindowFlags.resolveOverlayWindowType(Build.VERSION_CODES.N_MR1)
        )
        assertEquals(
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            OverlayWindowFlags.resolveOverlayWindowType(Build.VERSION_CODES.O)
        )
        assertEquals(
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            OverlayWindowFlags.resolveOverlayWindowType(36)
        )
    }

    @Test
    fun `toggles FLAG_NOT_TOUCHABLE cleanly without altering other WindowManager flags`() {
        val interactive = OverlayWindowFlags.INTERACTIVE_OVERLAY_FLAGS
        assertFalse(OverlayWindowFlags.isTouchPassthroughEnabled(interactive))

        val passthrough = OverlayWindowFlags.applyTouchPassthrough(interactive, true)
        assertTrue(OverlayWindowFlags.isTouchPassthroughEnabled(passthrough))
        assertTrue((passthrough and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)
        assertTrue((passthrough and WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN) != 0)

        val restored = OverlayWindowFlags.applyTouchPassthrough(passthrough, false)
        assertFalse(OverlayWindowFlags.isTouchPassthroughEnabled(restored))
        assertEquals(interactive, restored)
    }

    @Test
    fun `passive overlay flags always include FLAG_NOT_TOUCHABLE and FLAG_NOT_FOCUSABLE`() {
        val passive = OverlayWindowFlags.PASSIVE_OVERLAY_FLAGS
        assertTrue(OverlayWindowFlags.isTouchPassthroughEnabled(passive))
        assertTrue((passive and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)
    }
}
