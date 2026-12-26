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

    fun frequencyOf(rawWord: String): Int = findNode(rawWord.trim().lowercase())?.frequency ?: 0

    fun containsExact(rawWord: String): Boolean =
        findNode(rawWord.trim().lowercase())?.word != null

    fun query(rawInput: String, maxResults: Int = 3): List<String> {
        val input = rawInput.trim().lowercase()
        if (input.isEmpty() || maxResults <= 0) return emptyList()

        val maxCost = when {
            input.length <= 2 -> 0.0
            input.length <= 5 -> 1.35
            else -> 2.35
        }
        val scored = HashMap<String, Double>()
        val prefixNode = findNode(input)
        if (prefixNode != null) {
            collectPrefixWords(prefixNode, depthLeft = 8, inputLength = input.length, scored)
            if (prefixNode.word != null) scored[input] = 1_000_000.0
        }

        // Prefix completions are cheap and generally more reliable. Run the
        // slower fuzzy search only when the prefix does not fill the bar.
        if (input.length >= 4 && maxCost > 0.0 && scored.size < maxResults) {
            val initialRow = DoubleArray(input.length + 1) { it * QwertyKeyMap.INDEL_COST }
            val visitedNodes = intArrayOf(0)
            for ((ch, child) in root.children) {
                searchFuzzy(
                    node = child,
                    ch = ch,
                    prevChar = null,
                    target = input,
                    prevPrevRow = null,
                    prevRow = initialRow,
                    maxCost = maxCost,
                    scored = scored,
                    visitedNodes = visitedNodes
                )
                if (visitedNodes[0] >= 3000) break
            }
        }

        return scored.entries
            .sortedByDescending { it.value }
            .take(maxResults)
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
            out[word] = maxOf(out[word] ?: Double.NEGATIVE_INFINITY, score + 12.0)
        }
        if (depthLeft == 0) return
        for (child in node.children.values) {\n            if (out.size >= 60) break\n            collectPrefixWords(child, depthLeft - 1, inputLength, out)\n        }
    }

    private fun searchFuzzy(
        node: Node,
        ch: Char,
        prevChar: Char?,
        target: String,
        prevPrevRow: DoubleArray?,
        prevRow: DoubleArray,
        maxCost: Double,
        scored: MutableMap<String, Double>,
        visitedNodes: IntArray
    ) {
        if (++visitedNodes[0] > 3000) return
        val cols = target.length + 1
        val currentRow = DoubleArray(cols)
        currentRow[0] = prevRow[0] + QwertyKeyMap.INDEL_COST

        var rowMin = currentRow[0]
        for (col in 1 until cols) {
            val targetChar = target[col - 1]
            val insertCost = currentRow[col - 1] + QwertyKeyMap.INDEL_COST
            val deleteCost = prevRow[col] + QwertyKeyMap.INDEL_COST
            val subCost = prevRow[col - 1] + QwertyKeyMap.substitutionCost(targetChar, ch)
            var best = min(insertCost, min(deleteCost, subCost))

            if (prevPrevRow != null && prevChar != null && col > 1 &&
                ch == target[col - 2] && prevChar == targetChar) {
                best = min(best, prevPrevRow[col - 2] + QwertyKeyMap.TRANSPOSITION_COST)
            }
            currentRow[col] = best
            if (best < rowMin) rowMin = best
        }

        val editCost = currentRow[cols - 1]
        val word = node.word
        if (word != null && editCost <= maxCost && abs(word.length - target.length) <= 2) {
            val frequencyScore = ln(node.frequency.toDouble() + 1.0)
            val score = frequencyScore - (editCost * 4.5)
            scored[word] = maxOf(scored[word] ?: Double.NEGATIVE_INFINITY, score)
        }

        if (rowMin <= maxCost && visitedNodes[0] < 3000) {
            for ((nextChar, child) in node.children) {
                searchFuzzy(
                    node = child,
                    ch = nextChar,
                    prevChar = ch,
                    target = target,
                    prevPrevRow = prevRow,
                    prevRow = currentRow,
                    maxCost = maxCost,
                    scored = scored,
                    visitedNodes = visitedNodes
                )
                if (visitedNodes[0] >= 12000) break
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
