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
import io.livekit.android.ConnectOptions
import io.livekit.android.room.Room
import io.livekit.android.events.RoomEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import io.livekit.android.events.collect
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
    isAlive: Boolean,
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
    var lastSyncedAlive by remember(sessionId) { mutableStateOf(isAlive) }

    val playerCanSpeakInPhase = phase == "finished" || (phase == "day" && isAlive)

    // Event collectors outlive phase recompositions; always consult the latest game state.
    val latestPhase by rememberUpdatedState(phase)
    val latestIsAlive by rememberUpdatedState(isAlive)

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
                    room.connect(token.url, token.token, options = ConnectOptions(autoSubscribe = true))
                    room.setSpeakerMute(false)
                    // The join token is listener-only. Ask the authenticated server to
                    // grant the current DB-derived permission after this participant exists.
                    val syncResult = WolfCastleBackend.client.functions.invoke(
                        function = "livekit-token",
                        body = buildJsonObject {
                            put("action", "sync")
                            put("session_id", sessionId)
                        }
                    ).body<GameVoiceSyncResponse>()
                    if (!syncResult.ok) error("تعذر تحديث صلاحيات الصوت على الخادم.")

                    liveRoom = room
                    connected = true
                    serverAllowsPublish = syncResult.can_publish
                    lastSyncedPhase = phase
                    lastSyncedAlive = isAlive
                    microphoneEnabled = false
                    message = if (syncResult.can_publish) {
                        "اتصلت بمناقشة المباراة. الميكروفون مغلق حتى تفتحه."
                    } else {
                        "اتصلت للاستماع فقط. الميكروفون غير متاح في هذه المرحلة أو لهذا اللاعب."
                    }
                } catch (connectError: Exception) {
                    runCatching { room.disconnect() }
                    throw connectError
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                message = e.message?.take(150) ?: "تعذر الاتصال بصوت المباراة."
            } finally {
                loading = false
            }
        }
    }

    // Joining as a listener does not require microphone permission.
    // Ask for permission only when the player explicitly enables their mic.
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scope.launch {
                try {
                    if (!playerCanSpeakInPhase || !serverAllowsPublish) {
                        message = "الميكروفون غير متاح لك في مرحلة المباراة الحالية."
                        return@launch
                    }
                    liveRoom?.localParticipant?.setMicrophoneEnabled(true)
                    microphoneEnabled = true
                    message = "الميكروفون يعمل."
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    message = error.message?.take(120) ?: "تعذر تشغيل الميكروفون."
                }
            }
        } else {
            message = "يمكنك الاستماع دون تفعيل الميكروفون."
        }
    }

    LaunchedEffect(sessionId, phase, connected, isAlive) {
        if (connected && (lastSyncedPhase != phase || lastSyncedAlive != isAlive)) {
            // Fail closed immediately on phases where speaking is forbidden.
            // Do not leave a previously-open microphone active while the server sync runs.
            if (!playerCanSpeakInPhase) {
                serverAllowsPublish = false
                if (microphoneEnabled) {
                    try {
                        liveRoom?.localParticipant?.setMicrophoneEnabled(false)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // The server-side sync below also revokes publish permission.
                    }
                    microphoneEnabled = false
                }
            }
            try {
                val syncResult = WolfCastleBackend.client.functions.invoke(
                    function = "livekit-token",
                    body = buildJsonObject {
                        put("action", "sync")
                        put("session_id", sessionId)
                    }
                ).body<GameVoiceSyncResponse>()
                if (!syncResult.ok) error("تعذر تحديث صلاحيات الصوت على الخادم.")
                serverAllowsPublish = syncResult.can_publish
                lastSyncedPhase = phase
                lastSyncedAlive = isAlive
                message = if (playerCanSpeakInPhase) {
                    "تم تحديث صلاحيات الصوت حسب مرحلة المباراة."
                } else {
                    "تم إيقاف التحدث لهذه المرحلة. يمكنك الاستماع فقط."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                // If permissions cannot be synchronized, disconnect rather than
                // risk retaining a stale publish grant from the previous phase.
                try {
                    liveRoom?.disconnect()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Local state is still cleared below.
                }
                liveRoom = null
                connected = false
                microphoneEnabled = false
                serverAllowsPublish = false
                message = "تعذرت مزامنة صلاحيات الصوت، لذلك فُصل الاتصال احتياطياً. " +
                    (e.message?.take(80) ?: "خطأ بالخادم")
            }
        }
    }

    // LiveKit can restore the transport after a network interruption while the
    // game phase or the player's alive state may have changed. Mute immediately
    // during reconnect, then ask the server to re-apply the current DB permissions.
    LaunchedEffect(liveRoom) {
        val room = liveRoom ?: return@LaunchedEffect
        room.events.collect { event ->
            when (event) {
                is RoomEvent.Reconnecting -> {
                    serverAllowsPublish = false
                    if (microphoneEnabled) {
                        try {
                            room.localParticipant.setMicrophoneEnabled(false)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // Server-side permission sync remains authoritative.
                        }
                        microphoneEnabled = false
                    }
                    message = "انقطع الاتصال مؤقتاً؛ تم كتم الميكروفون أثناء إعادة الاتصال."
                }
                is RoomEvent.Reconnected -> {
                    try {
                        val syncResult = WolfCastleBackend.client.functions.invoke(
                            function = "livekit-token",
                            body = buildJsonObject {
                                put("action", "sync")
                                put("session_id", sessionId)
                            }
                        ).body<GameVoiceSyncResponse>()
                        if (!syncResult.ok) error("تعذر تحديث صلاحيات الصوت بعد إعادة الاتصال.")
                        val currentPhase = latestPhase
                        val currentIsAlive = latestIsAlive
                        val canSpeakNow = currentPhase == "finished" || (currentPhase == "day" && currentIsAlive)
                        serverAllowsPublish = syncResult.can_publish && canSpeakNow
                        lastSyncedPhase = currentPhase
                        lastSyncedAlive = currentIsAlive
                        microphoneEnabled = false
                        message = if (serverAllowsPublish) {
                            "عاد الاتصال. الميكروفون مكتوم؛ يمكنك تشغيله عند الحاجة."
                        } else {
                            "عاد الاتصال بوضع الاستماع فقط وفق صلاحيات المباراة."
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        runCatching { room.disconnect() }
                        liveRoom = null
                        connected = false
                        microphoneEnabled = false
                        serverAllowsPublish = false
                        message = "تعذرت مزامنة الصلاحيات بعد إعادة الاتصال؛ فُصل الصوت احتياطياً. " +
                            (error.message?.take(70) ?: "خطأ بالخادم")
                    }
                }
                else -> Unit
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
                    onClick = { connectVoice() },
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
                                if (next && (!playerCanSpeakInPhase || !serverAllowsPublish)) {
                                    message = "الميكروفون غير متاح لك في مرحلة المباراة الحالية."
                                    return@launch
                                }
                                if (next && ContextCompat.checkSelfPermission(
                                        context, Manifest.permission.RECORD_AUDIO
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    return@launch
                                }
                                try {
                                    liveRoom?.localParticipant?.setMicrophoneEnabled(next)
                                    microphoneEnabled = next
                                    message = if (next) "الميكروفون يعمل." else "الميكروفون مكتوم."
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (e: Exception) {
                                    message = e.message?.take(120) ?: "تعذر تغيير حالة الميكروفون."
                                }
                            }
                        },
                        enabled = microphoneEnabled || (playerCanSpeakInPhase && serverAllowsPublish),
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
                            try {
                                liveRoom?.disconnect()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // Clear the local connection state even if disconnect reports an error.
                            }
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
