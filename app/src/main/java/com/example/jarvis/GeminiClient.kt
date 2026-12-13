package com.example.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

object GeminiClient {
    // Model kapatılırsa (404) sıradakine geçilir
    private val MODELS = listOf("gemini-4-hydrogen", "gemini-3.8-flash", "gemini-3.5-flash-lite")
    @Volatile private var modelIdx = 0

    private val http = OkHttpClient.Builder()
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    private val history = JSONArray()

    private fun encode(bmp: Bitmap): String {
        val max = 1024f
        val scale = minOf(1f, max / maxOf(bmp.width, bmp.height))
        val b = if (scale < 1f)
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
        else bmp
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, 80, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun post(ctx: Context): JSONObject {
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", Tools.systemPrompt(ctx)))))
            .put("contents", history)
            .put("tools", Tools.tools)
        var last = "Gemini modeli bulunamadı"
        for (i in modelIdx..MODELS.lastIndex) {
            modelIdx = i
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/${MODELS[i]}:generateContent")
                .header("x-goog-api-key", BuildConfig.GEMINI_API_KEY)
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { r ->
                val s = r.body?.string().orEmpty()
                if (r.isSuccessful) return JSONObject(s)
                last = "Gemini ${r.code}: ${s.take(200)}"
                if (r.code != 404) error(last)
            }
        }
        error(last)
    }

    suspend fun chat(ctx: Context, text: String, image: Bitmap?): String = withContext(Dispatchers.IO) {
        if (BuildConfig.GEMINI_API_KEY.isBlank())
            return@withContext "Gemini API anahtarı yok. GitHub secret'ına GEMINI_API_KEY ekle."
        if (history.length() > 40) {
            while (history.length() > 0) history.remove(0)
        }

        val parts = JSONArray().put(JSONObject().put("text", text))
        if (image != null) {
            parts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject().put("mimeType", "image/jpeg").put("data", encode(image))
                )
            )
        }
        history.put(JSONObject().put("role", "user").put("parts", parts))

        repeat(4) {
            val resp = post(ctx)
            val content = resp.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
                ?: return@withContext "Cevap alamadım."
            history.put(content)

            val ps = content.optJSONArray("parts") ?: JSONArray()
            val list = (0 until ps.length()).map { ps.getJSONObject(it) }
            val calls = list.filter { it.has("functionCall") }

            if (calls.isEmpty()) {
                return@withContext list.mapNotNull { it.optString("text").ifBlank { null } }
                    .joinToString(" ").ifBlank { "Tamam." }
            }

            val responses = JSONArray()
            for (c in calls) {
                val fc = c.getJSONObject("functionCall")
                val name = fc.getString("name")
                val result = PhoneActions.run(ctx, name, fc.optJSONObject("args") ?: JSONObject())
                responses.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject().put("name", name)
                            .put("response", JSONObject().put("result", result))
                    )
                )
            }
            history.put(JSONObject().put("role", "user").put("parts", responses))
        }
        "Tamamlandı."
    }
}
