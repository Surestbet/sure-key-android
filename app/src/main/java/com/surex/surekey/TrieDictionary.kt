package com.surex.surekey

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min

/**
 * Compact trie-backed dictionary for prefix completion and typo correction.
 * Dictionary assets use one entry per line: word frequency.
 */
class TrieDictionary {
    private class Node {
        val children = HashMap<Char, Node>(4)
        var word: String? = null
        var frequency: Int = 0
    }

    private val root = Node()

    fun insert(rawWord: String, frequency: Int) {
        val word = rawWord.trim().lowercase()
        if (word.isEmpty() || !word.all { it.isLetter() || it == '\'' }) return
        var current = root
        for (ch in word) current = current.children.getOrPut(ch) { Node() }
        current.word = word
        if (frequency > current.frequency) current.frequency = frequency
    }

    fun boost(rawWord: String, delta: Int = 250) {
        val word = rawWord.trim().lowercase()
        if (word.length < 2 || !word.all { it.isLetter() || it == '\'' }) return
        var current = root
        for (ch in word) current = current.children.getOrPut(ch) { Node() }
        current.word = word
        current.frequency = (current.frequency + delta).coerceAtMost(1_000_000)
    }

    fun loadFromStream(input: InputStream) {
        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
            lines.forEach { line ->
                val trimmed = line.trim()
                if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
                    val parts = trimmed.split(Regex("\\s+"))
                    insert(parts[0], parts.getOrNull(1)?.toIntOrNull() ?: 100)
                }
            }
        }
    }

    fun containsExact(rawWord: String): Boolean =
        findNode(rawWord.trim().lowercase())?.word != null

    fun query(rawInput: String, maxResults: Int = 3): List<String> {
        val input = rawInput.trim().lowercase()
        if (input.isEmpty() || maxResults <= 0) return emptyList()
        val maxCost = when {
            input.length <= 2 -> 0.0
            input.length <= 5 -> 1.0
            else -> 2.0
        }
        val scored = HashMap<String, Double>()
        findNode(input)?.let { collectPrefixWords(it, 6, input.length, scored) }
        if (maxEdits > 0) {
            val initialRow = DoubleArray(input.length + 1) { it * QwertyKeyMap.INDEL_COST }
            for ((ch, child) in root.children) {
                searchFuzzy(child, ch, null, input, null, initialRow, maxCost, scored)
            }
        }
        return scored.entries.sortedByDescending { it.value }.take(maxResults)
            .map { preserveCase(rawInput, it.key) }
    }

    private fun findNode(prefix: String): Node? {
        var current = root
        for (ch in prefix) current = current.children[ch] ?: return null
        return current
    }

    private fun collectPrefixWords(
        node: Node, depthLeft: Int, inputLength: Int, out: MutableMap<String, Double>
    ) {
        node.word?.let { word ->
            val extra = (word.length - inputLength).coerceAtLeast(0)
            val score = ln(node.frequency.toDouble() + 1.0) -
                (extra * 0.85) + if (extra == 0) 6.0 else 0.0
            out[word] = maxOf(out[word] ?: Double.NEGATIVE_INFINITY, score)
        }
        if (depthLeft == 0) return
        node.children.values.forEach { collectPrefixWords(it, depthLeft - 1, inputLength, out) }
    }

    private fun searchFuzzy(
        node: Node, ch: Char, prevChar: Char?, target: String,
        prevPrevRow: DoubleArray?, prevRow: DoubleArray, maxCost: Double,
        scored: MutableMap<String, Double>
    ) {
        val currentRow = DoubleArray(target.length + 1)
        currentRow[0] = prevRow[0] + QwertyKeyMap.INDEL_COST
        var rowMin = currentRow[0]
        for (col in 1..target.length) {
            val targetChar = target[col - 1]
            val substitution = QwertyKeyMap.substitutionCost(targetChar, ch)
            var best = min(
                currentRow[col - 1] + QwertyKeyMap.INDEL_COST,
                min(
                    prevRow[col] + QwertyKeyMap.INDEL_COST,
                    prevRow[col - 1] + substitution
                )
            )
            if (prevPrevRow != null && prevChar != null && col > 1 &&
                ch == target[col - 2] && prevChar == targetChar
            ) best = min(best, prevPrevRow[col - 2] + QwertyKeyMap.TRANSPOSITION_COST)
            currentRow[col] = best
            rowMin = min(rowMin, best)
        }
        val distance = currentRow[target.length]
        node.word?.let { word ->
            if (distance <= maxCost &&
                abs(word.length - target.length) * QwertyKeyMap.INDEL_COST <= maxCost
            ) {
                val score = ln(node.frequency.toDouble() + 1.0) - distance * 4.5
                scored[word] = maxOf(scored[word] ?: Double.NEGATIVE_INFINITY, score)
            }
        }
        if (rowMin <= maxCost) {
            node.children.forEach { (next, child) ->
                searchFuzzy(child, next, ch, target, prevRow, currentRow, maxEdits, scored)
            }
        }
    }

    private fun preserveCase(typed: String, candidate: String): String = when {
        typed.length > 1 && typed.all { it.isUpperCase() } -> candidate.uppercase()
        typed.firstOrNull()?.isUpperCase() == true ->
            candidate.replaceFirstChar { it.titlecase() }
        else -> candidate
    }
}
