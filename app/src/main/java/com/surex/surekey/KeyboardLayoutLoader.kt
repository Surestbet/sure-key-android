package com.surex.surekey

import android.content.Context
import org.json.JSONObject

/** Loads editable key rows from assets/layouts/<layoutId>.json. */
class KeyboardLayoutLoader(context: Context) {
    private val appContext = context.applicationContext
    private val cache = HashMap<String, List<List<KeySpec>>?>()

    @Synchronized
    fun load(layoutId: String, shifted: Boolean = false): List<List<KeySpec>>? {
        val safeId = layoutId.lowercase().takeIf { it == "qwerty" || it == "azerty" } ?: "qwerty"
        val cacheKey = "$safeId:${if (shifted) 1 else 0}"
        if (cache.containsKey(cacheKey)) return cache[cacheKey]
        val loaded = runCatching {
            val source = appContext.assets.open("layouts/$safeId.json")
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val rows = JSONObject(source).getJSONArray("rows")
            buildList {
                for (r in 0 until rows.length()) {
                    val row = rows.getJSONArray(r)
                    val keys = buildList {
                        for (i in 0 until row.length()) {
                            val item = row.getJSONObject(i)
                            val code = item.optString("code")
                            val rawLabel = item.optString("label", code)
                            val label = if (shifted && roleIsStandard(item.optString("role", "STANDARD"))) rawLabel.uppercase() else rawLabel
                            val alt = item.optString("alt").takeIf { it.isNotBlank() }
                            val weight = item.optDouble("weight", 1.0).toFloat().coerceIn(0.5f, 4f)
                            val role = item.optString("role", "STANDARD").uppercase()
                            val kind = when (role) {
                                "MODIFIER", "SHIFT", "DELETE" -> KeyKind.MODIFIER
                                "NUMBER" -> KeyKind.NUMBER
                                else -> KeyKind.LETTER
                            }
                            // Keep the committed character in the same case as the visible key.
                            val value = when (role) {
                                "SHIFT" -> "⇧"
                                "DELETE" -> "⌫"
                                else -> {
                                    val rawValue = code.ifBlank { rawLabel }
                                    if (shifted && roleIsStandard(role)) rawValue.uppercase() else rawValue
                                }
                            }
                            if (label.isNotBlank()) add(KeySpec(label, value, kind, weight, alt, accentsFor(code)))
                        }
                    }
                    if (keys.isNotEmpty()) add(keys)
                }
            }.takeIf { it.isNotEmpty() }
        }.getOrNull()
        cache[cacheKey] = loaded
        return loaded
    }

    private fun roleIsStandard(role: String): Boolean = role.equals("STANDARD", ignoreCase = true)

    private fun accentsFor(code: String): List<String> = when (code.lowercase()) {
        "e" -> listOf("è", "é", "ê", "ë")
        "a" -> listOf("à", "á", "â", "ä", "æ")
        "i" -> listOf("ì", "í", "î", "ï")
        "o" -> listOf("ò", "ó", "ô", "ö", "œ")
        "u" -> listOf("ù", "ú", "û", "ü")
        "n" -> listOf("ñ")
        "c" -> listOf("ç")
        else -> emptyList()
    }
}
