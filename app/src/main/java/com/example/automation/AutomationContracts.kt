package com.example.automation

import android.os.SystemClock
import com.example.data.model.GestureCommand
import com.example.data.model.GestureResult
import kotlin.random.Random

/**
 * Abstraction for dispatching gestures so [AutomationScheduler] remains fully decoupled
 * from Android [android.accessibilityservice.AccessibilityService] and easily unit-testable.
 */
fun interface GestureDispatcher {
    suspend fun dispatch(command: GestureCommand): GestureResult
}

/**
 * Monotonic elapsed-time source abstracted for deterministic scheduler testing.
 */
fun interface TimeProvider {
    fun elapsedRealtimeMs(): Long
}

/**
 * Default production monotonic clock backed by [SystemClock.elapsedRealtime].
 */
object SystemTimeProvider : TimeProvider {
    override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()
}

/**
 * Random source returning values in [-1.0, 1.0] for optional timing/coordinate variation.
 * Abstracted so unit tests can assert deterministic variation boundaries.
 */
fun interface RandomSource {
    fun nextSignedUnit(): Double
}

/**
 * Default production random source using Kotlin's thread-safe [Random.Default].
 */
object DefaultRandomSource : RandomSource {
    override fun nextSignedUnit(): Double = Random.Default.nextDouble(-1.0, 1.0)
}
