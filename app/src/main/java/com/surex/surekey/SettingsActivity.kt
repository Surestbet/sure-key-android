package com.surex.surekey

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.*

class SettingsActivity : Activity() {
    private fun isSureKeyEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_INPUT_METHODS) ?: return false
        val imeId = "$packageName/${GboardCloneImeService::class.java.name}"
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
        fun text(s: String, size: Float, color: Int = Color.WHITE) =
            TextView(this).apply { text = s; textSize = size; setTextColor(color); setPadding(0, 10, 0, 10) }
        fun section(name: String) { wrap.addView(text(name, 20f, 0xFFFFC857.toInt())) }
        fun saveToast(message: String = "Saved. Reopen the keyboard to apply changes.") {
            prefs.edit().apply()
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }

        wrap.addView(text("SURE KEY", 32f, 0xFFFFC857.toInt()))
        wrap.addView(text("Your keyboard. Your style. Your words.", 16f, 0xFFB8C2D1.toInt()))
        section("QUICK SETUP")
        wrap.addView(text("Enable SURE KEY in Android settings, then choose it as your keyboard.", 14f, 0xFFB8C2D1.toInt()))
        wrap.addView(Button(this).apply {
            text = "SET UP SURE KEY"
            setOnClickListener {
                if (isSureKeyEnabled()) (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
                else {
                    startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                    Toast.makeText(this@SettingsActivity, "Turn on SURE KEY, return here, then tap SET UP SURE KEY again.", Toast.LENGTH_LONG).show()
                }
            }
        })

        section("KEYBOARD INTERFACE")
        wrap.addView(text("Choose how your keys look. Box gives you square keys; Soft and Rounded have curved corners.", 14f, 0xFFB8C2D1.toInt()))
        val styleButton = Button(this)
        fun refreshStyle() {
            val style = prefs.getString("key_style", "box") ?: "box"
            styleButton.text = "Key shape: " + when (style) { "rounded" -> "Rounded"; "soft" -> "Soft corners"; else -> "Box / Square" } + " • Tap to change"
        }
        styleButton.setOnClickListener {
            val next = when (prefs.getString("key_style", "box")) { "box" -> "soft"; "soft" -> "rounded"; else -> "box" }
            prefs.edit().putString("key_style", next).apply()
            refreshStyle()
            saveToast()
        }
        refreshStyle()
        wrap.addView(styleButton)

        section("KEYBOARD PREFERENCES")
        val borders = CheckBox(this).apply {
            text = "Show key borders"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("show_key_borders", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("show_key_borders", checked).apply()
                saveToast("Key border preference saved.")
            }
        }
        wrap.addView(borders)

        section("KEYBOARD THEME")
        val themeButton = Button(this)
        fun refreshTheme() { themeButton.text = "Keyboard background: " + if (prefs.getBoolean("dark", true)) "Dark" else "Light" + " • Tap to change" }
        themeButton.setOnClickListener {
            prefs.edit().putBoolean("dark", !prefs.getBoolean("dark", true)).apply()
            refreshTheme()
            saveToast("Theme saved. Reopen the keyboard to apply it.")
        }
        refreshTheme()
        wrap.addView(themeButton)

        section("KEYBOARD COLOURS")
        wrap.addView(text("Choose an accent colour for highlighted keys and controls.", 14f, 0xFFB8C2D1.toInt()))
        val palette = listOf(
            "Ocean blue" to "#0A84FF", "Purple" to "#9B59B6", "Green" to "#20A464",
            "Red" to "#E74C3C", "Orange" to "#F39C12", "Pink" to "#E84393",
            "Teal" to "#00A6A6", "Gold" to "#D4A017"
        )
        palette.forEach { (name, hex) ->
            wrap.addView(Button(this).apply {
                text = "$name  $hex"
                setOnClickListener {
                    prefs.edit().putString("accent_color", hex).apply()
                    saveToast("$name selected.")
                }
            })
        }

        section("CUSTOM COLOUR")
        wrap.addView(text("Adjust red, green and blue to create your own accent colour.", 14f, 0xFFB8C2D1.toInt()))
        val preview = TextView(this).apply {
            text = "SURE KEY colour preview"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(12, 14, 12, 14)
        }
        val channels = intArrayOf(10, 132, 255)
        val bars = mutableListOf<SeekBar>()
        listOf("Red", "Green", "Blue").forEachIndexed { index, label ->
            wrap.addView(text(label, 14f, 0xFFB8C2D1.toInt()))
            bars.add(SeekBar(this).apply {
                max = 255
                progress = channels[index]
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                        channels[index] = value
                        preview.setBackgroundColor(Color.rgb(channels[0], channels[1], channels[2]))
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
            }.also { wrap.addView(it) })
        }
        preview.setBackgroundColor(Color.rgb(channels[0], channels[1], channels[2]))
        wrap.addView(preview)
        wrap.addView(Button(this).apply {
            text = "SAVE MY CUSTOM COLOUR"
            setOnClickListener {
                val hex = String.format("#%02X%02X%02X", channels[0], channels[1], channels[2])
                prefs.edit().putString("accent_color", hex).apply()
                saveToast("Your custom colour has been saved.")
            }
        })

        section("SPELLING & WORD CORRECTION")
        val correction = CheckBox(this).apply {
            text = "Show spelling corrections in the suggestion bar"
            setTextColor(Color.WHITE)
            buttonTintList = android.content.res.ColorStateList.valueOf(0xFFFFC857.toInt())
            isChecked = prefs.getBoolean("correction_enabled", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("correction_enabled", checked).apply()
                saveToast(if (checked) "Spelling suggestions enabled." else "Spelling suggestions disabled.")
            }
        }
        wrap.addView(correction)
        wrap.addView(text("When Android has a spell-checking service available, SURE KEY will show suggested corrections above the keys. Tap a suggestion to replace the misspelled word. Available suggestions depend on the language and spell-checker installed on your phone.", 13f, 0xFFB8C2D1.toInt()))

        section("KEY SIZE")
        val sizeButton = Button(this)
        fun refreshSize() {
            val size = prefs.getString("key_size", "extra_large") ?: "extra_large"
            sizeButton.text = "Key size: " + size.replace('_', ' ').split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } } + " • Tap to change"
        }
        sizeButton.setOnClickListener {
            val next = when (prefs.getString("key_size", "extra_large")) { "extra_large" -> "large"; "large" -> "medium"; else -> "extra_large" }
            prefs.edit().putString("key_size", next).apply()
            refreshSize()
            saveToast()
        }
        refreshSize()
        wrap.addView(sizeButton)

        wrap.addView(Button(this).apply {
            text = "Allow microphone for voice typing"
            setOnClickListener {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 42)
                else Toast.makeText(this@SettingsActivity, "Microphone permission is already allowed", Toast.LENGTH_SHORT).show()
            }
        })
        section("FEATURES & PRIVACY")
        wrap.addView(text("• Nigerian Pidgin suggestions\n• Emoji panel and clipboard history\n• Spelling suggestions (device spell checker)\n• Voice typing (device speech service)\n• Custom keyboard colours and shapes\n\nPrivacy: SURE KEY processes spelling suggestions, grammar improvements and reply templates locally on this phone. Text entered into the offline writing assistant is not sent to OpenAI, Supabase or another AI service. Do not use writing tools in password or private fields.", 14f, 0xFFB8C2D1.toInt()))
        setContentView(ScrollView(this).apply { addView(wrap) })
    }
}
