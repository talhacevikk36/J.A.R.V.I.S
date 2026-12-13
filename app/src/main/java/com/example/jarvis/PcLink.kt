package com.example.jarvis

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** Telefon -> Windows PC köprüsü (aynı Wi-Fi). Kod biçimi: 192.168.1.5:8765/AB12CD34 */
object PcLink {
    private const val PREF = "jarvis_pc"
    private const val DISCOVERY_PORT = 8766

    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .callTimeout(70, TimeUnit.SECONDS)
        .build()

    private class Target(val host: String, val port: Int, val token: String)

    private fun sp(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun code(ctx: Context): String = sp(ctx).getString("code", "") ?: ""

    private fun parse(raw: String): Target? {
        val t = raw.trim()
        val slash = t.indexOf('/')
        if (slash < 0) return null
        val hp = t.substring(0, slash).split(":")
        val token = t.substring(slash + 1).trim()
        if (hp.size != 2 || token.isEmpty() || hp[0].isBlank()) return null
        val port = hp[1].toIntOrNull() ?: return null
        return Target(hp[0].trim(), port, token)
    }

    fun save(ctx: Context, raw: String): Boolean {
        if (parse(raw) == null) return false
        sp(ctx).edit().putString("code", raw.trim()).apply()
        return true
    }

    /** IP değiştiyse PC'yi yerel ağda yayınla bulur. */
    private fun discover(): Pair<String, Int>? {
        return try {
            DatagramSocket().use { sock ->
                sock.broadcast = true
                sock.soTimeout = 2000
                val msg = "JARVIS_DISCOVER".toByteArray()
                sock.send(DatagramPacket(msg, msg.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT))
                val buf = ByteArray(512)
                val pkt = DatagramPacket(buf, buf.size)
                sock.receive(pkt)
                val j = JSONObject(String(pkt.data, 0, pkt.length))
                val host = pkt.address.hostAddress
                if (host == null) null else Pair(host, j.optInt("port", 8765))
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun call(t: Target, host: String, port: Int, path: String, body: String?): String {
        val rb = Request.Builder()
            .url("http://$host:$port$path")
            .header("X-Jarvis-Token", t.token)
        if (body != null) rb.post(body.toRequestBody("application/json".toMediaType()))
        http.newCall(rb.build()).execute().use { r ->
            val s = r.body?.string().orEmpty()
            if (r.code == 401) return "PC kodu yanlış. PC'deki Ayarlar'dan kodu tekrar gir."
            if (!r.isSuccessful) return "PC hatası: ${r.code}"
            return JSONObject(s).optString("reply", "Tamam.")
        }
    }

    private fun request(ctx: Context, path: String, body: String?): String {
        val t = parse(code(ctx))
            ?: return "Bilgisayar eşleşmemiş. Uygulamadaki 'PC bağlantısı' düğmesinden kodu gir."
        return try {
            call(t, t.host, t.port, path, body)
        } catch (e: IOException) {
            val d = discover() ?: return "Bilgisayara ulaşılamadı. PC açık ve aynı Wi-Fi'de mi?"
            sp(ctx).edit().putString("code", "${d.first}:${d.second}/${t.token}").apply()
            try {
                call(t, d.first, d.second, path, body)
            } catch (e2: Exception) {
                "Bilgisayara ulaşılamadı: ${e2.message}"
            }
        }
    }

    fun command(ctx: Context, text: String): String {
        if (text.isBlank()) return "Komut boş."
        return request(ctx, "/command", JSONObject().put("text", text).toString())
    }

    fun status(ctx: Context): String = request(ctx, "/status", null)
}
