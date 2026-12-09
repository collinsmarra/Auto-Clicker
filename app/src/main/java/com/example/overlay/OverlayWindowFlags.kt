package com.example.overlay

import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.WindowManager

/**
 * Centralizes Android version-safe [WindowManager.LayoutParams] creation and touch-passthrough
 * flag transitions for floating overlays.
 */
object OverlayWindowFlags {

    /**
     * Base flags for an interactive floating view (control bar or draggable target marker)
     * that must not steal keyboard focus from underlying apps.
     */
    const val INTERACTIVE_OVERLAY_FLAGS: Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    /**
     * Flags for passive visual-only overlay layers (such as swipe connector lines)
     * that must never intercept touch events.
     */
    const val PASSIVE_OVERLAY_FLAGS: Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    /**
     * Flags for modal settings cards shown over other apps that need soft keyboard input.
     */
    const val MODAL_OVERLAY_FLAGS: Int =
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_DIM_BEHIND

    /**
     * Returns the correct overlay window type for [sdkInt]:
     * - API 26+: [WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY]
     * - API 24–25: deprecated [WindowManager.LayoutParams.TYPE_PHONE]
     */
    @Suppress("DEPRECATION")
    fun resolveOverlayWindowType(sdkInt: Int = Build.VERSION.SDK_INT): Int {
        return if (sdkInt >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    /**
     * Pure bitmask helper that adds or removes [WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE]
     * so target markers pass simulated gestures straight through to the underlying app
     * during execution and become draggable again when paused or stopped.
     */
    fun applyTouchPassthrough(currentFlags: Int, passthroughEnabled: Boolean): Int {
        return if (passthroughEnabled) {
            currentFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            currentFlags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
    }

    fun isTouchPassthroughEnabled(flags: Int): Boolean =
        (flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0

    fun createControlPanelParams(initialX: Int, initialY: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            resolveOverlayWindowType(),
            INTERACTIVE_OVERLAY_FLAGS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }
    }

    fun createMarkerParams(
        sizePx: Int,
        initialX: Int,
        initialY: Int,
        touchPassthrough: Boolean = false
    ): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            sizePx,
            sizePx,
            resolveOverlayWindowType(),
            applyTouchPassthrough(INTERACTIVE_OVERLAY_FLAGS, touchPassthrough),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }
    }

    fun createFullScreenConnectorParams(): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            resolveOverlayWindowType(),
            PASSIVE_OVERLAY_FLAGS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
    }

    fun createModalDialogParams(): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            resolveOverlayWindowType(),
            MODAL_OVERLAY_FLAGS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            dimAmount = 0.45f
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
    }
}
