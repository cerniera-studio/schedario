package com.cerniera.schedario

import kotlin.math.pow

/** What things weigh against one another. Pure sums, so they're tested. */
object Hang {
    /** 0 to 1, for the small packs inside a folder and the pile in the hand. Pressed together, or a small folder beside 60 GB of film would show nothing at all. */
    fun weight(bytes: Long, heaviest: Long): Float = if (bytes <= 0) 0f else (bytes.toDouble() / maxOf(heaviest, 4_000_000_000L)).pow(.4).toFloat().coerceIn(0f, 1f)
}
