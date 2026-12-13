package com.example.jarvis

import android.Manifest
import android.app.SearchManager
import android.app.RemoteInput
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale

object PhoneActions {

    private val http = OkHttpClient()

    fun run(ctx0: Context, name: String, args: JSONObject): String {
        val ctx = ctx0.applicationContext
        MemoryStore.init(ctx)
        return try {
            when (name) {
                "open_app" -> openApp(ctx, args.optString("app_name"))
                "call" -> call(ctx, args.optString("target"))
                "send_whatsapp" -> sendWhatsapp(ctx, args.optString("target"), args.optString("message"))
                "send_sms" -> sendSms(ctx, args.optString("target"), args.optString("message"))
                "read_messages" -> readMessages(ctx, args.optInt("count", 5), args.optString("sender"))
                "reply_message" -> replyMessage(ctx, args.optString("sender"), args.optString("text"))
                "set_alarm" -> setAlarm(ctx, args.optInt("hour"), args.optInt("minute"), args.optString("label", "Jarvis"))
                "set_timer" -> setTimer(ctx, args.optInt("seconds"))
                "flashlight" -> flashlight(ctx, args.optBoolean("on", true))
                "set_volume" -> setVolume(ctx, args.optInt("percent"))
                "set_brightness" -> setBrightness(ctx, args.optInt("percent"))
                "open_settings" -> openSettings(ctx, args.optString("which"))
                "battery_status" -> battery(ctx)
                "media_control" -> mediaControl(ctx, args.optString("action"))
                "play_music" -> playMusic(ctx, args.optString("query"), args.optString("app"))
                "navigate" -> navigate(ctx, args.optString("destination"), args.optString("mode"))
                "add_calendar_event" -> addEvent(
                    ctx, args.optString("title"), args.optString("start"),
                    args.optInt("duration_minutes", 60), args.optString("location")
                )
                "get_weather" -> weather(args.optString("city"))
                "remember" -> { MemoryStore.put(args.optString("key"), args.optString("value")); "Kaydettim." }
                "forget" -> { MemoryStore.remove(args.optString("key")); "Sildim." }
                "pc_command" -> PcLink.command(ctx, args.optString("command"))
                "pc_status" -> PcLink.status(ctx)
                else -> "Bilinmeyen komut: $name"
            }
        } catch (e: Exception) {
            "Hata: ${e.message}"
        }
    }

    // ---------- yardımcılar ----------
    private fun norm(s: String) = s.lowercase(Locale("tr", "TR")).replace(" ", "")

    private fun launch(ctx: Context, i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
    }

    private fun has(ctx: Context, perm: String) =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    private fun findNumber(ctx: Context, nameOrNumber: String): String? {
        if (nameOrNumber.any { it.isDigit() } && nameOrNumber.none { it.isLetter() }) {
            return nameOrNumber.filter { it.isDigit() || it == '+' }
        }
        if (!has(ctx, Manifest.permission.READ_CONTACTS)) return null
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$nameOrNumber%"), null
        )?.use { c -> if (c.moveToFirst()) return c.getString(0) }
        return null
    }

    private fun getJson(url: String): JSONObject =
        http.newCall(Request.Builder().url(url).build()).execute().use { JSONObject(it.body!!.string()) }

    // ---------- uygulama / arama ----------
    private fun openApp(ctx: Context, appName: String): String {
        val pm = ctx.packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
        val q = norm(appName)
        val match = apps.firstOrNull { norm(it.loadLabel(pm).toString()).contains(q) }
            ?: apps.firstOrNull { q.contains(norm(it.loadLabel(pm).toString())) }
            ?: return "'$appName' uygulaması bulunamadı."
        val intent = pm.getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return "Uygulama açılamadı."
        launch(ctx, intent)
        return "${match.loadLabel(pm)} açıldı."
    }

    private fun call(ctx: Context, target: String): String {
        val number = findNumber(ctx, target) ?: return "'$target' için numara bulunamadı."
        val action = if (has(ctx, Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL
        launch(ctx, Intent(action, Uri.parse("tel:$number")))
        return "$target aranıyor."
    }

    // ---------- mesajlar ----------
    private fun waNumber(raw: String): String {
        val d = raw.filter { it.isDigit() }
        return when {
            d.startsWith("00") -> d.drop(2)
            d.startsWith("0") -> "90" + d.drop(1)
            d.length == 10 -> "90$d"
            else -> d
        }
    }

    private fun sendWhatsapp(ctx: Context, target: String, message: String): String {
        val raw = findNumber(ctx, target) ?: return "'$target' için numara bulunamadı."
        val uri = Uri.parse("https://wa.me/${waNumber(raw)}?text=${Uri.encode(message)}")
        val auto = WaSendService.isEnabled(ctx)
        if (auto) WaSendService.arm()
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try {
                launch(ctx, Intent(Intent.ACTION_VIEW, uri).setPackage(pkg))
                return if (auto) "$target kişisine WhatsApp mesajı gönderiliyor."
                else "Mesaj hazırlandı ama otomatik gönderim için erişilebilirlik izni gerekli. Gönder'e kendin bas."
            } catch (_: Exception) { }
        }
        WaSendService.disarm()
        return "WhatsApp yüklü değil."
    }

    private fun sendSms(ctx: Context, target: String, message: String): String {
        val number = findNumber(ctx, target) ?: return "'$target' için numara bulunamadı."
        if (!has(ctx, Manifest.permission.SEND_SMS)) return "SMS izni verilmemiş."
        val sm = ctx.getSystemService(SmsManager::class.java)
        sm.sendMultipartTextMessage(number, null, sm.divideMessage(message), null, null)
        return "SMS gönderildi."
    }

    private fun readMessages(ctx: Context, count: Int, sender: String): String {
        if (!NotifService.isEnabled(ctx))
            return "Mesaj okuma izni kapalı. Uygulamadaki 'Mesaj okuma izni' düğmesinden aç."
        val list = Inbox.recent(count.coerceIn(1, 15), sender)
        if (list.isEmpty()) return "Yeni mesaj yok."
        val f = SimpleDateFormat("HH:mm", Locale.getDefault())
        return list.joinToString("\n") { "${it.sender} (${it.app}, ${f.format(Date(it.time))}): ${it.text}" }
    }

    private fun replyMessage(ctx: Context, sender: String, text: String): String {
        val item = Inbox.lastRepliable(sender)
            ?: return "'$sender' için yanıtlanabilir bildirim yok. send_whatsapp ile yeni mesaj gönderebilirsin."
        val action = item.reply ?: return "Yanıt verilemiyor."
        val ri = action.remoteInputs[0]
        val bundle = Bundle().apply { putCharSequence(ri.resultKey, text) }
        val intent = Intent()
        RemoteInput.addResultsToIntent(action.remoteInputs, intent, bundle)
        return try {
            action.actionIntent.send(ctx, 0, intent)
            "${item.sender} kişisine ${item.app} üzerinden yanıt gönderildi."
        } catch (e: Exception) {
            "Yanıt gönderilemedi (bildirim kapanmış olabilir). send_whatsapp dene."
        }
    }

    // ---------- alarm / telefon ayarları ----------
    private fun setAlarm(ctx: Context, hour: Int, minute: Int, label: String): String {
        launch(ctx, Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
        return "Alarm %02d:%02d için kuruldu.".format(hour, minute)
    }

    private fun setTimer(ctx: Context, seconds: Int): String {
        launch(ctx, Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
        return "$seconds saniyelik zamanlayıcı kuruldu."
    }

    private fun flashlight(ctx: Context, on: Boolean): String {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "Bu telefonda fener yok."
        cm.setTorchMode(id, on)
        return if (on) "Fener açıldı." else "Fener kapatıldı."
    }

    private fun setVolume(ctx: Context, pct: Int): String {
        val am = ctx.getSystemService(AudioManager::class.java)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (max * pct / 100).coerceIn(0, max), 0)
        return "Ses yüzde $pct yapıldı."
    }

    private fun setBrightness(ctx: Context, pct: Int): String {
        if (!Settings.System.canWrite(ctx)) {
            launch(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            return "Parlaklık için 'Sistem ayarlarını değiştir' izni gerekli. Açılan ekrandan Jarvis'e izin ver."
        }
        val cr = ctx.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (255 * pct / 100).coerceIn(0, 255))
        return "Parlaklık yüzde $pct yapıldı."
    }

    private fun openSettings(ctx: Context, which: String): String {
        val i = when (which.lowercase(Locale.ROOT)) {
            "wifi", "wi-fi" ->
                if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                else Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "airplane", "ucak", "uçak" -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            "location", "konum" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "battery", "pil" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
            else -> Intent(Settings.ACTION_SETTINGS)
        }
        launch(ctx, i)
        return "Ayar ekranı açıldı. Android uygulamaların bunu doğrudan açıp kapatmasına izin vermiyor."
    }

    private fun battery(ctx: Context): String {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return "Pil bilgisi alınamadı."
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        return "Pil yüzde ${level * 100 / scale}, ${if (charging) "şarjda" else "şarjda değil"}."
    }

    // ---------- medya / navigasyon ----------
    private fun mediaControl(ctx: Context, action: String): String {
        val code = when (action) {
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        val am = ctx.getSystemService(AudioManager::class.java)
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return "Tamam."
    }

    private fun playMusic(ctx: Context, query: String, app: String): String {
        val a = app.lowercase(Locale.ROOT)
        val pkg = when {
            a.contains("spotify") -> "com.spotify.music"
            a.contains("music") || a.contains("ytmusic") -> "com.google.android.apps.youtube.music"
            else -> null
        }
        if (pkg != null) {
            return try {
                launch(ctx, Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                    .setPackage(pkg)
                    .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                    .putExtra(SearchManager.QUERY, query))
                "$query açılıyor."
            } catch (_: Exception) { "Bu müzik uygulaması yüklü değil." }
        }
        return try {
            launch(ctx, Intent(Intent.ACTION_SEARCH)
                .setPackage("com.google.android.youtube")
                .putExtra(SearchManager.QUERY, query))
            "YouTube'da $query aranıyor."
        } catch (_: Exception) {
            launch(ctx, Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")))
            "Tarayıcıda $query aranıyor."
        }
    }

    private fun navigate(ctx: Context, dest: String, mode: String): String {
        val m = when (mode) { "walking" -> "w"; "transit" -> "r"; "bicycling" -> "b"; else -> "d" }
        return try {
            launch(ctx, Intent(Intent.ACTION_VIEW,
                Uri.parse("google.navigation:q=${Uri.encode(dest)}&mode=$m"))
                .setPackage("com.google.android.apps.maps"))
            "$dest için yol tarifi başlatıldı."
        } catch (_: Exception) {
            launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(dest)}")))
            "$dest haritada açıldı."
        }
    }

    // ---------- takvim ----------
    private fun addEvent(ctx: Context, title: String, start: String, durMin: Int, location: String): String {
        val begin = LocalDateTime.parse(start).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val end = begin + durMin * 60_000L

        if (has(ctx, Manifest.permission.WRITE_CALENDAR) && has(ctx, Manifest.permission.READ_CALENDAR)) {
            val calId = ctx.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID),
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}" +
                    " AND ${CalendarContract.Calendars.VISIBLE} = 1",
                null, null
            )?.use { if (it.moveToFirst()) it.getLong(0) else null }
            if (calId != null) {
                val v = ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, calId)
                    put(CalendarContract.Events.TITLE, title)
                    put(CalendarContract.Events.DTSTART, begin)
                    put(CalendarContract.Events.DTEND, end)
                    put(CalendarContract.Events.EVENT_TIMEZONE, ZoneId.systemDefault().id)
                    if (location.isNotBlank()) put(CalendarContract.Events.EVENT_LOCATION, location)
                }
                ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v)
                return "'$title' takvime eklendi."
            }
        }
        launch(ctx, Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
            .putExtra(CalendarContract.Events.EVENT_LOCATION, location))
        return "Takvim ekranı açıldı, Kaydet'e basman gerekiyor."
    }

    // ---------- hava durumu (Open-Meteo, ücretsiz) ----------
    private fun wmo(code: Int) = when (code) {
        0 -> "açık"
        1, 2 -> "parçalı bulutlu"
        3 -> "kapalı"
        45, 48 -> "sisli"
        in 51..57 -> "çiseleyen yağmurlu"
        in 61..67 -> "yağmurlu"
        in 71..77 -> "karlı"
        in 80..82 -> "sağanak yağışlı"
        85, 86 -> "kar sağanaklı"
        in 95..99 -> "gök gürültülü fırtınalı"
        else -> "değişken"
    }

    private fun weather(city: String): String {
        val c = city.ifBlank { MemoryStore.all()["şehir"] ?: MemoryStore.all()["sehir"] ?: "" }
        if (c.isBlank()) return "Hangi şehrin hava durumu?"
        val g = getJson("https://geocoding-api.open-meteo.com/v1/search?name=${Uri.encode(c)}&count=1&language=tr")
        val r = g.optJSONArray("results")?.optJSONObject(0) ?: return "'$c' bulunamadı."
        val w = getJson(
            "https://api.open-meteo.com/v1/forecast?latitude=${r.getDouble("latitude")}" +
                "&longitude=${r.getDouble("longitude")}" +
                "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m" +
                "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                "&timezone=auto&forecast_days=2"
        )
        val cur = w.getJSONObject("current")
        val d = w.getJSONObject("daily")
        return "${r.optString("name")}: şu an ${cur.getDouble("temperature_2m").toInt()} derece " +
            "(hissedilen ${cur.getDouble("apparent_temperature").toInt()}), ${wmo(cur.getInt("weather_code"))}. " +
            "Bugün ${d.getJSONArray("temperature_2m_min").getDouble(0).toInt()}-" +
            "${d.getJSONArray("temperature_2m_max").getDouble(0).toInt()} derece, " +
            "yağış ihtimali yüzde ${d.getJSONArray("precipitation_probability_max").optInt(0)}. " +
            "Yarın ${d.getJSONArray("temperature_2m_min").getDouble(1).toInt()}-" +
            "${d.getJSONArray("temperature_2m_max").getDouble(1).toInt()} derece."
    }
}
