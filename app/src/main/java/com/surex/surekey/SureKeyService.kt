package com.surex.surekey

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.view.Gravity
import android.view.View
import android.view.MotionEvent
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import java.util.Locale

class SureKeyService : InputMethodService() {
    private var root: LinearLayout? = null
    private var suggestions: LinearLayout? = null
    private val typed = StringBuilder()
    private var dark = true
    private var keyStyle = "box"
    private var accentColor = 0xFF0A84FF.toInt()
    private var correctionEnabled = true
    private var spellSession: SpellCheckerSession? = null
    private var pendingSpellToken = ""
    private var shiftOn = false
    private var capsLock = false
    private var symbols = false
    private var keyHeightDp = 56
    private var keyTextSize = 24f
    private var shiftButton: Button? = null
    private var emojiPanel: LinearLayout? = null
    private var clipboardPanel: LinearLayout? = null
    private var showingEmojiPanel = false
    private var showingClipboardPanel = false
    private var clipboardListenerRegistered = false
    private val clipboardManager by lazy { getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager }
    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        saveCurrentClipboard()
        if (showingClipboardPanel) renderClipboardPanel()
    }
    private val deleteHandler = Handler(Looper.getMainLooper())
    private var deleteRepeating = false
    private val deleteRunnable = object : Runnable {
        override fun run() {
            if (!deleteRepeating) return
            deleteOnce()
            deleteHandler.postDelayed(this, 55L)
        }
    }

    private val words = listOf("hello","please","thanks","because","tomorrow","meeting","business","beautiful","good","morning","evening","how","are","you","going","there","people","money","love","work","sure","okay","abeg","wetin","dey","howfar","no wahala","I go come","make we go","e don do","how far")
    private val pidgin = mapOf("hello" to listOf("How far?","How you dey?"), "please" to listOf("Abeg","Abeg na"), "what" to listOf("Wetin?","Wetin dey happen?"), "how" to listOf("How far?","How body?"), "thanks" to listOf("I appreciate am","God bless you"), "okay" to listOf("No wahala","E good"))
    private val emojis = listOf("😀","😂","🥰","😍","🙏","🔥","❤️","👍","😭","🤣","🎉","💯","😎","🤝","✨","😊")

    override fun onCreateInputView(): View {
        val prefs = getSharedPreferences("surekey", MODE_PRIVATE)
        dark = prefs.getBoolean("dark", true)
        keyStyle = prefs.getString("key_style", "box") ?: "box"
        accentColor = try { Color.parseColor(prefs.getString("accent_color", "#0A84FF")) } catch (_: Exception) { 0xFF0A84FF.toInt() }
        correctionEnabled = prefs.getBoolean("correction_enabled", true)
        openSpellChecker()
        when (prefs.getString("key_size", "extra_large")) {
            "medium" -> { keyHeightDp = 50; keyTextSize = 21f }
            "large" -> { keyHeightDp = 56; keyTextSize = 24f }
            else -> { keyHeightDp = 60; keyTextSize = 26f }
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(5), dp(4), dp(6))
            setBackgroundColor(if (dark) 0xFF202127.toInt() else 0xFFD1D5DB.toInt())
        }
        addToolbar()
        if (!clipboardListenerRegistered) {
            clipboardManager.addPrimaryClipChangedListener(clipboardListener)
            clipboardListenerRegistered = true
        }
        suggestions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        root!!.addView(suggestions, LinearLayout.LayoutParams(-1, dp(40)))
        addKeyboard()
        refreshSuggestions()
        return root!!
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun makeKey(
        label: String,
        weight: Float = 1f,
        heightDp: Int = keyHeightDp,
        special: Boolean = false,
        active: Boolean = false,
        action: () -> Unit
    ): Button {
        val foreground = if (dark) Color.WHITE else 0xFF20232B.toInt()
        val normalColor = when {
            active -> accentColor
            special && dark -> 0xFF55565D.toInt()
            special -> 0xFFAEB5C0.toInt()
            dark -> 0xFF3B3C43.toInt()
            else -> Color.WHITE
        }
        val pressedColor = if (dark) 0xFF777982.toInt() else 0xFFDCE8F8.toInt()
        val keyShape = GradientDrawable().apply {
            cornerRadius = when (keyStyle) { "rounded" -> dp(15).toFloat(); "soft" -> dp(6).toFloat(); else -> dp(1).toFloat() }
            setColor(normalColor)
        }
        return Button(this).apply {
            text = label
            textSize = when {
                label.length > 5 -> 11f
                label.length > 2 -> 14f
                else -> keyTextSize
            }
            setTextColor(if (active) Color.WHITE else foreground)
            typeface = Typeface.create("serif", Typeface.BOLD)
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            stateListAnimator = null
            setPadding(dp(1), 0, dp(1), 0)
            includeFontPadding = false
            elevation = dp(if (dark) 0 else 1).toFloat()
            background = RippleDrawable(
                ColorStateList.valueOf(pressedColor),
                keyShape,
                null
            )
            isHapticFeedbackEnabled = true
            isFocusable = false
            isFocusableInTouchMode = false
            isSoundEffectsEnabled = false
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            if (label == "⌫") {
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    action()
                }
            } else {
                setOnTouchListener { view, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            view.isPressed = true
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            view.isPressed = event.x >= 0f && event.x < view.width &&
                                event.y >= 0f && event.y < view.height
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            val inside = event.x >= 0f && event.x < view.width &&
                                event.y >= 0f && event.y < view.height
                            view.isPressed = false
                            if (inside) {
                                performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                                action()
                            }
                            true
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            view.isPressed = false
                            true
                        }
                        else -> true
                    }
                }
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(heightDp), weight).apply {
                val horizontal = dp(2)
                setMargins(horizontal, dp(3), horizontal, dp(3))
            }
        }
    }

    private fun addToolbar() {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(3), dp(8), dp(7))
        }
        val items = listOf(
            "▦" to { toggleToolsPanel() },
            "⚙" to { openSettings() },
            "文" to { insertPhrase(" ") },
            "▤" to { toggleClipboardPanel() },
            "🎙" to { startVoice() }
        )
        items.forEachIndexed { index, item ->
            val (label, action) = item
            val button = makeKey(label, 1f, 54, special = index == 1, active = index == 1, action = action)
            button.textSize = if (label == "🎙") 27f else 31f
            button.typeface = Typeface.create("sans-serif", Typeface.BOLD)
            button.background = if (index == 1) GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(if (dark) 0xFF41434B.toInt() else 0xFFB8C0CE.toInt())
            } else android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            bar.addView(button, LinearLayout.LayoutParams(0, dp(64), 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
        }
        root?.addView(bar, LinearLayout.LayoutParams(-1, dp(72)))
    }

    private fun toggleToolsPanel() {
        insertPhrase("How far? ")
    }

    private fun addRow(
        labels: List<Pair<String, Float>>,
        height: Int = keyHeightDp,
        leftInsetDp: Int = 0,
        rightInsetDp: Int = 0,
        numberHints: Boolean = false
    ) {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(leftInsetDp), 0, dp(rightInsetDp), 0)
        }
        labels.forEachIndexed { index, (label, weight) ->
            val isShift = label == "⇧"
            val shiftActive = isShift && (shiftOn || capsLock)
            val keyButton = makeKey(
                label, weight, height,
                special = label in listOf("⇧", "⌫", "?123", "ABC", "↵"),
                active = shiftActive
            ) { handleKey(label) }
            if (numberHints && index < 10) {
                val digit = if (index == 9) "0" else (index + 1).toString()
                val styled = android.text.SpannableString(label + digit)
                styled.setSpan(android.text.style.SuperscriptSpan(), label.length, styled.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                styled.setSpan(android.text.style.RelativeSizeSpan(0.55f), label.length, styled.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                keyButton.text = styled
                keyButton.gravity = Gravity.CENTER
            }
            if (isShift) shiftButton = keyButton
            if (label == "⌫") {
                keyButton.setOnLongClickListener {
                    deleteRepeating = true
                    deleteOnce()
                    deleteHandler.postDelayed(deleteRunnable, 260L)
                    true
                }
                keyButton.setOnTouchListener { _, event ->
                    if (event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL) {
                        deleteRepeating = false
                        deleteHandler.removeCallbacks(deleteRunnable)
                    }
                    false
                }
            }
            line.addView(keyButton)
        }
        root?.addView(line)
    }

    private fun addKeyboard() {
        val letters = if (symbols) {
            listOf("1234567890", "@#$%&-*+()", "!?':;_/\"")
        } else {
            listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        }
        addRow(
            letters[0].map { it.toString().uppercase(Locale.ROOT) to 1f },
            numberHints = !symbols
        )
        addRow(
            letters[1].map { it.toString().uppercase(Locale.ROOT) to 1f },
            leftInsetDp = 17,
            rightInsetDp = 17
        )
        val third = listOf("⇧" to 1.35f) + letters[2].map { it.toString().uppercase(Locale.ROOT) to 1f } + listOf("⌫" to 1.35f)
        addRow(third, leftInsetDp = 0, rightInsetDp = 0)
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        bottom.addView(makeKey(if (symbols) "ABC" else "?123", 1.25f, keyHeightDp, true) { symbols = !symbols; rebuildKeyboard() })
        bottom.addView(makeEmojiCommaKey(0.9f))
        bottom.addView(makeKey("EN • FR", 3.7f, keyHeightDp) { key(" ") })
        bottom.addView(makeKey(".", 0.8f, keyHeightDp, true) { key(".") })
        bottom.addView(makeKey("↵", 1.35f, keyHeightDp, true) { handleEnter() })
        root?.addView(bottom)
    }

    private fun makeEmojiCommaKey(weight: Float): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(1).toFloat()
                setColor(if (dark) 0xFF3B3C43.toInt() else Color.WHITE)
            }
        }
        val emoji = TextView(this).apply {
            text = "☻"
            textSize = 21f
            gravity = Gravity.CENTER
            setTextColor(if (dark) Color.WHITE else 0xFF20232B.toInt())
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            setOnClickListener { toggleEmojiPanel() }
        }
        val comma = TextView(this).apply {
            text = ","
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(if (dark) Color.WHITE else 0xFF20232B.toInt())
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            setOnClickListener { key(",") }
        }
        column.addView(emoji)
        column.addView(comma)
        column.layoutParams = LinearLayout.LayoutParams(0, dp(keyHeightDp), weight).apply {
            setMargins(dp(2), dp(3), dp(2), dp(3))
        }
        return column
    }

    private fun rebuildKeyboard() {
        val view = onCreateInputView()
        setInputView(view)
    }

    private fun handleKey(value: String) {
        when (value) {
            "⇧" -> {
                if (capsLock) {
                    capsLock = false
                    shiftOn = false
                } else if (shiftOn) {
                    capsLock = true
                } else {
                    shiftOn = true
                }
                updateShiftAppearance()
            }
            "⌫" -> deleteOnce()
            " " -> key(" ")
            else -> {
                val output = if (shiftOn || capsLock) value.uppercase(Locale.ROOT) else value.lowercase(Locale.ROOT)
                key(output)
                if (shiftOn && !capsLock) { shiftOn = false; updateShiftAppearance() }
            }
        }
        refreshSuggestions()
    }

    private fun deleteOnce() {
        val connection = currentInputConnection ?: return
        val before = connection.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        if (before.isNotEmpty()) {
            val last = Character.codePointBefore(before, before.length)
            connection.deleteSurroundingText(Character.charCount(last), 0)
        } else {
            connection.deleteSurroundingText(1, 0)
        }
        if (typed.isNotEmpty()) typed.deleteCharAt(typed.length - 1)
        refreshSuggestions()
    }

    private fun updateShiftAppearance() {
        val button = shiftButton ?: return
        val active = shiftOn || capsLock
        val color = if (active) accentColor else if (dark) 0xFF55565D.toInt() else 0xFFAEB5C0.toInt()
        val shape = GradientDrawable().apply {
            cornerRadius = when (keyStyle) { "rounded" -> dp(15).toFloat(); "soft" -> dp(6).toFloat(); else -> dp(1).toFloat() }
            setColor(color)
        }
        button.background = RippleDrawable(
            ColorStateList.valueOf(if (dark) 0xFF777982.toInt() else 0xFFDCE8F8.toInt()),
            shape,
            null
        )
        button.setTextColor(if (active) Color.WHITE else if (dark) Color.WHITE else 0xFF20232B.toInt())
    }

    private fun handleEnter() {
        val conn = currentInputConnection ?: return
        val action = currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) conn.performEditorAction(action)
        else conn.commitText("\n", 1)
    }

    private fun key(value: String) {
        currentInputConnection?.commitText(value, 1)
        if (value == " ") typed.setLength(0)
        else if (value.length == 1 && value[0].isLetter()) typed.append(value.lowercase(Locale.ROOT))
        refreshSuggestions()
    }

    private fun refreshSuggestions() {
        val bar = suggestions ?: return
        bar.removeAllViews()
        val token = typed.toString().takeLastWhile { it.isLetter() }.lowercase(Locale.ROOT)
        if (token.isNotBlank() && correctionEnabled) requestSpellingSuggestions(token)
        val options = if (token.isBlank()) listOf("How far?", "Abeg", "No wahala") else {
            val matches = words.filter { it.startsWith(token) }.take(2)
            (matches + (pidgin[token] ?: emptyList())).distinct().take(3).ifEmpty { listOf(token) }
        }
        options.forEach { word ->
            val item = TextView(this).apply {
                text = word; textSize = 14f
                setTextColor(if (dark) Color.WHITE else 0xFF172033.toInt())
                gravity = Gravity.CENTER
                setOnClickListener { replaceCurrentWord(word) }
                layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
            }
            bar.addView(item)
        }
    }

    private fun openSpellChecker() {
        if (!correctionEnabled || spellSession != null) return
        try {
            val manager = getSystemService(Context.TEXT_SERVICES_MANAGER_SERVICE) as TextServicesManager
            spellSession = manager.newSpellCheckerSession(null, Locale.getDefault(), object : SpellCheckerSession.SpellCheckerSessionListener {
                override fun onGetSuggestions(results: Array<SuggestionsInfo>?) {
                    val token = pendingSpellToken
                    val choices = results?.flatMap { info ->
                        (0 until info.suggestionsCount).mapNotNull { info.getSuggestionAt(it) }
                    }?.distinct()?.take(3).orEmpty()
                    if (token.isBlank() || choices.isEmpty()) return
                    mainHandler.post {
                        if (typed.toString().takeLastWhile { it.isLetter() }.equals(token, true)) {
                            renderSuggestionChoices(token, choices)
                        }
                    }
                }
                override fun onGetSentenceSuggestions(results: Array<android.view.textservice.SentenceSuggestionsInfo>?) {}
            }, true)
        } catch (_: Exception) { spellSession = null }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    private fun requestSpellingSuggestions(token: String) {
        if (!correctionEnabled || token.length < 2) return
        pendingSpellToken = token
        try { spellSession?.getSuggestions(TextInfo(token), 3) } catch (_: Exception) {}
        if (spellSession == null) {
            val fallback = words.filter { candidate ->
                candidate.length in (token.length - 1)..(token.length + 1) &&
                    editDistance(candidate, token) <= 1
            }.take(3)
            if (fallback.isNotEmpty()) mainHandler.post { renderSuggestionChoices(token, fallback) }
        }
    }

    private fun renderSuggestionChoices(token: String, choices: List<String>) {
        val bar = suggestions ?: return
        bar.removeAllViews()
        choices.forEach { word ->
            bar.addView(TextView(this).apply {
                text = word
                textSize = 14f
                setTextColor(if (dark) Color.WHITE else 0xFF172033.toInt())
                gravity = Gravity.CENTER
                setOnClickListener { replaceCurrentWord(word) }
                layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
            })
        }
    }

    private fun editDistance(a: String, b: String): Int {
        val row = IntArray(b.length + 1) { it }
        for (i in a.indices) {
            var diagonal = row[0]
            row[0] = i + 1
            for (j in b.indices) {
                val old = row[j + 1]
                row[j + 1] = minOf(row[j + 1] + 1, row[j] + 1, diagonal + if (a[i] == b[j]) 0 else 1)
                diagonal = old
            }
        }
        return row[b.length]
    }

    private fun replaceCurrentWord(word: String) {
        val conn = currentInputConnection ?: return
        val before = conn.getTextBeforeCursor(60, 0)?.toString() ?: ""
        val count = before.takeLastWhile { it.isLetter() }.length
        if (count > 0) conn.deleteSurroundingText(count, 0)
        conn.commitText(word, 1)
        typed.setLength(0)
        refreshSuggestions()
    }

    private fun localFix() {
        val conn = currentInputConnection ?: return
        val before = conn.getTextBeforeCursor(160, 0)?.toString() ?: return
        val fixed = before.trim().replace(Regex("\\s+"), " ").replace(Regex("(^|[.!?] )([a-z])")) { it.value.uppercase() }
        if (before.isNotEmpty()) { conn.deleteSurroundingText(before.length, 0); conn.commitText(fixed, 1) }
    }

    private fun insertPhrase(value: String) { currentInputConnection?.commitText(value, 1) }

    private fun toggleEmojiPanel() {
        if (showingEmojiPanel) {
            emojiPanel?.let { root?.removeView(it) }
            emojiPanel = null
            showingEmojiPanel = false
            return
        }
        clipboardPanel?.let { root?.removeView(it) }
        clipboardPanel = null
        showingClipboardPanel = false
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        emojis.forEach { emoji ->
            val item = TextView(this).apply {
                text = emoji
                textSize = 25f
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = false
                setOnClickListener {
                    insertPhrase(emoji)
                    root?.removeView(emojiPanel)
                    emojiPanel = null
                    showingEmojiPanel = false
                }
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
            }
            panel.addView(item)
        }
        emojiPanel = panel
        showingEmojiPanel = true
        root?.addView(panel, 2)
    }

    private fun toggleClipboardPanel() {
        if (showingClipboardPanel) {
            clipboardPanel?.let { root?.removeView(it) }
            clipboardPanel = null
            showingClipboardPanel = false
            return
        }
        emojiPanel?.let { root?.removeView(it) }
        emojiPanel = null
        showingEmojiPanel = false
        saveCurrentClipboard()
        showingClipboardPanel = true
        renderClipboardPanel()
    }

    private fun clipboardHistory(): MutableList<String> {
        val saved = getSharedPreferences("surekey", MODE_PRIVATE)
            .getStringSet("clipboard_history", emptySet()).orEmpty()
        return saved.toMutableList()
    }

    private fun saveCurrentClipboard() {
        val clip = try { clipboardManager.primaryClip } catch (_: SecurityException) { null } ?: return
        if (clip.itemCount == 0) return
        val value = clip.getItemAt(0).coerceToText(this)?.toString()?.trim().orEmpty()
        if (value.isBlank()) return
        val history = clipboardHistory()
        history.remove(value)
        history.add(0, value)
        getSharedPreferences("surekey", MODE_PRIVATE).edit()
            .putStringSet("clipboard_history", LinkedHashSet(history.take(20)))
            .apply()
    }

    private fun renderClipboardPanel() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "Clipboard history"
            textSize = 13f
            setTextColor(if (dark) Color.WHITE else 0xFF20232B.toInt())
        }, LinearLayout.LayoutParams(0, dp(32), 1f))
        header.addView(TextView(this).apply {
            text = "Clear"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(0xFF0A84FF.toInt())
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener {
                getSharedPreferences("surekey", MODE_PRIVATE).edit().remove("clipboard_history").apply()
                renderClipboardPanel()
            }
        })
        panel.addView(header)
        val history = clipboardHistory()
        if (history.isEmpty()) {
            panel.addView(TextView(this).apply {
                text = "Copy text anywhere, then open 📋 to save and paste it here."
                textSize = 12f
                setTextColor(if (dark) 0xFFCCCCCC.toInt() else 0xFF4A4A4A.toInt())
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
            })
        } else {
            history.take(4).forEach { value ->
                panel.addView(TextView(this).apply {
                    text = value.replace("\n", " ")
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    textSize = 13f
                    setTextColor(if (dark) Color.WHITE else 0xFF20232B.toInt())
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    isClickable = true
                    setOnClickListener {
                        currentInputConnection?.commitText(value, 1)
                        clipboardPanel?.let { root?.removeView(it) }
                        clipboardPanel = null
                        showingClipboardPanel = false
                    }
                })
            }
        }
        clipboardPanel?.let { root?.removeView(it) }
        clipboardPanel = panel
        root?.addView(panel, 2)
    }

    private fun pasteClipboard() {
        saveCurrentClipboard()
        val clip = try { clipboardManager.primaryClip } catch (_: SecurityException) { null }
        if (clip != null && clip.itemCount > 0) {
            currentInputConnection?.commitText(clip.getItemAt(0).coerceToText(this), 1)
        }
    }

    private fun openSettings() {
        val intent = Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    private fun startVoice() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { insertPhrase("Voice recognition is not available on this device."); return }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: android.os.Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) { recognizer.destroy() }
            override fun onResults(results: android.os.Bundle?) {
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (spoken != null) currentInputConnection?.commitText(spoken, 1)
                recognizer.destroy()
            }
            override fun onPartialResults(partialResults: android.os.Bundle?) {}
            override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-NG")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to type with SURE KEY")
        }
        try { recognizer.startListening(intent) } catch (_: Exception) { recognizer.destroy() }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        typed.setLength(0)
        shiftOn = false
        capsLock = false
        symbols = false
        if (root != null) {
            rebuildKeyboard()
            updateShiftAppearance()
        }
    }

    override fun onFinishInput() {
        deleteRepeating = false
        deleteHandler.removeCallbacks(deleteRunnable)
        super.onFinishInput()
    }

    override fun onDestroy() {
        deleteRepeating = false
        deleteHandler.removeCallbacks(deleteRunnable)
        spellSession?.close()
        spellSession = null
        if (clipboardListenerRegistered) {
            clipboardManager.removePrimaryClipChangedListener(clipboardListener)
            clipboardListenerRegistered = false
        }
        super.onDestroy()
    }
}