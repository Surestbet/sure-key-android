package com.surex.surekey

import android.content.Context

/**
 * Supplies up to three candidates for the active composing word.
 * The first candidate is the preferred (center) suggestion.
 */
interface SuggestionProvider {
    suspend fun suggest(
        composingWord: String,
        previousWord: String? = null,
        maxResults: Int = 3
    ): List<String>

    fun learnWord(word: String, previousWord: String? = null)
}

/** Dictionary-backed offline provider. User-learned words are boosted in memory. */
class OfflineSuggestionProvider(
    private val dictionary: TrieDictionary
) : SuggestionProvider {
    override suspend fun suggest(
        composingWord: String,
        previousWord: String?,
        maxResults: Int
    ): List<String> = dictionary.query(composingWord, maxResults.coerceIn(1, 3))

    override fun learnWord(word: String, previousWord: String?) {
        dictionary.boost(word)
    }

    companion object {
        fun fromAssets(context: Context, assetName: String = "dictionary.txt"): OfflineSuggestionProvider {
            val dictionary = TrieDictionary()
            runCatching {
                context.assets.open(assetName).use(dictionary::loadFromStream)
            }
            return OfflineSuggestionProvider(dictionary)
        }
    }
}

/** Safe default until a dictionary-backed provider is constructed. */
object NoOpSuggestionProvider : SuggestionProvider {
    override suspend fun suggest(
        composingWord: String,
        previousWord: String?,
        maxResults: Int
    ): List<String> = emptyList()

    override fun learnWord(word: String, previousWord: String?) = Unit
}
