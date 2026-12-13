package com.sapogames.wolfcastle

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.realtime.broadcastFlow
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private val GameReactionChoices = listOf("👍", "❤️", "😂", "😮", "🔥", "🐺", "🌙", "👏")

/**
 * Ephemeral, private in-game reactions. Realtime authorization is restricted in
 * Postgres to authenticated users who belong to this exact game session.
 */
@Composable
fun GameReactionPanel(
    sessionId: String,
    myUserId: String,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var sendReaction by remember(sessionId) { mutableStateOf<(String) -> Unit>({}) }
    var realtimeReady by remember(sessionId) { mutableStateOf(false) }
    var recentReactions by remember(sessionId) { mutableStateOf<List<String>>(emptyList()) }
    var connectionMessage by remember(sessionId) { mutableStateOf("جارٍ الاتصال بالتفاعلات...") }

    LaunchedEffect(sessionId, myUserId) {
        val client = WolfCastleBackend.client
        val channel = client.realtime.channel("wolf-game:$sessionId") {
            isPrivate = true
            broadcast {
                acknowledgeBroadcasts = true
            }
        }
        val incoming = channel.broadcastFlow<JsonObject>(event = "reaction")

        try {
            client.realtime.connect()
            channel.subscribe(blockUntilSubscribed = true)
            connectionMessage = "التفاعلات المباشرة متصلة"
            realtimeReady = true
            sendReaction = { emoji ->
                scope.launch {
                    runCatching {
                        channel.broadcast(
                            event = "reaction",
                            message = buildJsonObject {
                                put("emoji", emoji)
                                put("sender_id", myUserId)
                            }
                        )
                    }.onSuccess {
                        recentReactions = (listOf(emoji) + recentReactions).take(10)
                    }.onFailure {
                        connectionMessage = "تعذر إرسال التفاعل. تحقق من الاتصال."
                    }
                }
            }

            incoming.collect { payload ->
                val emoji = payload["emoji"]?.jsonPrimitive?.contentOrNull
                if (emoji != null && emoji in GameReactionChoices) {
                    recentReactions = (listOf(emoji) + recentReactions).take(10)
                }
            }
        } catch (error: Exception) {
            connectionMessage = "التفاعلات غير متاحة حالياً: " +
                (error.message?.take(90) ?: "تعذر الاتصال")
        } finally {
            sendReaction = {}
            realtimeReady = false
            runCatching { client.realtime.removeChannel(channel) }
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF172630),
        border = BorderStroke(1.dp, Color(0xFF5A5145))
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("تفاعلات ساحة النقاش", color = Color(0xFFE7D6B8), fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GameReactionChoices.forEach { emoji ->
                    OutlinedButton(
                        onClick = { sendReaction(emoji) },
                        enabled = realtimeReady,
                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(emoji, fontSize = 19.sp)
                    }
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(
                if (recentReactions.isEmpty()) connectionMessage
                else "آخر التفاعلات: " + recentReactions.joinToString("  "),
                color = Color(0xFFB0C0C7),
                fontSize = 10.sp
            )
        }
    }
}
