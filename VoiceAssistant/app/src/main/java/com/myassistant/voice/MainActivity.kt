package com.myassistant.voice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    private val provs = listOf("gemini" to "Google Gemini", "openai" to "ChatGPT (OpenAI)", "claude" to "Claude (Anthropic)", "other" to "Other (OpenAI-compatible)")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = getSharedPreferences("va", MODE_PRIVATE)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad * 2, pad, pad) }
        fun label(t: String) = col.addView(TextView(this).apply { text = "\n$t"; textSize = 13f })
        fun field(v: String, hint: String) = EditText(this).apply { setText(v); this.hint = hint; col.addView(this) }
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() }; col.addView(this) }

        col.addView(TextView(this).apply { text = "Voice Assistant"; textSize = 26f; gravity = Gravity.CENTER })
        label("Assistant name (just say it, no need to open this app)")
        val name = field(p.getString("name", "Jarvis")!!, "Jarvis")

        label("AI brain (answers any question)")
        val spin = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, provs.map { it.second }); col.addView(this) }
        val cur = provs.indexOfFirst { it.first == p.getString("provider", "gemini") }.coerceAtLeast(0)
        spin.setSelection(cur)
        label("API key (from AI Studio for Gemini, platform.openai.com for ChatGPT, console.anthropic.com for Claude)")
        val key = field(p.getString("key", "")!!, "paste API key").apply { inputType = 129 }
        label("Model (leave blank for default)")
        val model = field(p.getString("model", "")!!, "default")
        label("Base URL (only for 'Other')")
        val base = field(p.getString("base", "")!!, "https://api.groq.com/openai/v1")
        spin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(a: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val d = AiClient.DEFAULTS[provs[pos].first]!!
                model.hint = d.first.ifBlank { "model name" }; base.hint = d.second.ifBlank { "not needed" }
            }
            override fun onNothingSelected(a: AdapterView<*>?) {}
        }
        val speak = Switch(this).apply { text = "Speak answers aloud"; isChecked = p.getBoolean("speak", true); col.addView(this) }

        label("Setup (do once)")
        btn("1. Allow microphone & notifications") {
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
            requestPermissions(perms.toTypedArray(), 1)
        }
        btn("2. Allow display over other apps") { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        btn("3. Turn on 'Voice Assistant control'") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        btn("4. Allow unrestricted battery use") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        fun save() = p.edit().putString("name", name.text.toString().trim()).putString("provider", provs[spin.selectedItemPosition].first)
            .putString("key", key.text.toString().trim()).putString("model", model.text.toString().trim())
            .putString("base", base.text.toString().trim()).putBoolean("speak", speak.isChecked).putBoolean("autostart", true).apply()
        label("")
        btn("Save & start listening") {
            save(); stopService(Intent(this, ListenService::class.java))
            startForegroundService(Intent(this, ListenService::class.java))
            Toast.makeText(this, "Listening for \"${name.text}\". You can close this app.", Toast.LENGTH_LONG).show()
        }
        btn("Stop listening") { p.edit().putBoolean("autostart", false).apply(); stopService(Intent(this, ListenService::class.java)) }
        col.addView(TextView(this).apply {
            text = "\nPhone commands: open <any app>, click <button text>, scroll down/up, go back, go home, type <text>, search ..., play ... on YouTube, navigate to ..., call <number>, set timer for 5 minutes, stop.\n\nAnything else goes to the AI, e.g. \"<name>, why is the sky blue?\""
        })
        setContentView(ScrollView(this).apply { addView(col) })
    }
}
