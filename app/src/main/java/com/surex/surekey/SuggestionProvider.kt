package com.surex.surekey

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

    /** Records a committed word so a provider can adapt to the user's vocabulary. */
    fun learnWord(word: String, previousWord: String? = null)
}

/** Safe default until an offline dictionary/ranker is connected. */
object NoOpSuggestionProvider : SuggestionProvider {
    override suspend fun suggest(
        composingWord: String,
        previousWord: String?,
        maxResults: Int
    ): List<String> = emptyList()

    override fun learnWord(word: String, previousWord: String?) = Unit
}
