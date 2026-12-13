package com.example.jarvis

import android.content.Context
import android.graphics.Bitmap

object JarvisController {
    suspend fun ask(ctx: Context, text: String, image: Bitmap? = null) {
        JarvisState.add(Msg(text, true))
        JarvisState.status.value = Status.THINKING

        val reply = try {
            GeminiClient.chat(ctx, text, image)
        } catch (e: Exception) {
            "Hata: ${e.message}"
        }
        JarvisState.add(Msg(reply, false))

        JarvisState.status.value = Status.SPEAKING
        Speaker.speak(reply.replace(Regex("[*#_`]"), ""))

        JarvisState.status.value =
            if (JarvisState.serviceOn.value) Status.LISTENING else Status.IDLE
    }
}
