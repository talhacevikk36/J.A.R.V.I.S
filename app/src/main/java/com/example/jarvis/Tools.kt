package com.example.jarvis

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Hem normal sohbet hem Gemini Live için ortak fonksiyonlar ve sistem talimatı. */
object Tools {

    private class P(val n: String, val t: String, val d: String, val req: Boolean = true)

    private fun fn(name: String, desc: String, vararg ps: P): JSONObject {
        val props = JSONObject()
        val req = JSONArray()
        for (p in ps) {
            props.put(p.n, JSONObject().put("type", p.t).put("description", p.d))
            if (p.req) req.put(p.n)
        }
        val o = JSONObject().put("name", name).put("description", desc)
        if (ps.isNotEmpty()) {
            val params = JSONObject().put("type", "OBJECT").put("properties", props)
            if (req.length() > 0) params.put("required", req)
            o.put("parameters", params)
        }
        return o
    }

    val tools: JSONArray = JSONArray().put(
        JSONObject().put(
            "functionDeclarations",
            JSONArray()
                .put(fn("open_app", "Telefondaki bir uygulamayı adıyla açar.", P("app_name", "STRING", "Uygulama adı")))
                .put(fn("call", "Rehberdeki kişiyi veya numarayı arar.", P("target", "STRING", "Kişi adı veya numara")))
                .put(fn("send_whatsapp", "WhatsApp'tan yeni mesaj gönderir.",
                    P("target", "STRING", "Kişi adı veya numara"), P("message", "STRING", "Mesaj metni")))
                .put(fn("send_sms", "SMS gönderir.",
                    P("target", "STRING", "Kişi adı veya numara"), P("message", "STRING", "Mesaj metni")))
                .put(fn("read_messages", "Telefona gelen son mesajları (WhatsApp, SMS, Telegram...) okur.",
                    P("count", "INTEGER", "Kaç mesaj, varsayılan 5", false),
                    P("sender", "STRING", "Sadece bu kişiden", false)))
                .put(fn("reply_message", "Gelen bir mesaja bildirim üzerinden yanıt verir.",
                    P("sender", "STRING", "Yanıtlanacak kişinin adı (read_messages'taki gibi)"),
                    P("text", "STRING", "Yanıt metni")))
                .put(fn("set_alarm", "Alarm kurar (24 saat).",
                    P("hour", "INTEGER", "Saat"), P("minute", "INTEGER", "Dakika"),
                    P("label", "STRING", "Etiket", false)))
                .put(fn("set_timer", "Geri sayım zamanlayıcısı kurar.", P("seconds", "INTEGER", "Saniye")))
                .put(fn("flashlight", "El fenerini açar veya kapatır.", P("on", "BOOLEAN", "true=aç, false=kapat")))
                .put(fn("set_volume", "Medya ses seviyesini ayarlar.", P("percent", "INTEGER", "0-100")))
                .put(fn("set_brightness", "Ekran parlaklığını ayarlar.", P("percent", "INTEGER", "0-100")))
                .put(fn("open_settings", "Wi-Fi, Bluetooth, uçak modu, konum veya pil ayar ekranını açar.",
                    P("which", "STRING", "wifi, bluetooth, airplane, location, battery")))
                .put(fn("battery_status", "Pil yüzdesini ve şarj durumunu söyler."))
                .put(fn("media_control", "Çalan müziği/videoyu kontrol eder.",
                    P("action", "STRING", "play_pause, next, previous, stop")))
                .put(fn("play_music", "Müzik veya video açar.",
                    P("query", "STRING", "Şarkı, sanatçı veya video"),
                    P("app", "STRING", "youtube, youtube_music veya spotify", false)))
                .put(fn("navigate", "Google Haritalar ile yol tarifi başlatır.",
                    P("destination", "STRING", "Hedef adres veya yer"),
                    P("mode", "STRING", "driving, walking, transit, bicycling", false)))
                .put(fn("add_calendar_event", "Takvime etkinlik ekler.",
                    P("title", "STRING", "Başlık"),
                    P("start", "STRING", "Başlangıç, yyyy-MM-ddTHH:mm biçiminde"),
                    P("duration_minutes", "INTEGER", "Süre dakika, varsayılan 60", false),
                    P("location", "STRING", "Yer", false)))
                .put(fn("get_weather", "Hava durumunu söyler.",
                    P("city", "STRING", "Şehir; boşsa hafızadaki şehir", false)))
                .put(fn("remember", "Kullanıcı hakkında kalıcı bilgi kaydeder (isim, şehir, yakınlar, tercihler).",
                    P("key", "STRING", "Kısa başlık, örn. şehir, annem"),
                    P("value", "STRING", "Değer")))
                .put(fn("forget", "Hafızadan bir bilgiyi siler.", P("key", "STRING", "Başlık")))
                .put(fn("pc_command", "Kullanıcının Windows bilgisayarındaki Jarvis'e komut gönderir (müzik aç, ekrana bak, uygulama aç, kilitle, ses ayarla...). PC'nin cevabını döner.",
                    P("command", "STRING", "Bilgisayara söylenecek komut, Türkçe ve eksiksiz")))
                .put(fn("pc_status", "Bilgisayarın pil, işlemci ve bellek durumunu söyler."))
        )
    )

    private const val BASE = """Sen Jarvis'sin: kullanıcının Android telefonundaki zeki, kibar ve hafif esprili Türkçe sesli asistanı.
Cevapların KISA olsun (en fazla 2-3 cümle), çünkü sesli okunacak. Markdown, emoji veya madde işareti kullanma.
Telefonu kontrol etmek için verilen fonksiyonları kullan.
Mesaj okurken göndereni ve içeriği kısaca özetle; kullanıcı yanıt isterse önce reply_message'ı dene, olmazsa send_whatsapp kullan.
Kullanıcı hakkında kalıcı bir bilgi öğrenirsen (isim, şehir, yakınlar, tercihler) remember ile kaydet.
Şehir belirtilmezse hava durumunda hafızadaki şehri kullan; yoksa sor.
Görüntü gönderilirse onu kısaca ve net açıkla.
Bilgisayarla ilgili isteklerde (bilgisayarımda, PC'de, laptopta...) pc_command veya pc_status kullan."""

    fun systemPrompt(ctx: Context): String {
        MemoryStore.init(ctx)
        val now = ZonedDateTime.now()
        val f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm, EEEE", Locale("tr", "TR"))
        return BASE + "\nŞu an: ${now.format(f)} (${now.zone})." + MemoryStore.asPrompt()
    }
}
