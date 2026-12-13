package com.example.jarvis

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/** Gemini Live API: gerçek zamanlı, araya girilebilen sesli konuşma (WebSocket). */
class LiveSession(ctx: Context, private val onClosed: () -> Unit) {

    private val app = ctx.applicationContext
    private val client = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val playQueue = Channel<ByteArray>(Channel.UNLIMITED)
    private val audioManager = app.getSystemService(AudioManager::class.java)

    private var ws: WebSocket? = null
    private var rec: AudioRecord? = null
    private var track: AudioTrack? = null
    private var micJob: Job? = null
    @Volatile private var closing = false
    private val userBuf = StringBuilder()
    private val modelBuf = StringBuilder()

    fun start() {
        if (BuildConfig.GEMINI_API_KEY.isBlank()) {
            JarvisState.add(Msg("Gemini API anahtarı yok (GEMINI_API_KEY).", false))
            onClosed(); return
        }
        @Suppress("DEPRECATION")
        run {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isSpeakerphoneOn = true
        }
        val url = "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent" +
            "?key=${BuildConfig.GEMINI_API_KEY}"
        ws = client.newWebSocket(Request.Builder().url(url).build(), listener)
        startPlayback()
    }

    private fun setup(): String {
        val setup = JSONObject()
            .put("model", "models/${BuildConfig.GEMINI_LIVE_MODEL}")
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceConfig",
                    JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", "Charon")))))
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(
                JSONObject().put("text", Tools.systemPrompt(app) +
                    "\nTürkçe, doğal ve kısa konuş. Kullanıcı sözünü keserse hemen sus."))))
            .put("tools", Tools.tools)
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
            .put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
        return JSONObject().put("setup", setup).toString()
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(setup())
        }
        override fun onMessage(webSocket: WebSocket, text: String) = handle(text)
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = handle(bytes.utf8())
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (!closing) {
                JarvisState.add(Msg("Canlı bağlantı koptu: ${t.message ?: response?.code}", false))
                finish()
            }
        }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (!closing) {
                if (reason.isNotBlank()) JarvisState.add(Msg("Canlı oturum kapandı: $reason", false))
                finish()
            }
        }
    }

    private fun handle(raw: String) {
        val j = try { JSONObject(raw) } catch (_: Exception) { return }

        if (j.has("setupComplete")) {
            JarvisState.status.value = Status.LISTENING
            startMic()
            return
        }

        j.optJSONObject("serverContent")?.let { sc ->
            if (sc.optBoolean("interrupted")) {
                while (playQueue.tryReceive().isSuccess) { }
                track?.pause(); track?.flush(); track?.play()
                JarvisState.status.value = Status.LISTENING
            }
            sc.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
                for (i in 0 until parts.length()) {
                    val data = parts.getJSONObject(i).optJSONObject("inlineData")?.optString("data")
                    if (!data.isNullOrEmpty()) {
                        JarvisState.status.value = Status.SPEAKING
                        playQueue.trySend(Base64.decode(data, Base64.DEFAULT))
                    }
                }
            }
            sc.optJSONObject("inputTranscription")?.optString("text")?.let { userBuf.append(it) }
            sc.optJSONObject("outputTranscription")?.optString("text")?.let { modelBuf.append(it) }
            if (sc.optBoolean("turnComplete")) {
                flushTranscripts()
                JarvisState.status.value = Status.LISTENING
            }
        }

        j.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { calls ->
            val list = (0 until calls.length()).map { calls.getJSONObject(it) }
            scope.launch {
                val responses = JSONArray()
                for (c in list) {
                    val name = c.getString("name")
                    val result = PhoneActions.run(app, name, c.optJSONObject("args") ?: JSONObject())
                    responses.put(JSONObject()
                        .put("id", c.optString("id"))
                        .put("name", name)
                        .put("response", JSONObject().put("result", result)))
                }
                ws?.send(JSONObject().put("toolResponse",
                    JSONObject().put("functionResponses", responses)).toString())
            }
        }

        if (j.has("goAway")) {
            JarvisState.add(Msg("Canlı oturum süresi doldu, tekrar başlat.", false))
            finish()
        }
    }

    private fun flushTranscripts() {
        val u = userBuf.toString().trim()
        val m = modelBuf.toString().trim()
        userBuf.setLength(0); modelBuf.setLength(0)
        if (u.isNotEmpty()) JarvisState.add(Msg(u, true))
        if (m.isNotEmpty()) JarvisState.add(Msg(m, false))
    }

    private fun startPlayback() {
        val min = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder()
                .setSampleRate(24000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(min * 4)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        t.play()
        track = t
        scope.launch {
            for (chunk in playQueue) {
                if (!isActive) break
                track?.write(chunk, 0, chunk.size)
            }
        }
    }

    private fun startMic() {
        if (micJob != null) return
        val min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val chunk = 3200
        val r = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, chunk * 2)
            )
        } catch (e: SecurityException) {
            JarvisState.add(Msg("Mikrofon izni yok.", false)); finish(); return
        }
        if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(r.audioSessionId)?.enabled = true
        if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(r.audioSessionId)?.enabled = true
        rec = r
        r.startRecording()
        micJob = scope.launch {
            val buf = ByteArray(chunk)
            while (isActive && !closing) {
                val n = r.read(buf, 0, buf.size)
                if (n <= 0) continue
                var sum = 0.0
                var k = 0
                while (k + 1 < n) {
                    val s = ((buf[k + 1].toInt() shl 8) or (buf[k].toInt() and 0xFF)).toShort().toInt()
                    sum += s.toDouble() * s
                    k += 2
                }
                JarvisState.level.value = (sqrt(sum / (n / 2)) / 6000.0).toFloat().coerceIn(0f, 1f)
                val msg = JSONObject().put("realtimeInput", JSONObject().put("audio",
                    JSONObject()
                        .put("data", Base64.encodeToString(buf, 0, n, Base64.NO_WRAP))
                        .put("mimeType", "audio/pcm;rate=16000")))
                ws?.send(msg.toString())
            }
        }
    }

    private fun finish() {
        if (closing) return
        stop()
        onClosed()
    }

    fun stop() {
        if (closing) return
        closing = true
        micJob?.cancel()
        try { rec?.stop() } catch (_: Exception) { }
        rec?.release(); rec = null
        try { track?.stop() } catch (_: Exception) { }
        track?.release(); track = null
        try { ws?.close(1000, null) } catch (_: Exception) { }
        scope.cancel()
        playQueue.close()
        @Suppress("DEPRECATION")
        run {
            audioManager.isSpeakerphoneOn = false
            audioManager.mode = AudioManager.MODE_NORMAL
        }
        JarvisState.level.value = 0f
    }
}
