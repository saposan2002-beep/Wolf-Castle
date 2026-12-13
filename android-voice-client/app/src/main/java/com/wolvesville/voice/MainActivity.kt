package com.wolvesville.voice

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneDisabled
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import io.livekit.android.LiveKit
import io.livekit.android.events.RoomEvent
import io.livekit.android.room.Room
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val Night = Color(0xFF080B18)
private val Panel = Color(0xFF12182B)
private val Purple = Color(0xFF8B5CF6)
private val Teal = Color(0xFF2DD4BF)
private val Muted = Color(0xFF9AA6C0)

class MainActivity : ComponentActivity() {
    private var activeRoom: Room? = null
    private var eventJob: kotlinx.coroutines.Job? = null
    private var phaseSyncJob: kotlinx.coroutines.Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VoiceScreen() }
    }

    override fun onDestroy() {
        eventJob?.cancel()
        phaseSyncJob?.cancel()
        activeRoom?.disconnect()
        activeRoom?.release()
        activeRoom = null
        super.onDestroy()
    }

    @Composable
    private fun VoiceScreen() {
        var email by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var roomId by remember { mutableStateOf("") }
        var mode by remember { mutableStateOf("lobby") }
        var status by remember { mutableStateOf("غير متصل") }
        var message by remember { mutableStateOf("أدخل بيانات الدخول ومعرّف الغرفة للبدء") }
        var connected by remember { mutableStateOf(false) }
        var micEnabled by remember { mutableStateOf(false) }
        var participantCount by remember { mutableIntStateOf(0) }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()

        fun connectNow() {
            if (busy || connected) return
            busy = true
            message = "جارٍ تسجيل الدخول وطلب تصريح الصوت…"
            scope.launch {
                try {
                    require(BuildConfig.SUPABASE_URL.startsWith("https://")) { "أكمل SUPABASE_URL في gradle.properties" }
                    require(BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()) { "أضف SUPABASE_PUBLISHABLE_KEY في gradle.properties" }
                    require(roomId.matches(Regex("(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$"))) { "معرّف الغرفة يجب أن يكون UUID صحيحاً" }
                    val accessToken = withContext(Dispatchers.IO) { signIn(email.trim(), password) }
                    val credentials = withContext(Dispatchers.IO) { fetchVoiceToken(accessToken, roomId.trim(), mode) }
                    val room = LiveKit.create(applicationContext)
                    activeRoom = room
                    eventJob?.cancel()
                    eventJob = lifecycleScope.launch {
                        room.events.collect { event ->
                            participantCount = room.remoteParticipants.size
                            when (event) {
                                is RoomEvent.Reconnecting -> status = "إعادة الاتصال…"
                                is RoomEvent.Reconnected -> status = "متصل"
                                is RoomEvent.Disconnected -> {
                                    connected = false
                                    micEnabled = false
                                    status = "انقطع الاتصال"
                                }
                                is RoomEvent.ParticipantConnected,
                                is RoomEvent.ParticipantDisconnected -> participantCount = room.remoteParticipants.size
                                else -> Unit
                            }
                        }
                    }
                    room.connect(credentials.url, credentials.token)
                    val micOk = if (credentials.canPublish) {
                        room.localParticipant.setMicrophoneEnabled(true)
                    } else {
                        room.localParticipant.setMicrophoneEnabled(false)
                        false
                    }
                    connected = true
                    micEnabled = micOk
                    participantCount = room.remoteParticipants.size
                    status = "متصل"
                    message = when {
                        !credentials.canPublish -> "تم الاتصال؛ الميكروفون مغلق حسب مرحلة المباراة"
                        micOk -> "تم الاتصال بالغرفة والميكروفون يعمل"
                        else -> "تم الاتصال؛ تعذّر تشغيل الميكروفون"
                    }
                    phaseSyncJob?.cancel()
                    if (mode == "match") {
                        phaseSyncJob = lifecycleScope.launch {
                            var lastPhase: String? = null
                            while (true) {
                                try {
                                    val phase = withContext(Dispatchers.IO) { fetchGamePhase(roomId.trim(), accessToken) }
                                    if (phase != lastPhase) {
                                        withContext(Dispatchers.IO) { syncVoicePermissions(accessToken, roomId.trim()) }
                                        lastPhase = phase
                                        message = "تم تحديث صلاحيات الصوت حسب مرحلة المباراة: $phase"
                                    }
                                } catch (e: Exception) {
                                    message = "تعذّر مزامنة صلاحيات الصوت: ${e.message ?: "خطأ اتصال"}"
                                }
                                kotlinx.coroutines.delay(2500)
                            }
                        }
                    }
                } catch (e: Exception) {
                    activeRoom?.disconnect()
                    activeRoom?.release()
                    activeRoom = null
                    connected = false
                    micEnabled = false
                    status = "تعذّر الاتصال"
                    message = e.message ?: "حدث خطأ غير معروف"
                } finally { busy = false }
            }
        }

        val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) connectNow() else message = "يجب السماح باستخدام الميكروفون لإجراء الدردشة الصوتية"
        }

        MaterialTheme(colorScheme = darkColorScheme(
            background = Night, surface = Panel, primary = Purple, secondary = Teal,
            onBackground = Color.White, onSurface = Color.White
        )) {
            Column(
                modifier = Modifier.fillMaxSize().background(Night).verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(22.dp))
                Text("WOLF CASTLE", color = Teal, fontSize = 13.sp, letterSpacing = 4.sp)
                Text("الدردشة الصوتية", color = Color.White, fontSize = 29.sp)
                Text("غرف صوتية مباشرة وآمنة", color = Muted, fontSize = 14.sp)
                Spacer(Modifier.height(24.dp))
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("حساب Supabase", color = Teal, fontSize = 15.sp)
                        OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("البريد الإلكتروني") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("كلمة المرور") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                        Divider(color = Color(0xFF29324A))
                        Text("نوع الاتصال", color = Teal, fontSize = 15.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = mode == "lobby", onClick = { mode = "lobby" })
                            Text("غرفة انتظار", color = Color.White)
                            Spacer(Modifier.width(18.dp))
                            RadioButton(selected = mode == "match", onClick = { mode = "match" })
                            Text("مباراة جارية", color = Color.White)
                        }
                        OutlinedTextField(value = roomId, onValueChange = { roomId = it }, label = { Text(if (mode == "lobby") "Room UUID من Supabase" else "Session UUID من Supabase") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text(if (mode == "lobby") "يسمح لأعضاء الغرفة بالتحدث أثناء الانتظار." else "تُحدّث صلاحيات الميكروفون تلقائياً حسب مرحلة المباراة كل 2.5 ثانية.", color = Muted, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(18.dp))
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("حالة الاتصال", color = Muted, fontSize = 13.sp)
                        Text(status, color = if (connected) Teal else Purple, fontSize = 23.sp)
                        Spacer(Modifier.height(8.dp))
                        Text("المشاركون الآخرون: $participantCount", color = Color.White, fontSize = 15.sp)
                        Spacer(Modifier.height(14.dp))
                        if (!connected) {
                            Button(onClick = {
                                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) connectNow()
                                else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                            }, enabled = !busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Purple)) {
                                Text(if (busy) "جارٍ الاتصال…" else "دخول الدردشة الصوتية")
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(onClick = {
                                    scope.launch {
                                        val next = !micEnabled
                                        val result = activeRoom?.localParticipant?.setMicrophoneEnabled(next) ?: false
                                        micEnabled = result && next
                                        message = if (micEnabled) "الميكروفون مفتوح" else "الميكروفون مكتوم"
                                    }
                                }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (micEnabled) Teal else Purple)) {
                                    Icon(if (micEnabled) Icons.Default.Mic else Icons.Default.MicOff, contentDescription = null)
                                    Spacer(Modifier.width(6.dp)); Text(if (micEnabled) "كتم" else "فتح الميكروفون")
                                }
                                Button(onClick = {
                                    eventJob?.cancel(); eventJob = null
                                    phaseSyncJob?.cancel(); phaseSyncJob = null
                                    activeRoom?.disconnect(); activeRoom?.release(); activeRoom = null
                                    connected = false; micEnabled = false; participantCount = 0; status = "غير متصل"; message = "غادرت الغرفة الصوتية"
                                }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9F3457))) {
                                    Icon(Icons.Default.PhoneDisabled, contentDescription = null)
                                    Spacer(Modifier.width(4.dp)); Text("مغادرة")
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(message, color = Muted, textAlign = TextAlign.Center, fontSize = 13.sp)
                Spacer(Modifier.height(20.dp))
                Text("لا يتم تخزين كلمة المرور أو رموز الجلسة في التطبيق حالياً.", color = Muted, fontSize = 11.sp, textAlign = TextAlign.Center)
            }
        }
    }

    private fun signIn(email: String, password: String): String {
        require(email.isNotBlank() && password.isNotBlank()) { "أدخل البريد الإلكتروني وكلمة المرور" }
        val url = URL(BuildConfig.SUPABASE_URL.trimEnd('/') + "/auth/v1/token?grant_type=password")
        val json = JSONObject().put("email", email).put("password", password)
        val response = request(url, "POST", mapOf("apikey" to BuildConfig.SUPABASE_PUBLISHABLE_KEY), json.toString())
        return JSONObject(response).getString("access_token")
    }

    private data class VoiceCredentials(
        val url: String,
        val token: String,
        val canPublish: Boolean
    )

    private fun fetchVoiceToken(accessToken: String, id: String, mode: String): VoiceCredentials {
        val url = URL(BuildConfig.SUPABASE_URL.trimEnd('/') + "/functions/v1/livekit-token")
        val body = if (mode == "lobby") JSONObject().put("action", "token").put("room_id", id)
                   else JSONObject().put("action", "token").put("session_id", id)
        val response = request(url, "POST", mapOf(
            "apikey" to BuildConfig.SUPABASE_PUBLISHABLE_KEY,
            "Authorization" to "Bearer $accessToken"
        ), body.toString())
        val data = JSONObject(response)
        return VoiceCredentials(
            url = data.getString("url"),
            token = data.getString("token"),
            canPublish = if (mode == "lobby") true else data.optBoolean("can_publish", false)
        )
    }

    private fun syncVoicePermissions(accessToken: String, sessionId: String) {
        val url = URL(BuildConfig.SUPABASE_URL.trimEnd('/') + "/functions/v1/livekit-token")
        val body = JSONObject().put("action", "sync").put("session_id", sessionId).toString()
        request(url, "POST", mapOf(
            "apikey" to BuildConfig.SUPABASE_PUBLISHABLE_KEY,
            "Authorization" to "Bearer $accessToken"
        ), body)
    }

    private fun fetchGamePhase(sessionId: String, accessToken: String): String {
        val base = BuildConfig.SUPABASE_URL.trimEnd('/')
        val url = URL("$base/rest/v1/game_sessions?id=eq.$sessionId&select=phase")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 12000
            setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("قراءة مرحلة المباراة فشلت: HTTP $code $text")
            val rows = org.json.JSONArray(text)
            require(rows.length() > 0) { "لم يتم العثور على المباراة أو لا تملك صلاحية قراءتها" }
            rows.getJSONObject(0).getString("phase")
        } finally { connection.disconnect() }
    }

    private fun request(url: URL, method: String, headers: Map<String, String>, body: String): String {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            headers.forEach { (key, value) -> setRequestProperty(key, value) }
        }
        return try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val error = runCatching { JSONObject(text).optString("error_description").ifBlank { JSONObject(text).optString("error").ifBlank { text } } }.getOrDefault(text)
                throw IllegalStateException("HTTP $code: $error")
            }
            text
        } finally { connection.disconnect() }
    }
}
