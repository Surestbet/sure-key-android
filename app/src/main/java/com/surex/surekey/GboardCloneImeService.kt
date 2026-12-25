package com.surex.surekey

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class GboardCloneImeService : InputMethodService() {
    private var board: GboardCloneKeyboardView? = null
    private val suggestionProvider by lazy { TrieSuggestionProvider.fromAsset(this) }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val committedBuffer = StringBuilder()
    private var previousCommittedWord: String? = null
    private var lastLetterTime = 0L
    private var passwordField = false
    private val recentGesturePoints = mutableListOf<Pair<Float, Float>>()
    private var suggestionRequest = 0

    override fun onCreateInputView(): View {
        val prefs = getSharedPreferences("surekey", Context.MODE_PRIVATE)
        return GboardCloneKeyboardView(
            this,
            commit = { value ->
                currentInputConnection?.commitText(value, 1)
                trackCommittedText(value)
                if (value.length == 1 && value[0].isLetter()) lastLetterTime = SystemClock.uptimeMillis()
                refreshSuggestions()
            },
            action = { action ->
                if (action == "DOUBLE_SPACE") doubleSpace()
                else if (action == "ENTER") sendEnter()
                refreshSuggestions()
            },
            toolbar = { item ->
                when {
                    item.startsWith("SUGGEST:") -> applySuggestion(item.removePrefix("SUGGEST:"))
                    item == "⚙" -> startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    item == "▤" -> pasteClipboard()
                    item == "☻" -> Toast.makeText(this, "Emoji panel is being added", Toast.LENGTH_SHORT).show()
                }
            },
            cursor = { delta -> moveCursor(delta) },
            delete = { whole ->
                delete(whole)
                refreshSuggestions()
            }
        ).also {
            board = it
            it.dark = prefs.getBoolean("dark", true)
            it.showKeyBorders = prefs.getBoolean("show_key_borders", true)
            it.accent = try {
                Color.parseColor(prefs.getString("accent_color", "#6750A4"))
            } catch (_: Exception) { Color.rgb(103, 80, 164) }
            it.language = prefs.getString("keyboard_language", "EN") ?: "EN"
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        suggestionRequest++
        committedBuffer.clear()
        previousCommittedWord = null
        val type = attribute?.inputType ?: 0
        val cls = type and android.text.InputType.TYPE_MASK_CLASS
        val variation = type and android.text.InputType.TYPE_MASK_VARIATION
        passwordField =
            (cls == android.text.InputType.TYPE_CLASS_TEXT && variation == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD) ||
            (cls == android.text.InputType.TYPE_CLASS_NUMBER && variation == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        board?.suggestions = emptyList()
        board?.mode = if (cls == android.text.InputType.TYPE_CLASS_NUMBER && !passwordField) KeyboardMode.NUMERIC else KeyboardMode.LETTERS
        val action = attribute?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        board?.enterLabel = when (action) {
            EditorInfo.IME_ACTION_SEARCH -> "⌕"
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_SEND -> "➤"
            EditorInfo.IME_ACTION_NEXT -> "→"
            EditorInfo.IME_ACTION_DONE -> "✓"
            else -> "↵"
        }
        board?.invalidate()
    }

    private fun refreshSuggestions() {
        val view = board ?: return
        if (passwordField || view.mode != KeyboardMode.LETTERS) {
            view.suggestions = emptyList()
            return
        }
        val before = currentInputConnection?.getTextBeforeCursor(100, 0)?.toString().orEmpty()
        val composing = before.takeLastWhile { it.isLetter() || it == '\'' }
        val previous = if (composing.isNotEmpty()) {
            before.dropLast(composing.length).trimEnd().takeLastWhile { it.isLetter() || it == '\'' }
        } else {
            before.trimEnd().takeLastWhile { it.isLetter() || it == '\'' }
        }.ifBlank { null }
        val request = ++suggestionRequest
        serviceScope.launch {
            val result = runCatching {
                suggestionProvider.suggest(composing, previous, 3)
            }.getOrDefault(emptyList())
            if (request == suggestionRequest && board === view && !passwordField) {
                view.suggestions = result
            }
        }
    }

    private fun applySuggestion(word: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(100, 0)?.toString().orEmpty()
        val composing = before.takeLastWhile { it.isLetter() || it == '\'' }
        if (composing.isNotEmpty()) ic.deleteSurroundingText(composing.length, 0)
        ic.commitText("$word ", 1)
        trackCommittedText("$word ")
        refreshSuggestions()
    }

    private fun trackCommittedText(value: String) {
        value.forEach { ch ->
            if (ch.isLetter() || ch == '\'') committedBuffer.append(ch)
            else if (committedBuffer.isNotEmpty()) {
                val word = committedBuffer.toString()
                if (!passwordField) suggestionProvider.learnWord(word, previousCommittedWord)
                previousCommittedWord = word
                committedBuffer.clear()
            }
        }
    }

    private fun doubleSpace() {
        val ic = currentInputConnection ?: return
        if (SystemClock.uptimeMillis() - lastLetterTime > 300) {
            ic.commitText(" ", 1)
            refreshSuggestions()
            return
        }
        if (ic.getTextBeforeCursor(1, 0)?.toString() == " ") {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            board?.shifted = true
        } else ic.commitText(" ", 1)
        refreshSuggestions()
    }

    private fun sendEnter() {
        val ic = currentInputConnection ?: return
        val action = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) ic.performEditorAction(action)
        else ic.commitText("\n", 1)
        board?.suggestions = emptyList()
    }

    private fun delete(whole: Boolean) {
        val ic = currentInputConnection ?: return
        if (whole) {
            val before = ic.getTextBeforeCursor(120, 0)?.toString().orEmpty()
            val count = before.takeLastWhile { !it.isWhitespace() }.length
            if (count > 0) ic.deleteSurroundingText(count, 0)
        } else ic.deleteSurroundingText(1, 0)
    }

    private fun moveCursor(delta: Int) {
        if (delta == 0) return
        val code = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(delta).coerceAtMost(40)) {
            currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        refreshSuggestions()
    }

    private fun pasteClipboard() {
        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = try { manager.primaryClip } catch (_: SecurityException) { null } ?: return
        if (clip.itemCount > 0) currentInputConnection?.commitText(clip.getItemAt(0).coerceToText(this), 1)
        refreshSuggestions()
    }

    override fun onFinishInput() {
        suggestionRequest++
        recentGesturePoints.clear()
        super.onFinishInput()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
