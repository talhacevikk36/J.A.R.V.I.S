# Jarvis (Gemini + Android)

## Derleme
1. https://aistudio.google.com/apikey adresinden Gemini API anahtarı al.
2. GitHub repo > Settings > Secrets and variables > Actions: `GEMINI_API_KEY` secret'ı ekle.
3. `main` dalına push et -> Actions > "Android Build" -> **jarvis-debug-apk** artifact'ını indir ve kur.
(İsteğe bağlı: `GEMINI_LIVE_MODEL` ile Live model adını değiştirebilirsin; varsayılan gemini-4-live.)

## Özellikler
- Hey Jarvis (sürekli dinleme) ve 🎙 Canlı mod (Gemini Live, araya girilebilir)
- Uygulama aç, ara, SMS, WhatsApp yaz, alarm, zamanlayıcı
- Gelen mesajları oku ve yanıtla (bildirim erişimi)
- Hafıza ("şehrim Ankara, hatırla")
- Fener, ses, parlaklık, pil, Wi-Fi/Bluetooth ayar ekranı
- Müzik (YouTube, YT Music, Spotify), medya kontrol, navigasyon
- Takvim, hava durumu (Open-Meteo, ücretsiz)

## Gerekli izinler (uygulama içinden)
- "WhatsApp izni": Erişilebilirlik > Jarvis (WhatsApp'a otomatik Gönder)
- "Mesaj okuma izni": Bildirim erişimi > Jarvis
- Android 13+ ve APK dışarıdan kurulduysa: Uygulama bilgisi > ⋮ > "Kısıtlanmış ayarlara izin ver"
- "Diğer uygulamaların üzerinde göster" (arka plandan uygulama açmak için)

## PC bağlantısı
- Windows'ta Jarvis PC'yi aç > Ayarlar > "Telefon kodu"nu kopyala.
- Uygulamada **PC bağlantısı** düğmesine bas, kodu yapıştır, Kaydet. İkisi aynı Wi-Fi'de olmalı.
- Sonra "bilgisayarımda müzik aç", "PC'nin pili kaç", "bilgisayara bak, ekranda ne var" de.
- PC'nin IP'si değişirse telefon PC'yi yerel ağda otomatik bulur.
