package com.surex.surekey

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.content.Context
import android.view.inputmethod.InputMethodManager
import android.widget.*

class SettingsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("surekey", MODE_PRIVATE)
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 28, 24, 24); setBackgroundColor(0xFF101827.toInt()) }
        fun text(s:String, size:Float, color:Int=0xFFFFFFFF.toInt()) = TextView(this).apply { text=s; textSize=size; setTextColor(color); setPadding(0,10,0,10) }
        wrap.addView(text("SURE KEY", 30f, 0xFFFFC857.toInt()))
        wrap.addView(text("Your AI-assisted Nigerian keyboard", 16f))
        wrap.addView(text("Set up your keyboard", 20f, 0xFFFFC857.toInt()))
        wrap.addView(Button(this).apply { text="1. Enable SURE KEY"; setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) } })
        wrap.addView(Button(this).apply { text="2. Select SURE KEY"; setOnClickListener { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker() } })
        val sizeButton = Button(this)
        fun refreshSizeLabel() {
            val size = prefs.getString("key_size", "large") ?: "large"
            sizeButton.text = "Keyboard key size: " + size.replaceFirstChar { it.uppercase() } + " (tap to change)"
        }
        sizeButton.setOnClickListener {
            val current = prefs.getString("key_size", "large") ?: "large"
            val next = when (current) { "large" -> "medium"; "medium" -> "small"; else -> "large" }
            prefs.edit().putString("key_size", next).apply()
            refreshSizeLabel()
            Toast.makeText(this, "Size saved. Reopen the keyboard to apply it.", Toast.LENGTH_LONG).show()
        }
        refreshSizeLabel()
        wrap.addView(text("Keyboard appearance", 20f, 0xFFFFC857.toInt()))
        wrap.addView(sizeButton)
        wrap.addView(text("Large is selected by default. Choose Medium or Small if the keyboard takes too much screen space.", 14f, 0xFFB8C2D1.toInt()))
        wrap.addView(Button(this).apply {
            text = "3. Allow microphone for voice typing"
            setOnClickListener {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 42)
                else Toast.makeText(this@SettingsActivity, "Microphone permission is already allowed", Toast.LENGTH_SHORT).show()
            }
        })
        wrap.addView(text("Features in this first build",18f,0xFFFFC857.toInt()))
        wrap.addView(text("• Nigerian Pidgin word suggestions\n• Emoji panel and colour themes\n• Basic text correction\n• Voice typing (device speech service)\n• Local clipboard paste\n• Offline quick writing tools",15f))
        wrap.addView(text("Privacy: this starter does not send typed text to a server. Voice recognition depends on your Android speech provider. This is an early test build, not a finished production keyboard.",13f,0xFFB8C2D1.toInt()))
        setContentView(ScrollView(this).apply { addView(wrap) })
    }
}
