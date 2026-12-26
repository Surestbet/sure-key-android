package com.surex.surekey

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lightweight, fully on-device writing helpers.
 *
 * This deliberately uses local spelling data and conservative language rules
 * rather than a cloud LLM. It never opens a network connection or uploads text.
 */
object OfflineWritingAssistant {
    private val commonCorrections = mapOf(
        "i" to "I",
        "im" to "I'm",
        "ive" to "I've",
        "ill" to "I'll",
        "dont" to "don't",
        "doesnt" to "doesn't",
        "didnt" to "didn't",
        "cant" to "can't",
        "wont" to "won't",
        "isnt" to "isn't",
        "arent" to "aren't",
        "wasnt" to "wasn't",
        "werent" to "weren't",
        "havent" to "haven't",
        "hasnt" to "hasn't",
        "couldnt" to "couldn't",
        "wouldnt" to "wouldn't",
        "shouldnt" to "shouldn't",
        "thats" to "that's",
        "whats" to "what's",
        "youre" to "you're",
        "theyre" to "they're",
        "weve" to "we've",
        "thier" to "their",
        "teh" to "the",
        "recieve" to "receive",
        "seperate" to "separate",
        "definately" to "definitely",
        "becuase" to "because",
        "occured" to "occurred",
        "adress" to "address",
        "untill" to "until"
    )

    suspend fun fixGrammar(text: String, dictionary: TrieSuggestionProvider?): String =
        withContext(Dispatchers.Default) {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return@withContext ""
            val matches = Regex("[A-Za-z']+|[^A-Za-z']+").findAll(trimmed)
            val pieces = ArrayList<String>(matches.count())
            for (match in matches) {
                val token = match.value
                if (token.firstOrNull()?.isLetter() != true) {
                    pieces.add(token)
                } else {
                    val lower = token.lowercase()
                    val known = commonCorrections[lower]
                    val spelling = known ?: if (dictionary != null && lower.length >= 4) {
                        val candidates = dictionary.suggest(lower, null, 1)
                        dictionary.pickAutoCommit(lower, candidates)
                    } else null
                    pieces.add(preserveCase(token, spelling ?: token))
                }
            }
            val corrected = pieces.joinToString("")
            improvePunctuation(corrected)
        }

    fun suggestReply(message: String): String {
        val clean = message.trim().trimEnd('.', '!', '?')
        if (clean.isBlank()) return "Thanks for your message."
        val lower = clean.lowercase()
        return when {
            listOf("how are you", "how you dey", "how far", "how body").any(lower::contains) ->
                "I'm doing well, thank you. How about you?"
            listOf("thank you", "thanks", "i appreciate", "well done").any(lower::contains) ->
                "You're welcome. I appreciate you too."
            listOf("sorry", "apolog", "my bad").any(lower::contains) ->
                "No problem. I understand. Thanks for letting me know."
            listOf("are you available", "are you free", "can we meet", "when can we").any(lower::contains) ->
                "Yes, I can make time. What time works best for you?"
            listOf("call me", "give me a call", "phone me").any(lower::contains) ->
                "Alright, I'll give you a call when I'm available."
            listOf("send", "share", "forward").any(lower::contains) ->
                "Alright, I'll check and get that across to you."
            listOf("where are you", "you dey where", "how far you dey").any(lower::contains) ->
                "I'm around. Where would you like us to meet?"
            listOf("good morning", "good afternoon", "good evening").any(lower::contains) ->
                "Good day! Hope you're doing well."
            clean.endsWith("?") ->
                "Thanks for asking. Let me check and get back to you shortly."
            listOf("urgent", "important", "asap").any(lower::contains) ->
                "I understand it's important. I'll look into it and get back to you shortly."
            else -> "Thanks for letting me know. I'll review this and get back to you."
        }
    }

    private fun improvePunctuation(value: String): String {
        var result = value.replace(Regex("[ \\t]+"), " ")
            .replace(Regex(" +([,.!?;:])"), "$1")
            .replace(Regex("([.!?]){2,}"), "$1")
            .trim()
        if (result.isNotEmpty()) {
            result = result.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            if (result.last() !in ".!?") result += "."
        }
        return result
    }

    private fun preserveCase(original: String, replacement: String): String = when {
        original.all { !it.isLetter() || it.isUpperCase() } -> replacement.uppercase()
        original.firstOrNull()?.isUpperCase() == true -> replacement.replaceFirstChar { it.titlecase() }
        else -> replacement
    }
}
