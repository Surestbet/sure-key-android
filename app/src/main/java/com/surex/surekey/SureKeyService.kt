package com.surex.surekey

import android.inputmethodservice.InputMethodService
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.content.ClipboardManager
import android.content.Context
import android.view.*
import android.view.inputmethod.EditorInfo
import android.widget.*
import android.speech.SpeechRecognizer
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import android.content.Intent
import java.util.Locale

class SureKeyService : InputMethodService() {
    private var root: LinearLayout? = null
    private var suggestions: LinearLayout? = null
    private val typed = StringBuilder()
    private var dark = true
    private var keyHeight = 82
    private var keyTextSize = 28f
    private val words = listOf("hello","please","thanks","because","tomorrow","meeting","business","beautiful","good","morning","evening","how","are","you","going","there","people","money","love","work","sure","okay","abeg","wetin","dey","howfar","no wahala","I go come","make we go","e don do","how far")
    private val pidgin = mapOf("hello" to listOf("How far?","How you dey?"), "please" to listOf("Abeg","Abeg na"), "what" to listOf("Wetin?","Wetin dey happen?"), "how" to listOf("How far?","How body?"), "thanks" to listOf("I appreciate am","God bless you"), "okay" to listOf("No wahala","E good"))
    private val emojis = listOf("😀","😂","🥰","😍","🙏","🔥","❤️","👍","😭","🤣","🎉","💯","😎","🤝","✨","😊")

    override fun onCreateInputView(): View {
        val prefs = getSharedPreferences("surekey", MODE_PRIVATE)
        dark = prefs.getBoolean("dark", true)
        // Heights are dp and are converted to pixels for the Android layout.
        when (prefs.getString("key_size", "extra_large")) {
            "medium" -> { keyHeight = 68; keyTextSize = 23f }
            "large" -> { keyHeight = 76; keyTextSize = 26f }
            else -> { keyHeight = 82; keyTextSize = 28f }
        }
        val bg = if (dark) 0xFF182235.toInt() else 0xFFE9EEF5.toInt()
        root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(5,6,5,8); setBackgroundColor(bg) }
        suggestions = LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        root!!.addView(suggestions, LinearLayout.LayoutParams(-1,48))
        addToolbar()
        addKeyboard()
        refreshSuggestions()
        return root!!
    }

    private fun button(label:String, action:()->Unit, weight:Float=1f, height:Int=keyHeight): Button {
        val fg = if(dark) Color.WHITE else 0xFF172033.toInt()
        return Button(this).apply {
            text=label; textSize=if(label.length>3) 14f else keyTextSize; setTextColor(fg)
            isAllCaps=false; minWidth=0; minimumWidth=0; minHeight=0; minimumHeight=0
            setPadding(2,2,2,2)
            background=GradientDrawable().apply { cornerRadius=14f; setColor(if(dark) 0xFF2A3952.toInt() else Color.WHITE) }
            setOnClickListener { action() }
            val heightPx = (height * resources.displayMetrics.density).toInt()
            layoutParams=LinearLayout.LayoutParams(0,heightPx,weight).apply {
                val margin = (3 * resources.displayMetrics.density).toInt()
                setMargins(margin, margin, margin, margin)
            }
        }
    }

    private fun addToolbar() {
        val bar=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        listOf("AI Fix","Polish","Pidgin","😀","🎙","📋","🎨").forEach { item ->
            bar.addView(button(item,{ when(item) {
                "AI Fix" -> localFix()
                "Polish" -> insertPhrase("I hope this message finds you well.")
                "Pidgin" -> insertPhrase("How far? I dey hope say everything dey go well.")
                "😀" -> showEmojis()
                "🎙" -> startVoice()
                "📋" -> pasteClipboard()
                "🎨" -> toggleTheme()
            } },1f,44))
        }
        root?.addView(bar)
    }

    private fun addKeyboard() {
        listOf("qwertyuiop","asdfghjkl","⇧zxcvbnm⌫").forEach { row ->
            val line=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER }
            row.forEach { ch ->
                val label=ch.toString()
                line.addView(button(label,{ key(label) },if(label=="⇧"||label=="⌫")1.35f else 1f,keyHeight))
            }
            root?.addView(line)
        }
        val bottom=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        bottom.addView(button("?123",{ insertPhrase("123") },1f,keyHeight))
        bottom.addView(button(",",{ key(",") },0.8f,keyHeight))
        bottom.addView(button("English / NG",{ key(" ") },3.8f,keyHeight))
        bottom.addView(button(".",{ key(".") },0.8f,keyHeight))
        bottom.addView(button("↵",{ currentInputConnection?.performEditorAction(currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_UNSPECIFIED) },1f,keyHeight))
        root?.addView(bottom)
    }

    private fun key(k:String) {
        when(k) {
            "⌫" -> { currentInputConnection?.deleteSurroundingText(1,0); if(typed.isNotEmpty()) typed.deleteCharAt(typed.length-1) }
            "⇧" -> { }
            else -> { currentInputConnection?.commitText(k,1); if(k==" ") typed.setLength(0) else typed.append(k.lowercase(Locale.ROOT)) }
        }
        refreshSuggestions()
    }

    private fun refreshSuggestions() {
        val bar=suggestions ?: return
        bar.removeAllViews()
        val token=typed.toString().takeLastWhile { it.isLetter() }.lowercase(Locale.ROOT)
        val options=if(token.isBlank()) listOf("How far?","Abeg","No wahala") else {
            val matches=words.filter { it.startsWith(token) }.take(2)
            (matches + (pidgin[token] ?: emptyList())).distinct().take(3).ifEmpty { listOf(token) }
        }
        options.forEach { word -> bar.addView(button(word,{ replaceCurrentWord(word) },1f,42)) }
    }

    private fun replaceCurrentWord(word:String) {
        val conn=currentInputConnection ?: return
        val before=conn.getTextBeforeCursor(40,0)?.toString() ?: ""
        val count=before.takeLastWhile { it.isLetter() }.length
        if(count>0) conn.deleteSurroundingText(count,0)
        conn.commitText(word,1); typed.setLength(0); refreshSuggestions()
    }

    private fun localFix() {
        val conn=currentInputConnection ?: return
        val before=conn.getTextBeforeCursor(160,0)?.toString() ?: return
        val fixed=before.trim().replace(Regex("\\s+")," ").replace(Regex("(^|[.!?] )([a-z])")) { it.value.uppercase() }
        if(before.isNotEmpty()) { conn.deleteSurroundingText(before.length,0); conn.commitText(fixed,1) }
    }

    private fun insertPhrase(s:String) { currentInputConnection?.commitText(s,1) }

    private fun showEmojis() {
        val line=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        emojis.forEach { e -> line.addView(button(e,{ insertPhrase(e) },1f,52)) }
        root?.addView(line,1)
    }

    private fun pasteClipboard() {
        val cm=getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip=cm.primaryClip
        if(clip!=null && clip.itemCount>0) currentInputConnection?.commitText(clip.getItemAt(0).coerceToText(this),1)
    }

    private fun toggleTheme() {
        dark=!dark
        getSharedPreferences("surekey",MODE_PRIVATE).edit().putBoolean("dark",dark).apply()
        setInputView(onCreateInputView())
    }

    private fun startVoice() {
        if(!SpeechRecognizer.isRecognitionAvailable(this)) { insertPhrase("Voice recognition is not available on this device."); return }
        val recognizer=SpeechRecognizer.createSpeechRecognizer(this)
        recognizer.setRecognitionListener(object: RecognitionListener {
            override fun onReadyForSpeech(params:android.os.Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB:Float) {}
            override fun onBufferReceived(buffer:ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error:Int) { recognizer.destroy() }
            override fun onResults(results:android.os.Bundle?) {
                val spoken=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if(spoken!=null) currentInputConnection?.commitText(spoken,1)
                recognizer.destroy()
            }
            override fun onPartialResults(partialResults:android.os.Bundle?) {}
            override fun onEvent(eventType:Int, params:android.os.Bundle?) {}
        })
        val intent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE,"en-NG")
            putExtra(RecognizerIntent.EXTRA_PROMPT,"Speak to type with SURE KEY")
        }
        try { recognizer.startListening(intent) } catch (_:Exception) { recognizer.destroy() }
    }

    override fun onStartInput(attribute:EditorInfo?, restarting:Boolean) {
        super.onStartInput(attribute,restarting); typed.setLength(0)
    }
}
