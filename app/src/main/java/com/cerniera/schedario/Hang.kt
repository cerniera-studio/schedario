package com.cerniera.schedario

import kotlin.math.pow

/** What things weigh against one another. Pure sums, so they're tested. */
object Hang {
    /** 0 to 1, for the small packs inside a folder and the pile in the hand. Pressed together, or a small folder beside 60 GB of film would show nothing at all. */
    fun weight(bytes: Long, heaviest: Long): Float = if (bytes <= 0) 0f else (bytes.toDouble() / maxOf(heaviest, 4_000_000_000L)).pow(.4).toFloat().coerceIn(0f, 1f)

    /** "2,800": two figures that mean something, never false precision. */
    fun about(n: Long): String { if (n < 20) return n.toString(); var p = 1L; while (n / p >= 100) p *= 10; return String.format(java.util.Locale.UK, "%,d", (n + p / 2) / p * p) }

    class Spot(val y: Float, val t: Float)
    /**
     * Where each pack lies, spread out: a line of [low] for its name, then its thickness on one straight scale, so
     * twice the files is twice the thickness. [least] is the most the page gives to thickness when there are too many
     * folders to see at once; then it rolls. Returns the packs and how high they stand together.
     */
    fun spread(sizes: List<Long>, room: Float, low: Float, gap: Float, least: Float, thin: Float): Pair<List<Spot>, Float> {
        val all = sizes.sumOf { it }.coerceAtLeast(1L); val spare = maxOf((room - sizes.size * (low + gap)) * .94f, least); var y = 0f
        val l = sizes.map { s -> val t = maxOf(thin, (s.toDouble() / all * spare).toFloat()); Spot(y + low, t).also { y += low + t + gap } }
        return l to y
    }
}
