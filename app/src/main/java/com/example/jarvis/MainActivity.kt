package com.example.jarvis

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        if (res[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == 0
        ) startJarvis(pendingLive)
        else Toast.makeText(this, "Mikrofon izni gerekli", Toast.LENGTH_LONG).show()
    }

    private var pendingLive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Speaker.init(this)
        setContent { JarvisScreen(onToggle = { toggle(false) }, onLive = { toggle(true) }) }
    }

    private fun toggle(live: Boolean) {
        if (live && JarvisState.serviceOn.value) {
            // Servis zaten açık: canlı modu aç/kapat
            ContextCompat.startForegroundService(
                this, Intent(this, WakeService::class.java).setAction(WakeService.ACTION_LIVE)
            )
            return
        }
        if (!live && JarvisState.serviceOn.value) {
            stopService(Intent(this, WakeService::class.java))
            return
        }
        pendingLive = live
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR
        )
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        permLauncher.launch(perms.toTypedArray())
    }

    private fun startJarvis(live: Boolean) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                "'Diğer uygulamaların üzerinde göster' iznini aç, sonra tekrar bas.",
                Toast.LENGTH_LONG
            ).show()
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            return
        }
        val i = Intent(this, WakeService::class.java)
        if (live) i.action = WakeService.ACTION_LIVE
        ContextCompat.startForegroundService(this, i)
    }
}

@Composable
fun JarvisScreen(onToggle: () -> Unit, onLive: () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme()) {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val status by JarvisState.status.collectAsState()
        val level by JarvisState.level.collectAsState()
        val msgs by JarvisState.messages.collectAsState()
        val on by JarvisState.serviceOn.collectAsState()
        val live by JarvisState.live.collectAsState()
        var input by remember { mutableStateOf("") }
        val listState = rememberLazyListState()
        var showPc by remember { mutableStateOf(false) }
        var pcCode by remember { mutableStateOf(PcLink.code(ctx)) }

        if (showPc) {
            AlertDialog(
                onDismissRequest = { showPc = false },
                title = { Text("PC bağlantısı") },
                text = {
                    Column {
                        Text(
                            "PC'deki Jarvis > Ayarlar > 'Telefon kodu'nu yapıştır (örn. 192.168.1.5:8765/AB12CD34). İkisi aynı Wi-Fi'de olmalı.",
                            fontSize = 13.sp
                        )
                        OutlinedTextField(value = pcCode, onValueChange = { pcCode = it }, singleLine = true)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (PcLink.save(ctx, pcCode)) {
                            Toast.makeText(ctx, "PC kaydedildi", Toast.LENGTH_SHORT).show()
                            showPc = false
                        } else {
                            Toast.makeText(ctx, "Kod geçersiz", Toast.LENGTH_LONG).show()
                        }
                    }) { Text("Kaydet") }
                },
                dismissButton = { TextButton(onClick = { showPc = false }) { Text("İptal") } }
            )
        }

        LaunchedEffect(msgs.size) {
            if (msgs.isNotEmpty()) listState.animateScrollToItem(msgs.size - 1)
        }

        fun send(bmp: Bitmap?) {
            val q = input.ifBlank { if (bmp != null) "Bu görüntüde ne var? Kısaca açıkla." else "" }
            if (q.isBlank()) return
            input = ""
            scope.launch { JarvisController.ask(ctx, q, bmp) }
        }

        val camera = rememberLauncherForActivityResult(
            ActivityResultContracts.TakePicturePreview()
        ) { bmp -> if (bmp != null) send(bmp) }

        val gallery = rememberLauncherForActivityResult(
            ActivityResultContracts.GetContent()
        ) { uri ->
            if (uri != null) {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                val bmp = ctx.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
                if (bmp != null) send(bmp)
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF05080D))
                .statusBarsPadding()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "J.A.R.V.I.S", color = Color(0xFF00E5FF),
                fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp
            )
            JarvisRing(status, level, Modifier.fillMaxWidth().height(240.dp))
            Text(
                when (status) {
                    Status.IDLE -> "Beklemede"
                    Status.LISTENING -> if (live) "Canlı konuşma açık, konuş" else "Dinliyorum... \"Hey Jarvis\""
                    Status.THINKING -> "Düşünüyorum..."
                    Status.SPEAKING -> "Konuşuyorum..."
                },
                color = Color(0xFF9FB3C8), fontSize = 14.sp
            )

            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(msgs) { m ->
                    Box(
                        Modifier.fillMaxWidth(),
                        contentAlignment = if (m.fromUser) Alignment.CenterEnd else Alignment.CenterStart
                    ) {
                        Text(
                            m.text,
                            color = Color.White,
                            modifier = Modifier
                                .background(
                                    if (m.fromUser) Color(0xFF12343F) else Color(0xFF151C26),
                                    RoundedCornerShape(12.dp)
                                )
                                .padding(10.dp)
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { camera.launch(null) }) { Text("📷", fontSize = 22.sp) }
                TextButton(onClick = { gallery.launch("image/*") }) { Text("🖼", fontSize = 22.sp) }
                OutlinedTextField(
                    value = input, onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Jarvis'e yaz...") },
                    singleLine = true
                )
                TextButton(onClick = { send(null) }) { Text("Gönder") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }) { Text("WhatsApp izni", color = Color(0xFF9FB3C8), fontSize = 12.sp) }
                TextButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }) { Text("Mesaj okuma izni", color = Color(0xFF9FB3C8), fontSize = 12.sp) }
                TextButton(onClick = { showPc = true }) {
                    Text("PC bağlantısı", color = Color(0xFF00E5FF), fontSize = 12.sp)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onToggle,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (on) Color(0xFFB71C1C) else Color(0xFF006978)
                    )
                ) { Text(if (on) "Durdur" else "Hey Jarvis") }
                Button(
                    onClick = onLive,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (live) Color(0xFFB71C1C) else Color(0xFF4A148C)
                    )
                ) { Text(if (live) "Canlıyı kapat" else "🎙 Canlı") }
            }
        }
    }
}
