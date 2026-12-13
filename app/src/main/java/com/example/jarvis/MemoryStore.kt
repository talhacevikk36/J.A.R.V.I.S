package com.example.jarvis

import android.content.Context
import android.content.SharedPreferences

/** Kalıcı hafıza: isim, şehir, yakınlar, tercihler... */
object MemoryStore {
    private var sp: SharedPreferences? = null

    fun init(ctx: Context) {
        if (sp == null) sp = ctx.applicationContext.getSharedPreferences("jarvis_memory", Context.MODE_PRIVATE)
    }

    fun all(): Map<String, String> = sp?.all?.mapValues { it.value.toString() } ?: emptyMap()
    fun put(k: String, v: String) { sp?.edit()?.putString(k.lowercase().trim(), v.trim())?.apply() }
    fun remove(k: String) { sp?.edit()?.remove(k.lowercase().trim())?.apply() }

    fun asPrompt(): String {
        val m = all()
        if (m.isEmpty()) return ""
        return "\nKullanıcı hafızası:\n" + m.entries.joinToString("\n") { "- ${it.key}: ${it.value}" }
    }
}
