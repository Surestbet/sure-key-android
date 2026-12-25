package com.surex.surekey

import kotlin.math.hypot

/**
 * Physical QWERTY key positions used to make nearby-key typos cheaper
 * than substitutions between distant keys.
 */
object QwertyKeyMap {

    private data class KeyPos(val x: Double, val y: Double)

    private val positions: Map<Char, KeyPos> = buildMap {
        "qwertyuiop".forEachIndexed { idx, ch ->
            put(ch, KeyPos(x = idx.toDouble(), y = 0.0))
        }
        "asdfghjkl".forEachIndexed { idx, ch ->
            put(ch, KeyPos(x = idx + 0.5, y = 1.0))
        }
        "zxcvbnm".forEachIndexed { idx, ch ->
            put(ch, KeyPos(x = idx + 1.5, y = 2.0))
        }
    }

    /** Lower cost means a more plausible typing error. */
    fun substitutionCost(typed: Char, expected: Char): Double {
        val a = typed.lowercaseChar()
        val b = expected.lowercaseChar()
        if (a == b) return 0.0

        val posA = positions[a] ?: return 1.0
        val posB = positions[b] ?: return 1.0
        val dist = hypot(posA.x - posB.x, posA.y - posB.y)

        return when {
            dist <= 1.25 -> 0.45 + (dist - 1.0).coerceAtLeast(0.0) * 0.25
            dist <= 2.25 -> 0.85
            else -> (1.0 + (dist - 2.25) * 0.08).coerceAtMost(1.35)
        }
    }

    const val TRANSPOSITION_COST: Double = 0.65
    const val INDEL_COST: Double = 1.0
}
