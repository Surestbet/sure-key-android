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
    private fun isSureKeyEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_INPUT_METHODS) ?: return false
        val imeId = "$packageName/${SureKeyService::class.java.name}"
        return enabled.split(":").any { it.equals(imeId, ignoreCase = true) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("surekey", MODE_PRIVATE)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(0xFF101827.toInt())
        }
        fun text(s: String, size: Float, color: Int = 0xFFFFFFFF.toInt()) =
            TextView(this).apply { text = s; textSize = size; setTextColor(color); setPadding(0, 10, 0, 10) }

        wrap.addView(text("SURE KEY", 32f, 0xFFFFC857.toInt()))
        wrap.addView(text("Your keyboard. Your style. Your words.", 17f))
        wrap.addView(text("QUICK SETUP", 20f, 0xFFFFC857.toInt()))
        wrap.addView(text("Tap the button below. Android will guide you through enabling SURE KEY and choosing it as your keyboard.", 15f, 0xFFB8C2D1.toInt()))

        wrap.addView(Button(this).apply {
            text = "SET UP SURE KEY"
            textSize = 18f
            setOnClickListener {
                if (isSureKeyEnabled()) {
                    (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
                } else {
                    startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                    Toast.makeText(this@SettingsActivity, "Turn on SURE KEY, return here, then tap SET UP SURE KEY again.", Toast.LENGTH_LONG).show()
                }
            }
        })

        wrap.addView(text("Keyboard size", 20f, 0xFFFFC857.toInt()))
        val sizeButton = Button(this)
        fun refreshSizeLabel() {
            val size = prefs.getString("key_size", "extra_large") ?: "extra_large"
            sizeButton.text = "Key size: " + size.replace('_', ' ').split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } } + " • Tap to change"
        }
        sizeButton.setOnClickListener {
            val current = prefs.getString("key_size", "extra_large") ?: "extra_large"
            val next = when (current) { "extra_large" -> "large"; "large" -> "medium"; else -> "extra_large" }
            prefs.edit().putString("key_size", next).apply()
            refreshSizeLabel()
            Toast.makeText(this, "Size saved. Close and reopen the keyboard to apply it.", Toast.LENGTH_LONG).show()
        }
        refreshSizeLabel()
        wrap.addView(sizeButton)
        wrap.addView(text("Extra Large is selected by default. You can change this at any time.", 14f, 0xFFB8C2D1.toInt()))

        wrap.addView(Button(this).apply {
            text = "Allow microphone for voice typing"
            setOnClickListener {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 42)
                else Toast.makeText(this@SettingsActivity, "Microphone permission is already allowed", Toast.LENGTH_SHORT).show()
            }
        })

        wrap.addView(text("Included features", 18f, 0xFFFFC857.toInt()))
        wrap.addView(text("• Nigerian Pidgin suggestions\n• Emoji panel and colour themes\n• Basic text correction\n• Voice typing (device speech service)\n• Clipboard paste\n• Quick writing tools", 15f))
        wrap.addView(text("Privacy: this starter keyboard does not send typed text to a server. Voice recognition depends on your Android speech provider. Some advanced features are still being developed.", 13f, 0xFFB8C2D1.toInt()))
        setContentView(ScrollView(this).apply { addView(wrap) })
    }
}