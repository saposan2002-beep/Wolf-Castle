package com.sapogames.wolfcastle

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import io.github.jan.supabase.functions.functions
import io.ktor.client.call.body
import io.livekit.android.LiveKit
import io.livekit.android.ConnectOptions
import io.livekit.android.room.Room
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
private data class LiveKitTokenResponse(
    val token: String,
    val url: String
)

@Composable
fun LobbyVoiceControls(roomId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var liveRoom by remember(roomId) { mutableStateOf<Room?>(null) }
    var connected by remember(roomId) { mutableStateOf(false) }
    var microphoneEnabled by remember(roomId) { mutableStateOf(false) }
    var loading by remember(roomId) { mutableStateOf(false) }
    var message by remember(roomId) { mutableStateOf("") }

    fun connectVoice() {
        if (loading || connected) return
        scope.launch {
            loading = true
            message = ""
            try {
                val response = WolfCastleBackend.client.functions.invoke(
                    function = "livekit-token",
                    body = buildJsonObject {
                        put("action", "token")
                        put("room_id", roomId)
                    }
                )
                val token = response.body<LiveKitTokenResponse>()
                val room = LiveKit.create(context.applicationContext)
                try {
                    room.connect(token.url, token.token, options = ConnectOptions(autoSubscribe = true))
                    room.setSpeakerMute(false)
                    val micStarted = room.localParticipant.setMicrophoneEnabled(true)
                    liveRoom = room
                    connected = true
                    microphoneEnabled = micStarted
                    message = if (micStarted) {
                        "الصوت متصل — يمكنك التحدث والاستماع إلى أعضاء الغرفة."
                    } else {
                        "اتصلت بالغرفة ويمكنك الاستماع، لكن تعذّر تشغيل الميكروفون. تحقق من إذن الميكروفون." 
                    }
                } catch (connectError: Exception) {
                    runCatching { room.disconnect() }
                    throw connectError
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                message = e.message?.take(150) ?: "تعذر الاتصال بالصوت. تحقق من اتصالك بالخادم."
            } finally {
                loading = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) connectVoice()
        else message = "يجب السماح باستخدام الميكروفون لتشغيل الدردشة الصوتية."
    }

    fun requestOrConnect() {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) connectVoice()
        else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    // Keep lobby audio predictable across transport interruptions. LiveKit may
    // restore the room automatically; require an explicit mic re-enable afterward.
    LaunchedEffect(liveRoom) {
        val room = liveRoom ?: return@LaunchedEffect
        room.events.collect { event ->
            when (event) {
                is RoomEvent.Reconnecting -> {
                    try {
                        room.localParticipant.setMicrophoneEnabled(false)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // The transport is already reconnecting; keep the UI fail-closed.
                    }
                    microphoneEnabled = false
                    message = "انقطع الاتصال مؤقتاً؛ تم كتم الميكروفون أثناء إعادة الاتصال."
                }
                is RoomEvent.Reconnected -> {
                    microphoneEnabled = false
                    message = "عاد الاتصال بالغرفة. الميكروفون مكتوم؛ يمكنك تشغيله عند الحاجة."
                }
                is RoomEvent.Disconnected -> {
                    microphoneEnabled = false
                    connected = false
                    liveRoom = null
                    message = "انقطع الاتصال الصوتي بالغرفة. يمكنك إعادة الاتصال."
                }
                else -> Unit
            }
        }
    }

    val latestRoom by rememberUpdatedState(liveRoom)
    DisposableEffect(roomId) {
        onDispose {
            val oldRoom = latestRoom
            if (oldRoom != null) scope.launch { runCatching { oldRoom.disconnect() } }
        }
    }

    Text("الدردشة الصوتية", color = Color(0xFFE7D6B8), fontSize = 14.sp)
    Spacer(Modifier.height(7.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!connected) {
            Button(
                onClick = { requestOrConnect() },
                enabled = !loading,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB98545))
            ) {
                if (loading) CircularProgressIndicator(Modifier.width(17.dp).height(17.dp), strokeWidth = 2.dp)
                else Icon(Icons.Outlined.Call, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (loading) "جارٍ الاتصال" else "دخول الصوت")
            }
        } else {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        try {
                            val next = !microphoneEnabled
                            val changed = liveRoom?.localParticipant?.setMicrophoneEnabled(next) ?: false
                            if (!changed) error("تعذّر تغيير حالة الميكروفون.")
                            microphoneEnabled = next
                            message = if (next) "الميكروفون يعمل." else "الميكروفون مكتوم."
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            message = e.message?.take(120) ?: "تعذر تغيير حالة الميكروفون."
                        }
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    if (microphoneEnabled) Icons.Outlined.Mic else Icons.Outlined.MicOff,
                    contentDescription = null
                )
                Spacer(Modifier.width(6.dp))
                Text(if (microphoneEnabled) "كتم الميكروفون" else "تشغيل الميكروفون")
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        try {
                            liveRoom?.disconnect()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // Clear local state even if the remote disconnect fails.
                        }
                        liveRoom = null
                        connected = false
                        microphoneEnabled = false
                        message = "تم قطع الاتصال الصوتي."
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.CallEnd, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("خروج")
            }
        }
    }
    if (message.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(message, color = if (connected) Color(0xFFB7D4C1) else Color(0xFF9EADB5), fontSize = 10.sp)
    }
}
