package com.surex.surekey

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface SuggestionProvider {
    suspend fun suggest(
        composingWord: String,
        previousWord: String? = null,
        maxResults: Int = 3
    ): List<String>

    fun learnWord(word: String, previousWord: String? = null)
}

/**
 * Offline suggestions with lightweight next-word learning.
 * Bigram counts are kept in memory for the current keyboard process.
 */
class TrieSuggestionProvider(
    private val dictionary: TrieDictionary
) : SuggestionProvider {

    private val bigrams = HashMap<String, HashMap<String, Int>>()

    override suspend fun suggest(
        composingWord: String,
        previousWord: String?,
        maxResults: Int
    ): List<String> = withContext(Dispatchers.Default) {
        val limit = maxResults.coerceIn(1, 3)
        if (composingWord.isBlank()) {
            val previous = previousWord?.trim()?.lowercase()
                ?.takeIf { it.isNotEmpty() } ?: return@withContext emptyList()
            return@withContext synchronized(bigrams) {
                bigrams[previous]
                    ?.entries
                    ?.sortedByDescending { it.value }
                    ?.take(limit)
                    ?.map { it.key }
                    .orEmpty()
            }
        }
        dictionary.query(composingWord, limit)
    }

    override fun learnWord(word: String, previousWord: String?) {
        val clean = word.trim().lowercase()
        if (clean.length < 2 || !clean.all { it.isLetter() || it == '\'' }) return

        dictionary.boost(clean)

        val previous = previousWord?.trim()?.lowercase()
        if (!previous.isNullOrEmpty() && previous.length >= 2) {
            synchronized(bigrams) {
                val nextWords = bigrams.getOrPut(previous) { HashMap() }
                nextWords[clean] = (nextWords[clean] ?: 0) + 1
            }
        }
    }

    fun decodeGlide(points: List<Pair<Float, Float>>, callback: (String?) -> Unit) {
        SpatialGlideDecoder(dictionary, QwertyKeyMap).onGesture(points, callback)
    }

    /** Returns a correction only for an unknown word with an available candidate. */
    fun pickAutoCommit(typedWord: String, candidates: List<String>): String? {
        if (typedWord.length < 2 || candidates.isEmpty()) return null
        if (dictionary.containsExact(typedWord)) return null
        val best = candidates.first()
        return best.takeIf { editDistance(typedWord.lowercase(), it.lowercase()) <= 1 }
    }

    private fun editDistance(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 1) return 2
        var previous = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            val current = IntArray(b.length + 1)
            current[0] = i + 1
            for (j in b.indices) {
                current[j + 1] = minOf(
                    current[j] + 1,
                    previous[j + 1] + 1,
                    previous[j] + if (a[i] == b[j]) 0 else 1
                )
            }
            previous = current
        }
        return previous[b.length]
    }

    companion object {
        fun fromAsset(
            context: Context,
            assetName: String = "words_en.txt"
        ): TrieSuggestionProvider {
            val dictionary = TrieDictionary()
            runCatching {
                context.assets.open(assetName).use(dictionary::loadFromStream)
            }
            return TrieSuggestionProvider(dictionary)
        }
    }
}

/** Safe fallback for callers that do not have a dictionary. */
object NoOpSuggestionProvider : SuggestionProvider {
    override suspend fun suggest(
        composingWord: String,
        previousWord: String?,
        maxResults: Int
    ): List<String> = emptyList()

    override fun learnWord(word: String, previousWord: String?) = Unit
}

/** Backwards-compatible dictionary provider name. */
class OfflineSuggestionProvider(
    private val dictionary: TrieDictionary
) : SuggestionProvider {
    private val delegate = TrieSuggestionProvider(dictionary)

    override suspend fun suggest(
        composingWord: String,
        previousWord: String?,
        maxResults: Int
    ): List<String> = delegate.suggest(composingWord, previousWord, maxResults)

    override fun learnWord(word: String, previousWord: String?) =
        delegate.learnWord(word, previousWord)

    companion object {
        fun fromAssets(
            context: Context,
            assetName: String = "words_en.txt"
        ): OfflineSuggestionProvider {
            val dictionary = TrieDictionary()
            runCatching {
                context.assets.open(assetName).use(dictionary::loadFromStream)
            }
            return OfflineSuggestionProvider(dictionary)
        }
    }
}
