package com.sapogames.wolfcastle

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import io.github.jan.supabase.functions.functions
import io.ktor.client.call.body
import io.livekit.android.LiveKit
import io.livekit.android.room.Room
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
private data class GameVoiceTokenResponse(
    val token: String,
    val url: String,
    val can_publish: Boolean = false
)

@Serializable
private data class GameVoiceSyncResponse(
    val ok: Boolean,
    val updated: Int = 0,
    val can_publish: Boolean = false
)

/**
 * In-game discussion voice. This is intentionally separate from LobbyVoiceControls:
 * game sessions use session_id as the LiveKit room name and server-side phase permissions.
 *
 * phase must be the current game_sessions.phase value supplied by the game screen.
 * The Edge Function remains authoritative; the client-side phase check is only UI guidance.
 */
@Composable
fun GameDiscussionVoiceControls(
    sessionId: String,
    phase: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var liveRoom by remember(sessionId) { mutableStateOf<Room?>(null) }
    var connected by remember(sessionId) { mutableStateOf(false) }
    var microphoneEnabled by remember(sessionId) { mutableStateOf(false) }
    var loading by remember(sessionId) { mutableStateOf(false) }
    var message by remember(sessionId) { mutableStateOf("") }
    var serverAllowsPublish by remember(sessionId) { mutableStateOf(false) }
    var lastSyncedPhase by remember(sessionId) { mutableStateOf(phase) }

    val phaseAllowsDiscussion = phase == "day" || phase == "finished"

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
                        put("session_id", sessionId)
                    }
                )
                val token = response.body<GameVoiceTokenResponse>()
                val room = LiveKit.create(context.applicationContext)
                try {
                    room.connect(token.url, token.token)
                    liveRoom = room
                    connected = true
                    serverAllowsPublish = token.can_publish
                    microphoneEnabled = false
                    message = if (token.can_publish) {
                        "اتصلت بمناقشة المباراة. الميكروفون مغلق حتى تفتحه."
                    } else {
                        "اتصلت للاستماع فقط. الميكروفون غير متاح في هذه المرحلة أو لهذا اللاعب."
                    }
                } catch (connectError: Exception) {
                    runCatching { room.disconnect() }
                    throw connectError
                }
            } catch (e: Exception) {
                message = e.message?.take(150) ?: "تعذر الاتصال بصوت المباراة."
            } finally {
                loading = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) connectVoice()
        else message = "يجب السماح باستخدام الميكروفون لتشغيل صوت المناقشة."
    }

    fun requestOrConnect() {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) connectVoice()
        else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    LaunchedEffect(sessionId, phase, connected) {
        if (connected && lastSyncedPhase != phase) {
            try {
                val syncResult = WolfCastleBackend.client.functions.invoke(
                    function = "livekit-token",
                    body = buildJsonObject {
                        put("action", "sync")
                        put("session_id", sessionId)
                    }
                ).body<GameVoiceSyncResponse>()
                serverAllowsPublish = syncResult.can_publish
                lastSyncedPhase = phase
                if (!phaseAllowsDiscussion && microphoneEnabled) {
                    liveRoom?.localParticipant?.setMicrophoneEnabled(false)
                    microphoneEnabled = false
                }
                message = if (phaseAllowsDiscussion) {
                    "تم تحديث صلاحيات الصوت حسب مرحلة المباراة."
                } else {
                    "تم إيقاف التحدث لهذه المرحلة. يمكنك الاستماع فقط."
                }
            } catch (e: Exception) {
                message = "تعذر مزامنة صلاحيات الصوت: " + (e.message?.take(100) ?: "خطأ بالخادم")
            }
        }
    }

    val latestRoom by rememberUpdatedState(liveRoom)
    DisposableEffect(sessionId) {
        onDispose {
            val oldRoom = latestRoom
            if (oldRoom != null) scope.launch { runCatching { oldRoom.disconnect() } }
        }
    }

    Column(modifier.fillMaxWidth()) {
        Text("صوت مناقشة المباراة", color = Color(0xFFE7D6B8), fontSize = 14.sp)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!connected) {
                Button(
                    onClick = { requestOrConnect() },
                    enabled = !loading,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB98545))
                ) {
                    if (loading) CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.Call, contentDescription = null)
                    Spacer(Modifier.size(6.dp))
                    Text(if (loading) "جارٍ الاتصال" else "دخول صوت المباراة")
                }
            } else {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = CircleShape,
                    color = if (microphoneEnabled) Color(0xFF173C4B) else Color(0xFF38272A),
                    border = BorderStroke(
                        1.dp,
                        if (microphoneEnabled) Color(0xFF70CBEA) else Color(0xFFC27B70)
                    )
                ) {
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            scope.launch {
                                val next = !microphoneEnabled
                                if (next && (!phaseAllowsDiscussion || !serverAllowsPublish)) {
                                    message = "الميكروفون غير متاح لك في مرحلة المباراة الحالية."
                                    return@launch
                                }
                                try {
                                    liveRoom?.localParticipant?.setMicrophoneEnabled(next)
                                    microphoneEnabled = next
                                    message = if (next) "الميكروفون يعمل." else "الميكروفون مكتوم."
                                } catch (e: Exception) {
                                    microphoneEnabled = false
                                    message = e.message?.take(120) ?: "رفض الخادم تغيير صلاحية الميكروفون."
                                }
                            }
                        },
                        enabled = phaseAllowsDiscussion && serverAllowsPublish,
                    ) {
                        Icon(
                            if (microphoneEnabled) Icons.Outlined.Mic else Icons.Outlined.MicOff,
                            contentDescription = null,
                            tint = if (microphoneEnabled) Color(0xFF70CBEA) else Color(0xFFE0B8AD)
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(if (microphoneEnabled) "كتم الميكروفون" else "تشغيل الميكروفون")
                    }
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            runCatching { liveRoom?.disconnect() }
                            liveRoom = null
                            connected = false
                            microphoneEnabled = false
                            serverAllowsPublish = false
                            message = "تم قطع صوت المباراة."
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.CallEnd, contentDescription = null)
                    Spacer(Modifier.size(5.dp))
                    Text("خروج")
                }
            }
        }
        if (message.isNotBlank()) {
            Spacer(Modifier.height(7.dp))
            Text(
                message,
                color = if (connected) Color(0xFFB7D4C1) else Color(0xFF9EADB5),
                fontSize = 10.sp
            )
        }
    }
}
