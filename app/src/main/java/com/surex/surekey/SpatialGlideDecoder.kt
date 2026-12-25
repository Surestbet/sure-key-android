package com.surex.surekey

import kotlin.math.*

/** Offline geometric glide decoder: resamples a stroke and ranks lexical candidates by path fit and frequency. */
class SpatialGlideDecoder(private val dictionary: TrieDictionary, private val keyMap: QwertyKeyMap) : GlideDecoder {
    private val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private data class Pt(val x: Float, val y: Float)

    override fun onGesture(points: List<Pair<Float, Float>>, callback: (String?) -> Unit) {
        if (points.size < 2) { callback(null); return }
        val path = resample(points.map { Pt(it.first, it.second) }, 32)
        val start = nearest(path.first()) ?: run { callback(null); return }
        val end = nearest(path.last()) ?: run { callback(null); return }
        val trace = path.mapNotNull(::nearest).fold(StringBuilder()) { out, ch -> if (out.lastOrNull() != ch) out.append(ch); out }.toString()
        if (trace.length < 2) { callback(null); return }
        val candidates = dictionary.query(trace, 100).distinct().filter { word ->
            val first = keyCenter(word.first()) ?: return@filter false
            val last = keyCenter(word.last()) ?: return@filter false
            dist(first, path.first()) <= 1.5f && dist(last, path.last()) <= 1.5f
        }
        val best = candidates.minByOrNull { word ->
            val ideal = word.mapNotNull(::keyCenter)
            if (ideal.size < 2) return@minByOrNull Float.POSITIVE_INFINITY
            val shape = path.mapIndexed { i, point ->
                val t = i.toFloat() / (path.size - 1) * (ideal.size - 1)
                val j = floor(t).toInt().coerceIn(0, ideal.lastIndex - 1)
                val f = t - j
                val q = Pt(ideal[j].x + (ideal[j+1].x-ideal[j].x)*f, ideal[j].y + (ideal[j+1].y-ideal[j].y)*f)
                dist(point, q)
            }.average().toFloat()
            val lexical = word.zip(trace).sumOf { (a,b) -> keyMap.substitutionCost(a,b) }.toFloat() / max(1, min(word.length, trace.length))
            shape + lexical * .18f - ln(dictionary.frequencyOf(word).toDouble() + 1.0).toFloat() * .035f
        }
        callback(best)
    }

    private fun resample(input: List<Pt>, n: Int): List<Pt> {
        val cumulative = FloatArray(input.size)
        for (i in 1 until input.size) cumulative[i] = cumulative[i-1] + dist(input[i-1], input[i])
        val total = cumulative.last()
        if (total <= 0f) return List(n) { input.first() }
        return List(n) { k ->
            val target = total * k / (n - 1)
            var j = 1
            while (j < cumulative.lastIndex && cumulative[j] < target) j++
            val f = ((target-cumulative[j-1]) / (cumulative[j]-cumulative[j-1]).coerceAtLeast(.001f)).coerceIn(0f,1f)
            Pt(input[j-1].x+(input[j].x-input[j-1].x)*f, input[j-1].y+(input[j].y-input[j-1].y)*f)
        }
    }

    private fun nearest(p: Pt): Char? = rows.flatMapIndexed { row, chars ->
        chars.mapIndexed { col, ch -> ch to Pt(col + if (row==0) 0f else if (row==1) .5f else 1f, row.toFloat()) }
    }.minByOrNull { dist(it.second,p) }?.takeIf { dist(it.second,p)<=1.5f }?.first

    private fun keyCenter(c: Char): Pt? {
        rows.forEachIndexed { row, chars ->
            val col = chars.indexOf(c.lowercaseChar())
            if (col >= 0) return Pt(col + if (row==0) 0f else if (row==1) .5f else 1f, row.toFloat())
        }
        return null
    }
    private fun dist(a: Pt,b: Pt)=hypot(a.x-b.x,a.y-b.y)
}
