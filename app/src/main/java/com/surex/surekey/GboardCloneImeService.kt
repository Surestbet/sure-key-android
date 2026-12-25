package com.surex.surekey

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GboardCloneImeService : InputMethodService() {
    private var board: GboardCloneKeyboardView? = null
    private var suggestionProvider: TrieSuggestionProvider? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val composingBuffer = StringBuilder()
    private var lastCommittedWord: String? = null
    private var currentSuggestions: List<String> = emptyList()
    private var lastLetterTime = 0L
    private var passwordField = false
    private var suggestionRequest = 0

    override fun onCreate() {
        super.onCreate()
        serviceScope.launch {
            val provider = withContext(Dispatchers.IO) {
                TrieSuggestionProvider.fromAsset(this@GboardCloneImeService, "words_en.txt")
            }
            suggestionProvider = provider
            refreshSuggestions()
        }
    }

    override fun onCreateInputView(): View {
        val prefs = getSharedPreferences("surekey", Context.MODE_PRIVATE)
        return GboardCloneKeyboardView(
            this,
            commit = { value -> handleKeyText(value) },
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
            delete = { whole -> delete(whole) }
        ).also {
            board = it
            refreshSuggestions()
            it.dark = prefs.getBoolean("dark", true)
            it.showKeyBorders = prefs.getBoolean("show_key_borders", true)
            it.accent = try { Color.parseColor(prefs.getString("accent_color", "#6750A4")) }
            catch (_: Exception) { Color.rgb(103, 80, 164) }
            it.language = prefs.getString("keyboard_language", "EN") ?: "EN"
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        suggestionRequest++
        composingBuffer.clear()
        currentSuggestions = emptyList()
        lastCommittedWord = null
        currentInputConnection?.finishComposingText()

        val type = attribute?.inputType ?: 0
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        passwordField =
            (cls == InputType.TYPE_CLASS_TEXT && (
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            )) ||
            (cls == InputType.TYPE_CLASS_NUMBER &&
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)

        board?.setSuggestions(emptyList())
        board?.mode = if (cls == InputType.TYPE_CLASS_NUMBER && !passwordField) KeyboardMode.NUMERIC else KeyboardMode.LETTERS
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
        if (!passwordField) refreshSuggestions()
    }

    private fun handleKeyText(value: String) {
        val ic = currentInputConnection ?: return
        if (passwordField) {
            ic.commitText(value, 1)
            return
        }
        if (value.length == 1 && (value[0].isLetter() || value[0] == '\'')) {
            composingBuffer.append(value)
            ic.setComposingText(composingBuffer.toString(), 1)
            lastLetterTime = SystemClock.uptimeMillis()
            refreshSuggestions()
            return
        }
        if (value.isNotEmpty() && value.all { it.isWhitespace() || it in ".,!?;:…-()[]" }) {
            commitCurrentWord(value)
            return
        }
        ic.commitText(value, 1)
        refreshSuggestions()
    }

    private fun commitCurrentWord(separator: String) {
        val ic = currentInputConnection ?: return
        val typed = composingBuffer.toString()
        val provider = suggestionProvider
        val correction = if (typed.isNotBlank() && provider != null)
            provider.pickAutoCommit(typed, currentSuggestions) else null
        val wordToCommit = correction ?: typed
        if (typed.isNotEmpty()) {
            ic.commitText(wordToCommit + separator, 1)
            provider?.learnWord(wordToCommit, lastCommittedWord)
            lastCommittedWord = wordToCommit
        } else if (separator.isNotEmpty()) {
            ic.commitText(separator, 1)
        }
        composingBuffer.clear()
        currentSuggestions = emptyList()
        board?.setSuggestions(emptyList())
        refreshSuggestions()
    }

    private fun refreshSuggestions() {
        val view = board ?: return
        if (passwordField || view.mode != KeyboardMode.LETTERS) {
            currentSuggestions = emptyList()
            view.setSuggestions(emptyList())
            return
        }
        val provider = suggestionProvider ?: return
        val typed = composingBuffer.toString()
        val previous = lastCommittedWord
        val request = ++suggestionRequest
        serviceScope.launch {
            val results = runCatching { provider.suggest(typed, previous, 3) }.getOrDefault(emptyList())
            if (request == suggestionRequest && board === view && !passwordField) {
                currentSuggestions = results
                view.setSuggestions(results)
            }
        }
    }

    private fun applySuggestion(selected: String) {
        if (passwordField) return
        val ic = currentInputConnection ?: return
        ic.commitText("$selected ", 1)
        suggestionProvider?.learnWord(selected, lastCommittedWord)
        lastCommittedWord = selected
        composingBuffer.clear()
        currentSuggestions = emptyList()
        board?.setSuggestions(emptyList())
        refreshSuggestions()
    }

    private fun doubleSpace() {
        val ic = currentInputConnection ?: return
        if (SystemClock.uptimeMillis() - lastLetterTime > 300) {
            commitCurrentWord(" ")
            return
        }
        if (ic.getTextBeforeCursor(1, 0)?.toString() == " ") {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            board?.shifted = true
        } else commitCurrentWord(" ")
        refreshSuggestions()
    }

    private fun sendEnter() {
        val ic = currentInputConnection ?: return
        if (composingBuffer.isNotEmpty()) commitCurrentWord("")
        val action = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) ic.performEditorAction(action)
        else ic.commitText("\n", 1)
        currentSuggestions = emptyList()
        board?.setSuggestions(emptyList())
    }

    private fun delete(whole: Boolean) {
        val ic = currentInputConnection ?: return
        if (composingBuffer.isNotEmpty()) {
            if (whole) composingBuffer.clear()
            else composingBuffer.deleteCharAt(composingBuffer.lastIndex)
            if (composingBuffer.isNotEmpty()) ic.setComposingText(composingBuffer.toString(), 1)
            else {
                ic.setComposingText("", 1)
                ic.finishComposingText()
            }
        } else if (whole) {
            val before = ic.getTextBeforeCursor(120, 0)?.toString().orEmpty()
            val count = before.takeLastWhile { !it.isWhitespace() }.length
            if (count > 0) ic.deleteSurroundingText(count, 0)
        } else ic.deleteSurroundingText(1, 0)
        refreshSuggestions()
    }

    private fun moveCursor(delta: Int) {
        if (delta == 0) return
        val code = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(delta).coerceAtMost(40)) {
            currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        composingBuffer.clear()
        currentInputConnection?.finishComposingText()
        refreshSuggestions()
    }

    private fun pasteClipboard() {
        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = try { manager.primaryClip } catch (_: SecurityException) { null } ?: return
        if (clip.itemCount > 0) {
            composingBuffer.clear()
            currentInputConnection?.finishComposingText()
            currentInputConnection?.commitText(clip.getItemAt(0).coerceToText(this), 1)
        }
        refreshSuggestions()
    }

    override fun onFinishInput() {
        suggestionRequest++
        composingBuffer.clear()
        currentSuggestions = emptyList()
        super.onFinishInput()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
