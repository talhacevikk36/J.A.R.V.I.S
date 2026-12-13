package com.example.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

class WakeService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private var busy = false
    private var awaiting = false
    private var live: LiveSession? = null

    private val wakeWords = listOf("jarvis", "carvis", "çarvis", "jarvıs", "jarwis", "cervis")

    companion object {
        const val ACTION_LIVE = "com.example.jarvis.LIVE"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Speaker.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("jarvis", "Jarvis", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notification.Builder(this, "jarvis")
            .setContentTitle("Jarvis dinliyor")
            .setContentText("\"Hey Jarvis\" de")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(
            this, 1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        )
        running = true
        JarvisState.serviceOn.value = true
        JarvisState.status.value = Status.LISTENING
        if (intent?.action == ACTION_LIVE) toggleLive() else if (live == null) startListening()
        return START_STICKY
    }

    private fun toggleLive() {
        if (live != null) { stopLive(); return }
        busy = true
        awaiting = false
        recognizer?.destroy(); recognizer = null
        JarvisState.live.value = true
        live = LiveSession(applicationContext) { main.post { stopLive() } }.also { it.start() }
    }

    private fun stopLive() {
        val l = live ?: return
        live = null
        l.stop()
        JarvisState.live.value = false
        busy = false
        JarvisState.status.value = Status.LISTENING
        startListening()
    }

    private fun startListening() {
        if (!running || busy) return
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(listener)
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        recognizer?.startListening(i)
    }

    private fun restart(delayMs: Long) {
        main.postDelayed({ startListening() }, delayMs)
    }

    private fun speakThenListen(text: String) {
        busy = true
        scope.launch {
            JarvisState.status.value = Status.SPEAKING
            Speaker.speak(text)
            busy = false
            JarvisState.status.value = Status.LISTENING
            startListening()
        }
    }

    private fun handle(text: String) {
        var command: String? = null
        if (awaiting) {
            command = text
            awaiting = false
        } else {
            val lower = text.lowercase(Locale("tr", "TR"))
            val hit = wakeWords
                .map { lower.indexOf(it) to it }
                .filter { it.first >= 0 }
                .minByOrNull { it.first }
            if (hit != null) {
                command = text.substring(hit.first + hit.second.length)
                    .trim(' ', ',', '.', '!', '?')
                if (command.isEmpty()) {
                    awaiting = true
                    speakThenListen("Efendim?")
                    return
                }
            }
        }
        if (command == null) { restart(100); return }

        busy = true
        val cmd = command
        scope.launch {
            try {
                JarvisController.ask(applicationContext, cmd)
            } finally {
                busy = false
                startListening()
            }
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!busy) JarvisState.status.value = Status.LISTENING
        }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {
            JarvisState.level.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onError(error: Int) {
            JarvisState.level.value = 0f
            restart(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1500 else 300)
        }
        override fun onResults(results: Bundle?) {
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
            if (text.isNullOrBlank()) restart(200) else handle(text)
        }
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    override fun onDestroy() {
        running = false
        live?.stop(); live = null
        JarvisState.live.value = false
        main.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        scope.cancel()
        JarvisState.serviceOn.value = false
        JarvisState.status.value = Status.IDLE
        JarvisState.level.value = 0f
        super.onDestroy()
    }
}
