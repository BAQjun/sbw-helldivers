package com.example.sbwhelldiver.client

/**
 * Moves a 0..1 style weight toward a target at a fixed speed, completing in the given number of
 * game ticks. Predictable timing matters here: the hand-over to the gun animation happens exactly
 * when the carrier has finished travelling.
 */
internal class Eased {
    private var value = 0f
    private var last = Double.NaN

    fun sample(now: Double, target: Float, ticks: Double): Float {
        if (last.isNaN()) {
            last = now
            value = target
            return value
        }
        val step = (now - last).coerceIn(0.0, 2.0)
        last = now
        val rate = if (ticks <= 0.0) 1f else (step / ticks).toFloat()
        val delta = target - value
        value += if (delta > rate) rate else if (delta < -rate) -rate else delta
        return value
    }

    fun current(): Float = value
}
