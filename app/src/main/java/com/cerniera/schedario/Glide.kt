package com.cerniera.schedario

import kotlin.math.abs
import kotlin.math.exp

/**
 * How a pane settles once a finger lets go: a critically damped spring that starts at the finger's own
 * speed, so there's no change of pace to feel and no fixed length to wait out. Distances in px, speeds
 * in px a second. The same one carries the pictures in the viewer.
 */
class Glide(private val from: Float, val to: Float, speed: Float) {
    private val d = from - to
    private val c: Float
    init {
        // Never fast enough to fly past the end by more than a breath
        val most = RATE * abs(d) + 60f
        c = speed.coerceIn(-most, most) + RATE * d
    }
    fun at(seconds: Float) = to + (d + c * seconds) * exp(-RATE * seconds)
    fun done(seconds: Float) = seconds > 0.08f && abs(at(seconds) - to) < 0.5f

    companion object {
        const val RATE = 17f

        /**
         * Which way a released swipe goes: a flick, wherever the finger was heading; a held one, on
         * past a third of the way. [flick] is the speed that counts as one, in px a second.
         */
        fun onward(moved: Float, width: Float, speed: Float, flick: Float, there: Boolean = false) = when {
            speed > flick -> true
            speed < -flick -> false
            // A third of the way is enough of a hint, whichever side it set out from
            else -> moved > width * if (there) .67f else .33f
        }

        /** The soft give past the last pane: less and less for the same pull. */
        fun give(over: Float, width: Float): Float { val p = over * 0.33f; return p * width / (width + abs(p) * 1.6f) }
    }
}
