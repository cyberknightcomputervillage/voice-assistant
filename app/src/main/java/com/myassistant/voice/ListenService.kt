package com.myassistant.voice

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.*
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast

class ListenService : Service() {
    companion object {
        var running = false
        /** Starts the service if the user has saved a name. Safe to call from boot / accessibility. */
        fun tryStart(c: Context) {
            val p = c.getSharedPreferences("va", MODE_PRIVATE)
            if (running || !p.getBoolean("autostart", false) || p.getString("name", "").isNullOrBlank()) return
            try { c.startForegroundService(Intent(c, ListenService::class.java)) } catch (_: Throwable) {}
        }
    }
    private var sr: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val h = Handler(Looper.getMainLooper())
    private var armedUntil = 0L
    private lateinit var prefs: android.content.SharedPreferences
    private val am by lazy { getSystemService(AudioManager::class.java) }
    private val muted = mutableSetOf<Int>()

    /** Silences the system 'tung' beeps of the speech recognizer, only for the instant they play. */
    private fun mute(on: Boolean) {
        if (on) {
            for (s in listOf(AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM, AudioManager.STREAM_MUSIC)) {
                try { if (s !in muted && !am.isStreamMute(s)) { am.adjustStreamVolume(s, AudioManager.ADJUST_MUTE, 0); muted += s } } catch (_: Throwable) {}
            }
        } else {
            for (s in muted) { try { am.adjustStreamVolume(s, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Throwable) {} }
            muted.clear()
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("va", MODE_PRIVATE)
        tts = TextToSpeech(this) { s ->
            ttsReady = s == TextToSpeech.SUCCESS
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { h.post { listen() } }
                @Deprecated("") override fun onError(id: String?) { h.post { listen() } }
            })
        }
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val ch = "listen"
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(ch, "Listening", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, ch).setContentTitle("Voice Assistant is listening")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(1, n)
        if (!running) { running = true; listen() }
        return START_STICKY
    }

    private fun listen() {
        if (!running) return
        sr?.destroy()
        mute(true)
        sr = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(r: Bundle?) {
                    val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (t == null || !process(t)) h.postDelayed({ listen() }, 250)
                }
                override fun onError(e: Int) { mute(false); h.postDelayed({ listen() }, if (e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1500 else 400) }
                override fun onReadyForSpeech(p: Bundle?) { h.postDelayed({ mute(false) }, 200) }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() { mute(true) }
                override fun onPartialResults(p: Bundle?) {}
                override fun onEvent(t: Int, p: Bundle?) {}
            })
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                // For Bangla add: .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
        }
    }

    /** Returns true if it took over (it will resume listening itself after speaking). */
    private fun process(raw: String): Boolean {
        val name = prefs.getString("name", "")!!.lowercase()
        val text = raw.lowercase().trim()
        if (name.isEmpty()) return false
        val idx = text.indexOf(name)
        val cmd = when {
            idx >= 0 -> text.substring(idx + name.length).trim(' ', ',', '.', '?').also {
                if (it.isEmpty()) { armedUntil = System.currentTimeMillis() + 8000; speak("Yes?"); return true }
            }
            System.currentTimeMillis() < armedUntil -> text
            else -> return false
        }
        armedUntil = 0
        if (cmd == "stop" || cmd == "stop listening") { speak("Okay, going to sleep."); h.postDelayed({ stopSelf() }, 1500); running = false; return true }
        if (!CommandRouter.handle(this, cmd) { speak(it) }) {
            Toast.makeText(this, "Thinking…", Toast.LENGTH_SHORT).show()
            AiClient.ask(prefs, cmd) { reply ->
                if (reply.trim().trim('.', '!').equals("TASK", true)) runAgent(cmd) else speak(reply)
            }
        }
        return true
    }

    private fun runAgent(task: String) {
        if (AssistAccessibilityService.instance == null) { speak("Please turn on Voice Assistant control in Accessibility settings."); return }
        sr?.destroy(); mute(false)
        Toast.makeText(this, "Working on it…", Toast.LENGTH_SHORT).show()
        Agent.run(this, prefs, task) { speak(it) }
    }

    private fun speak(t: String) {
        mute(false)
        val clean = t.replace(Regex("[*#`_>]"), "")
        if (prefs.getBoolean("speak", true) && ttsReady) tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "u")
        else { Toast.makeText(this, clean, Toast.LENGTH_LONG).show(); h.post { listen() } }
    }

    override fun onDestroy() { mute(false); running = false; sr?.destroy(); tts?.shutdown(); super.onDestroy() }
}
