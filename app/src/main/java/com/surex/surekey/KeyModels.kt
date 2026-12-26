package com.surex.surekey

data class KeySpec(
    val label: String,
    val value: String = label,
    val kind: KeyKind = KeyKind.LETTER,
    val weight: Float = 1f,
    val hint: String? = null,
    val accents: List<String> = emptyList()
)

enum class KeyKind { LETTER, MODIFIER, ACTION, SPACE, TOOLBAR, NUMBER }
enum class KeyboardMode { LETTERS, SYMBOLS, EXTENDED_SYMBOLS, NUMERIC }

object KeyboardLayouts {
    fun rows(mode: KeyboardMode, shift: Boolean, layoutSet: String = "qwerty"): List<List<KeySpec>> {
        return when (mode) {
            KeyboardMode.NUMERIC -> listOf(
                listOf("1", "2", "3").map { KeySpec(it, kind = KeyKind.NUMBER) },
                listOf("4", "5", "6").map { KeySpec(it, kind = KeyKind.NUMBER) },
                listOf("7", "8", "9").map { KeySpec(it, kind = KeyKind.NUMBER) },
                listOf(KeySpec("⌫", kind = KeyKind.MODIFIER), KeySpec("0", kind = KeyKind.NUMBER), KeySpec("↵", kind = KeyKind.ACTION))
            )
            KeyboardMode.LETTERS -> {
                val isAzerty = layoutSet.equals("azerty", ignoreCase = true)
                val firstLetters = if (isAzerty) "azertyuiop" else "qwertyuiop"
                val secondLetters = if (isAzerty) "qsdfghjklm" else "asdfghjkl"
                val thirdLetters = if (isAzerty) "wxcvbn" else "zxcvbnm"
                val firstHints = "1234567890"
                val secondHints = listOf("@", "#", "₦", "_", "&", "-", "+", "(", ")")
                val thirdHints = listOf("*", "\"", "'", ":", ";", "!", "?")
                val first = firstLetters.mapIndexed { i, c -> letter(c, shift, firstHints[i].toString()) }
                val second = secondLetters.mapIndexed { i, c -> letter(c, shift, secondHints.getOrNull(i)) }
                val third = listOf(KeySpec("⇧", kind = KeyKind.MODIFIER, weight = 1.5f)) +
                    thirdLetters.mapIndexed { i, c -> letter(c, shift, thirdHints.getOrNull(i)) } +
                    listOf(KeySpec("⌫", kind = KeyKind.MODIFIER, weight = 1.5f))
                listOf(first, second, third)
            }
            KeyboardMode.SYMBOLS -> listOf(
                "1234567890".map { KeySpec(it.toString(), kind = KeyKind.NUMBER) },
                listOf("@", "#", "₦", "_", "&", "-", "+", "(", ")").map { KeySpec(it) },
                listOf(KeySpec("=\\<", kind = KeyKind.MODIFIER, weight = 1.5f)) +
                    listOf("*", "\"", "'", ":", ";", "!", "?").map { KeySpec(it) } +
                    listOf(KeySpec("⌫", kind = KeyKind.MODIFIER, weight = 1.5f))
            )
            KeyboardMode.EXTENDED_SYMBOLS -> listOf(
                listOf("~", "|", "•", "√", "π", "÷", "×", "¶", "∆", "₦").map { KeySpec(it) },
                listOf("£", "€", "¥", "$", "¢", "^", "°", "=").map { KeySpec(it) },
                listOf(KeySpec("?123", kind = KeyKind.MODIFIER, weight = 1.5f)) +
                    listOf("_", "\\", "/", "<", ">", "[", "]").map { KeySpec(it) } +
                    listOf(KeySpec("⌫", kind = KeyKind.MODIFIER, weight = 1.5f))
            )
        }
    }

    fun bottomRow(mode: KeyboardMode, language: String, enterLabel: String): List<KeySpec> = listOf(
        KeySpec(if (mode == KeyboardMode.LETTERS) "?123" else if (mode == KeyboardMode.SYMBOLS) "=\\<" else "ABC", kind = KeyKind.MODIFIER, weight = 1.25f),
        KeySpec(",", kind = KeyKind.MODIFIER, weight = 0.8f),
        KeySpec("🌐", kind = KeyKind.MODIFIER, weight = 0.8f),
        KeySpec(language, kind = KeyKind.SPACE, weight = 3.3f),
        KeySpec(".", kind = KeyKind.MODIFIER, weight = 0.8f),
        KeySpec(enterLabel, kind = KeyKind.ACTION, weight = 1.25f)
    )

    private fun letter(c: Char, shift: Boolean, hint: String? = null): KeySpec {
        val accents = when (c) {
            'e' -> listOf("3", "è", "é", "ê", "ë")
            'a' -> listOf("à", "á", "â", "ä", "æ")
            'i' -> listOf("ì", "í", "î", "ï")
            'o' -> listOf("ò", "ó", "ô", "ö", "œ")
            'u' -> listOf("ù", "ú", "û", "ü")
            'n' -> listOf("ñ")
            'c' -> listOf("ç")
            else -> emptyList()
        }
        val value = if (shift) c.uppercaseChar().toString() else c.toString()
        return KeySpec(value, value, KeyKind.LETTER, hint = hint, accents = accents)
    }
}
