package com.cerniera.schedario

import kotlin.math.cosh
import kotlin.math.min
import kotlin.math.pow

/**
 * How a line hangs (Catena, 27 Dec 2026). A folder is a line strung from the crease, and what it holds makes
 * it sag, as a chain does under its own weight: Gaudí's curve, doing a job. Pure sums, so they're tested.
 */
object Hang {
    private const val A = 1.5
    /** 0 at both ends, 1 at the lowest point: a true catenary. */
    fun at(u: Float): Float = ((cosh(A) - cosh(A * (2 * u - 1))) / (cosh(A) - 1)).toFloat()
    /** Drawn aside at [b] as a finger draws a string: 1 under the finger, 0 at the ends. */
    fun pluck(u: Float, b: Float): Float = min(u / b, (1 - u) / (1 - b)).coerceAtLeast(0f).pow(.8f)

    /**
     * 0 to 1. One measure for the whole phone, set by its heaviest folder, so a heavier one always hangs
     * deeper. Pressed together, or a small folder beside 60 GB of film would show nothing at all.
     */
    fun weight(bytes: Long, heaviest: Long): Float = if (bytes <= 0) 0f else (bytes.toDouble() / maxOf(heaviest, 4_000_000_000L)).pow(.4).toFloat().coerceIn(0f, 1f)

    class Spot(val col: Int, val y: Float, val h: Float, val sag: Float)
    /**
     * Where each line goes: into the shorter column, in order, with the deepest sag that lets all of them be
     * seen at once. Never so shallow that the weight can't be read: below [short] the page
     * scrolls instead.
     */
    fun place(w: List<Float>, cols: Int, room: Float, low: Float, most: Float, short: Float): Pair<List<Spot>, Float> {
        fun lay(k: Float): Pair<List<Spot>, Float> { val at = FloatArray(cols); val l = w.map { val h = low + k * it; val c = at.indices.minBy { i -> at[i] }; val y = at[c]; at[c] += h; Spot(c, y, h, k * it) }; return l to (at.maxOrNull() ?: 0f) }
        if (lay(short).second > room) return lay(short)
        var a = 0f; var b = most; repeat(16) { val m = (a + b) / 2; if (lay(m).second <= room) a = m else b = m }
        return lay(a)
    }

    /** "2,800": two figures that mean something, never false precision. */
    fun about(n: Long): String { if (n < 20) return n.toString(); var p = 1L; while (n / p >= 100) p *= 10; return String.format(java.util.Locale.UK, "%,d", (n + p / 2) / p * p) }
}
