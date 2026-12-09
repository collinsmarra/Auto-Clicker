package com.example.automation

/**
 * Safe operational defaults and Android API constraints for gesture automation.
 */
object AutomationConstants {
    /** Minimum allowed interval in standard mode to prevent CPU spin / event queue flooding. */
    const val DEFAULT_MIN_INTERVAL_MS: Long = 10L

    /** Enforced minimum interval when Battery Saver Mode is enabled. */
    const val BATTERY_SAVER_MIN_INTERVAL_MS: Long = 100L

    /** Minimum valid stroke duration accepted by Android GestureDescription. */
    const val MIN_GESTURE_DURATION_MS: Long = 1L

    /** Maximum stroke duration supported by Android GestureDescription.getMaxGestureDuration(). */
    const val MAX_GESTURE_DURATION_MS: Long = 60_000L

    /** Default tap hold duration in milliseconds. */
    const val DEFAULT_TAP_HOLD_MS: Long = 40L

    /** Default linear swipe duration in milliseconds. */
    const val DEFAULT_SWIPE_DURATION_MS: Long = 300L

    /** Default low-battery auto-stop threshold percentage. */
    const val DEFAULT_LOW_BATTERY_THRESHOLD_PERCENT: Int = 15

    /** Maximum consecutive cancelled gestures before halting to protect device responsiveness. */
    const val MAX_CONSECUTIVE_CANCELLED_GESTURES: Int = 5

    /** Maximum supported actions per script for memory safety on low-end devices. */
    const val MAX_ACTIONS_PER_SCRIPT: Int = 200
}
