package com.surex.surekey

import android.content.Context
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import android.content.ClipData
import org.json.JSONArray
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodSubtype
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay

class GboardCloneImeService : InputMethodService() {
    private var board: GboardCloneKeyboardView? = null
    private var inputRoot: FrameLayout? = null
    private var aiPanel: View? = null
    private var suggestionProvider: TrieSuggestionProvider? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val composingBuffer = StringBuilder()
    private var lastCommittedWord: String? = null
    private var currentSuggestions: List<String> = emptyList()
    private var lastLetterTime = 0L
    private var passwordField = false
    private var incognitoField = false
    private var currentLayoutSet = "qwerty"
    private var currentLocaleTag = "en-NG"
    private var suggestionRequest = 0
    private var suggestionJob: Job? = null
    private var emojiPanel: EmojiGifPanelView? = null
    private var voiceController: VoiceDictationController? = null
    private var lastGlidedText: String? = null
    private val clipboardHistory = ArrayList<String>()
    private var clipboardPanel: View? = null
    private val clipboardManager by lazy { getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager }
    private val clipboardListener = android.content.ClipboardManager.OnPrimaryClipChangedListener { captureClipboard() }

    override fun onCreate() {
        super.onCreate()
        applyCurrentSubtype()
        loadClipboardHistory()
        runCatching { clipboardManager.addPrimaryClipChangedListener(clipboardListener); captureClipboard() }
        serviceScope.launch {
            val provider = withContext(Dispatchers.IO) {
                TrieSuggestionProvider.fromAsset(applicationContext, "words_en.txt")
            }
            suggestionProvider = provider
            refreshSuggestions()
        }
    }

    override fun onCreateInputView(): View {
        val prefs = getSharedPreferences("surekey", Context.MODE_PRIVATE)
        val root = FrameLayout(this)
        inputRoot = root
        val keyboard = GboardCloneKeyboardView(
            this,
            commit = { value -> handleKeyText(value) },
            action = { action ->
                if (action == "DOUBLE_SPACE") doubleSpace()
                else if (action == "ENTER") sendEnter()
                else if (action == "GLOBE") (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
                refreshSuggestions()
            },
            toolbar = { item ->
                when {
                    item.startsWith("SUGGEST:") -> applySuggestion(item.removePrefix("SUGGEST:"))
                    item == "⚙" -> startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    item == "▤" -> toggleClipboardPanel()
                    item == "☻" -> toggleEmojiPanel()
                    item == "🎙" -> startVoiceDictation()
                    item == "✨" -> toggleAiPanel()
                    item.startsWith("GLIDE:") -> commitGlide(item.removePrefix("GLIDE:"))
                }
            },
            cursor = { delta -> moveCursor(delta) },
            delete = { whole -> delete(whole) },
            glide = { points, done -> suggestionProvider?.decodeGlide(points, done) ?: done(null) }
        ).also {
            board = it
            refreshSuggestions()
            it.dark = prefs.getBoolean("dark", true)
            it.showKeyBorders = prefs.getBoolean("show_key_borders", true)
            it.accent = try { Color.parseColor(prefs.getString("accent_color", "#6750A4")) }
            catch (_: Exception) { Color.rgb(103, 80, 164) }
            it.language = if (currentLocaleTag.startsWith("fr", true)) "FR" else "EN"
            it.layoutSet = currentLayoutSet
        }
        root.addView(keyboard, FrameLayout.LayoutParams(-1,-1))
        emojiPanel=EmojiGifPanelView(this,onEmojiSelected={emoji->currentInputConnection?.commitText(emoji,1)},onGifSelected={item->insertGif(item)},onClose={emojiPanel?.visibility=View.GONE;board?.visibility=View.VISIBLE},gifRepository=GifRepository.HttpApi(BuildConfig.GIF_API_KEY)).apply{visibility=View.GONE}
        root.addView(emojiPanel,FrameLayout.LayoutParams(-1,-1))
        return root
    }


    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        applySubtype(newSubtype)
        board?.layoutSet = currentLayoutSet
        board?.language = if (currentLocaleTag.startsWith("fr", true)) "FR" else "EN"
        board?.invalidate()
        refreshSuggestions()
    }

    private fun applyCurrentSubtype() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        applySubtype(imm.currentInputMethodSubtype)
    }

    private fun applySubtype(subtype: InputMethodSubtype?) {
        if (subtype == null) return
        val extras = subtype.extraValue.orEmpty().split(',')
        currentLayoutSet = extras.firstOrNull { it.startsWith("KeyboardLayoutSet=") }
            ?.substringAfter('=')?.takeIf { it.isNotBlank() } ?: "qwerty"
        currentLocaleTag = subtype.languageTag.takeIf { it.isNotBlank() }
            ?: subtype.locale.takeIf { it.isNotBlank() } ?: "en-NG"
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        suggestionRequest++
        suggestionJob?.cancel()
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
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )) ||
            (cls == InputType.TYPE_CLASS_NUMBER &&
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        incognitoField = ((attribute?.imeOptions ?: 0) and
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0

        if (passwordField || incognitoField) {
            if (clipboardPanel != null) closeClipboardPanel()
            if (aiPanel != null) closeAiPanel()
        }
        board?.setSuggestions(emptyList())
        board?.mode = if (
            cls == InputType.TYPE_CLASS_NUMBER ||
            cls == InputType.TYPE_CLASS_PHONE ||
            cls == InputType.TYPE_CLASS_DATETIME
        ) KeyboardMode.NUMERIC else KeyboardMode.LETTERS
        board?.layoutSet = currentLayoutSet
        board?.language = if (currentLocaleTag.startsWith("fr", true)) "FR" else "EN"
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
        voiceController?.stop()
    }

    private fun handleKeyText(value: String) {
        lastGlidedText = null
        val ic = currentInputConnection ?: return
        if (passwordField) {
            ic.commitText(value, 1)
            return
        }
        if (value.length == 1 && (value[0].isLetter() || value[0] == '\'')) {
            composingBuffer.append(value)
            // Commit each key immediately instead of replacing the whole composing word.
            // This keeps the editor update small and responsive during rapid typing.
            ic.commitText(value, 1)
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
        val correctionEnabled = getSharedPreferences("surekey", Context.MODE_PRIVATE)
            .getBoolean("correction_enabled", true)
        val correction = if (correctionEnabled && typed.isNotBlank() && provider != null)
            provider.pickAutoCommit(typed, currentSuggestions) else null
        val wordToCommit = correction ?: typed
        if (typed.isNotEmpty()) {
            // Letters were already committed one by one. Replace them only when
            // an actual correction is needed, then append the separator once.
            if (wordToCommit != typed) {
                ic.deleteSurroundingText(typed.length, 0)
                ic.commitText(wordToCommit, 1)
            }
            if (separator.isNotEmpty()) ic.commitText(separator, 1)
            if (!incognitoField) {
                provider?.learnWord(wordToCommit, lastCommittedWord)
                lastCommittedWord = wordToCommit
            }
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
        suggestionJob?.cancel()
        suggestionJob = serviceScope.launch {
            // Coalesce rapid keystrokes so obsolete dictionary searches never queue up.
            delay(35)
            val results = runCatching { provider.suggest(typed, previous, 3) }.getOrDefault(emptyList())
            if (request == suggestionRequest && board === view && !passwordField) {
                currentSuggestions = results
                view.setSuggestions(results)
                val correctionEnabled = getSharedPreferences("surekey", Context.MODE_PRIVATE)
                    .getBoolean("correction_enabled", true)
                view.setAutoCorrectActive(correctionEnabled && provider.pickAutoCommit(typed, results) != null)
            }
        }
    }

    private fun applySuggestion(selected: String) {
        if (passwordField) return
        val ic = currentInputConnection ?: return
        // Replace the already-committed word with the selected suggestion.
        val typedLength = composingBuffer.length
        if (typedLength > 0) ic.deleteSurroundingText(typedLength, 0)
        ic.commitText("$selected ", 1)
        if (!incognitoField) {
            suggestionProvider?.learnWord(selected, lastCommittedWord)
            lastCommittedWord = selected
        }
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

        // Delete a selected range first; a normal backspace must not leave
        // selected text untouched or remove a character outside the selection.
        val selectedText = runCatching { ic.getSelectedText(0)?.toString() }.getOrNull()
        if (!selectedText.isNullOrEmpty()) {
            ic.commitText("", 1)
            composingBuffer.clear()
            lastGlidedText = null
            ic.finishComposingText()
            refreshSuggestions()
            return
        }

        if (composingBuffer.isNotEmpty()) {
            val removeCount = if (whole) composingBuffer.length else 1
            if (whole) composingBuffer.clear()
            else composingBuffer.deleteCharAt(composingBuffer.lastIndex)
            // The word is committed incrementally, so backspace edits the editor
            // directly instead of retransmitting the entire composing buffer.
            ic.deleteSurroundingText(removeCount, 0)
        } else if (!whole && lastGlidedText != null) {
            val count = lastGlidedText!!.length
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                ic.deleteSurroundingTextInCodePoints(count, 0)
            } else {
                ic.deleteSurroundingText(count, 0)
            }
            lastGlidedText = null
        } else if (whole) {
            lastGlidedText = null
            val before = ic.getTextBeforeCursor(120, 0)?.toString().orEmpty()
            val count = before.takeLastWhile { !it.isWhitespace() }.length
            if (count > 0) ic.deleteSurroundingText(count, 0)
        } else {
            lastGlidedText = null
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                ic.deleteSurroundingTextInCodePoints(1, 0)
            } else {
                // Keep surrogate pairs (such as emoji) intact on older Android versions.
                val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
                val chars = if (before.isNotEmpty()) Character.charCount(Character.codePointBefore(before, before.length)) else 1
                ic.deleteSurroundingText(chars, 0)
            }
        }
        refreshSuggestions()
    }

    private fun moveCursor(delta: Int) {
        if (delta == 0) return
        val ic = currentInputConnection ?: return
        // End composing before moving the editor selection; otherwise the next
        // composing update can pull the cursor back to the old word.
        composingBuffer.clear()
        lastGlidedText = null
        val code = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(delta).coerceAtMost(80)) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        refreshSuggestions()
    }

    private fun loadClipboardHistory() {
        val raw = getSharedPreferences("surekey_clipboard", Context.MODE_PRIVATE)
            .getString("history", "[]") ?: "[]"
        runCatching {
            val json = JSONArray(raw)
            clipboardHistory.clear()
            for (i in 0 until json.length()) json.optString(i).takeIf { it.isNotBlank() }?.let(clipboardHistory::add)
        }
    }

    private fun saveClipboardHistory() {
        val json = JSONArray()
        clipboardHistory.take(20).forEach(json::put)
        getSharedPreferences("surekey_clipboard", Context.MODE_PRIVATE).edit()
            .putString("history", json.toString()).apply()
    }

    private fun captureClipboard() {
        if (passwordField || incognitoField) return
        val clip = runCatching { clipboardManager.primaryClip }.getOrNull() ?: return
        for (i in 0 until clip.itemCount) {
            val text = runCatching { clip.getItemAt(i).coerceToText(this).toString().trim() }.getOrDefault("")
            if (text.isNotBlank()) {
                clipboardHistory.remove(text)
                clipboardHistory.add(0, text)
            }
        }
        while (clipboardHistory.size > 20) clipboardHistory.removeAt(clipboardHistory.lastIndex)
        saveClipboardHistory()
        if (clipboardPanel != null) renderClipboardItems()
    }

    private fun toggleClipboardPanel() {
        if (clipboardPanel != null) { closeClipboardPanel(); return }
        if (passwordField || incognitoField) {
            Toast.makeText(this, "Clipboard history is disabled in private and password fields.", Toast.LENGTH_SHORT).show()
            return
        }
        closeAiPanel()
        emojiPanel?.visibility = View.GONE
        captureClipboard()
        val root = inputRoot ?: return
        board?.visibility = View.GONE
        emojiPanel?.visibility = View.GONE
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(Color.rgb(24, 25, 31))
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = "CLIPBOARD HISTORY"; textSize = 15f; setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        header.addView(Button(this).apply { text = "Close"; isAllCaps = false; setOnClickListener { closeClipboardPanel() } },
            LinearLayout.LayoutParams(dp(76), dp(36)))
        panel.addView(header)
        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        list.tag = "clipboard_items"
        scroll.addView(list)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(panel, FrameLayout.LayoutParams(-1, -1))
        clipboardPanel = panel
        renderClipboardItems()
    }

    private fun renderClipboardItems() {
        val panel = clipboardPanel as? LinearLayout ?: return
        val scroll = panel.getChildAt(1) as? ScrollView ?: return
        val list = scroll.getChildAt(0) as? LinearLayout ?: return
        list.removeAllViews()
        if (clipboardHistory.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "No copied text yet. Copy text from any app and it will appear here."
                setTextColor(Color.LTGRAY); textSize = 13f; setPadding(dp(8), dp(16), dp(8), dp(16))
            })
            return
        }
        clipboardHistory.forEachIndexed { index, value ->
            val item = Button(this).apply {
                text = value.replace("\\n", " ").take(180)
                isAllCaps = false
                textSize = 13f
                gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                setOnClickListener { pasteClipboardItem(value) }
            }
            list.addView(item, LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(5) })
        }
        val clear = Button(this).apply {
            text = "Clear clipboard history"; isAllCaps = false
            setOnClickListener { clipboardHistory.clear(); saveClipboardHistory(); renderClipboardItems() }
        }
        list.addView(clear, LinearLayout.LayoutParams(-1, dp(44)))
    }

    private fun pasteClipboardItem(value: String) {
        if (passwordField || incognitoField) return
        val ic = currentInputConnection ?: return
        ic.finishComposingText()
        composingBuffer.clear()
        lastGlidedText = null
        ic.commitText(value, 1)
        closeClipboardPanel()
        refreshSuggestions()
    }

    private fun closeClipboardPanel() {
        clipboardPanel?.let { inputRoot?.removeView(it) }
        clipboardPanel = null
        board?.visibility = View.VISIBLE
    }

    private fun pasteClipboard() {
        captureClipboard()
        clipboardHistory.firstOrNull()?.let(::pasteClipboardItem)
    }

    private fun toggleEmojiPanel() {
        val panel = emojiPanel ?: return
        if (panel.visibility == View.VISIBLE) {
            panel.visibility = View.GONE
            board?.visibility = View.VISIBLE
            return
        }
        closeAiPanel()
        if (clipboardPanel != null) closeClipboardPanel()
        panel.visibility = View.VISIBLE
        board?.visibility = View.GONE
    }

    private fun clipboardText(): String {
        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        return runCatching {
            val clip = manager.primaryClip
            if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this).toString() else ""
        }.getOrDefault("").trim()
    }

    private fun toggleAiPanel() {
        if (passwordField || incognitoField) {
            Toast.makeText(this, "AI tools are disabled in private and password fields.", Toast.LENGTH_SHORT).show()
            return
        }
        if (aiPanel != null) { closeAiPanel(); return }
        if (clipboardPanel != null) closeClipboardPanel()
        val root = inputRoot ?: return
        board?.visibility = View.GONE
        emojiPanel?.visibility = View.GONE

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setBackgroundColor(Color.rgb(24, 25, 31))
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply {
            text = "SURE KEY OFFLINE ASSISTANT"
            textSize = 16f
            setTextColor(Color.rgb(255, 200, 87))
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(34), 1f))
        header.addView(Button(this).apply {
            text = "Close"; isAllCaps = false; setOnClickListener { closeAiPanel() }
        }, LinearLayout.LayoutParams(dp(76), dp(36)))
        panel.addView(header)

        val source = TextView(this).apply {
            text = clipboardText().ifBlank { currentInputConnection?.getTextBeforeCursor(500, 0)?.toString().orEmpty().trim() }
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(dp(8), dp(7), dp(8), dp(7))
            setBackgroundColor(Color.rgb(42, 44, 53))
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        panel.addView(source, LinearLayout.LayoutParams(-1, dp(48)))

        val status = TextView(this).apply {
            text = "Works on this phone. Your text stays private."
            textSize = 11f
            setTextColor(Color.LTGRAY)
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        panel.addView(status)

        val result = TextView(this).apply {
            text = "Your result will appear here."
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(dp(8), dp(5), dp(8), dp(5))
            setBackgroundColor(Color.rgb(35, 38, 46))
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        panel.addView(result, LinearLayout.LayoutParams(-1, dp(48)))
        val insert = Button(this).apply {
            text = "Insert result into chat"
            isAllCaps = false
            isEnabled = false
            setOnClickListener {
                val output = result.text?.toString().orEmpty().trim()
                if (output.isNotBlank() && output != "Your result will appear here.") {
                    composingBuffer.clear()
                    currentInputConnection?.finishComposingText()
                    currentInputConnection?.commitText(output, 1)
                    closeAiPanel()
                    refreshSuggestions()
                }
            }
        }
        panel.addView(insert, LinearLayout.LayoutParams(-1, dp(36)))

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun actionButton(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label; isAllCaps = false; textSize = 10f; setPadding(dp(1), 0, dp(1), 0)
            setOnClickListener { onClick() }
        }
        actions.addView(actionButton("Clipboard") {
            val copied = clipboardText()
            if (copied.isBlank()) status.text = "Copy a message first, then tap Clipboard."
            else { source.text = copied; status.text = "Copied message loaded." }
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        actions.addView(actionButton("Fix grammar") {
            runAiRequest("grammar", source, status, result, insert)
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        actions.addView(actionButton("Suggest reply") {
            runAiRequest("reply", source, status, result, insert)
        }, LinearLayout.LayoutParams(0, dp(38), 1f))
        panel.addView(actions)

        root.addView(panel, FrameLayout.LayoutParams(-1, -1))
        aiPanel = panel
    }

    private fun runAiRequest(
        action: String,
        source: TextView,
        status: TextView,
        result: TextView,
        insert: Button
    ) {
        val text = source.text?.toString().orEmpty().trim()
        if (text.isBlank()) {
            status.text = if (action == "reply") "Copy the message you received, then tap Clipboard." else "Type some text first."
            return
        }
        status.text = if (action == "grammar") "Checking offline grammar…" else "Preparing an offline reply…"
        insert.isEnabled = false
        serviceScope.launch {
            val response = runCatching {
                if (action == "grammar") OfflineWritingAssistant.fixGrammar(text, suggestionProvider)
                else OfflineWritingAssistant.suggestReply(text)
            }
            response.onSuccess {
                result.text = it
                status.text = "Ready. Processed on this phone; no text was sent online."
                insert.isEnabled = it.isNotBlank()
            }.onFailure {
                status.text = it.message ?: "Offline writing assistant could not process this text."
            }
        }
    }

    private fun closeAiPanel() {
        aiPanel?.let { inputRoot?.removeView(it) }
        aiPanel = null
        board?.visibility = View.VISIBLE
        emojiPanel?.visibility = View.GONE
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun commitGlide(word:String){if(passwordField||word.isBlank())return;val ic=currentInputConnection?:return;val before=ic.getTextBeforeCursor(1,0)?.toString().orEmpty();val prefix=if(before.lastOrNull()?.isLetterOrDigit()==true)" " else "";val committed=prefix+word+" ";lastGlidedText=committed;ic.commitText(committed,1);if(!incognitoField){suggestionProvider?.learnWord(word,lastCommittedWord);lastCommittedWord=word};composingBuffer.clear();currentSuggestions=listOf(word);board?.setSuggestions(currentSuggestions)}
    private fun startVoiceDictation(){if(passwordField || incognitoField)return;if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){VoicePermissionResult.callback={startVoiceDictation()};startActivity(Intent(this,VoicePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return};if(!android.speech.SpeechRecognizer.isRecognitionAvailable(this)){(getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker();return};voiceController?.stop();voiceController=VoiceDictationController(this,{text->currentInputConnection?.setComposingText(text,1)},{text->currentInputConnection?.commitText(text,1);refreshSuggestions()},{listening->board?.setListening(listening)});voiceController?.start()}
    private fun insertGif(item:GifItem){val editor=currentInputEditorInfo?:return;val ic=currentInputConnection?:return;val supported=EditorInfoCompat.getContentMimeTypes(editor).any{it=="image/gif"||it=="image/*"};if(!supported){Toast.makeText(this,"This app does not accept GIF images.",Toast.LENGTH_LONG).show();return};serviceScope.launch{val file=runCatching{GifRepository.HttpApi(BuildConfig.GIF_API_KEY).download(this@GboardCloneImeService,item)}.getOrNull()?:return@launch;val uri=FileProvider.getUriForFile(this@GboardCloneImeService,"$packageName.fileprovider",file);val info=InputContentInfoCompat(uri,android.content.ClipDescription(item.title.ifBlank{"GIF"},arrayOf("image/gif")),null);InputConnectionCompat.commitContent(ic,editor,info,InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,null)}}

    override fun onFinishInputView(finishingInput:Boolean){voiceController?.stop();super.onFinishInputView(finishingInput)}

    override fun onFinishInput() {
        suggestionRequest++
        suggestionJob?.cancel()
        composingBuffer.clear()
        currentSuggestions = emptyList()
        super.onFinishInput()
    }

    override fun onDestroy() {
        voiceController?.stop()
        runCatching { clipboardManager.removePrimaryClipChangedListener(clipboardListener) }
        serviceScope.cancel()
        super.onDestroy()
    }
}
