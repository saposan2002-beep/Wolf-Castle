package com.sapogames.wolfcastle

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun PendingRoleActionsPanel(
    sessionId: String,
    phase: String,
    players: List<SessionPlayerRow>,
    profiles: Map<String, SocialPlayer>,
    onResult: (String) -> Unit
) {
    val repository = remember { WolfCastleSocialRepository() }
    val scope = rememberCoroutineScope()
    var actions by remember(sessionId) { mutableStateOf<List<PendingRoleAction>>(emptyList()) }
    var loadError by remember(sessionId) { mutableStateOf<String?>(null) }
    var busyActionId by remember(sessionId) { mutableStateOf<Long?>(null) }

    LaunchedEffect(sessionId, phase) {
        while (phase != "finished") {
            try {
                actions = repository.loadMyPendingActions(sessionId)
                loadError = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Keep the last known actions visible, but never hide a failed
                // pending-action request: the server may be waiting for this player.
                loadError = error.message?.take(160) ?: "تعذر تحميل الإجراء الخاص بك."
            }
            delay(2500)
        }
    }

    if (phase == "finished" || (actions.isEmpty() && loadError == null)) return

    val me = remember { runCatching { repository.currentUserId() }.getOrDefault("") }
    val aliveTargets = players.filter { it.alive && it.userId != me }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color(0xFF3A3030),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                if (loadError != null) "تعذر تحديث الإجراء الخاص" else "إجراء أخير مطلوب",
                color = Color(0xFFFFD38A)
            )
            if (loadError != null) {
                Text(
                    "لم نتمكن من جلب الإجراء من الخادم: $loadError",
                    color = Color(0xFFFFB3A8)
                )
                Text(
                    "ستتم إعادة المحاولة تلقائياً؛ لا تغادر المباراة إذا كان دورك يتطلب إجراءً أخيراً.",
                    color = Color(0xFFD5E0E4)
                )
            } else {
                Text(
                    "اختر هدف الإجراء حتى تتمكن المباراة من المتابعة.",
                    color = Color(0xFFD5E0E4)
                )
            }
            actions.forEach { action ->
                Spacer(Modifier.height(8.dp))
                Text(
                    when (action.kind) {
                        "shot" -> "طلقة الصياد الأخيرة"
                        "revenge" -> "ثأر المنتقم"
                        "tiebreak" -> "حسم تعادل التصويت — القائد"
                        else -> "إجراء خاص"
                    },
                    color = Color.White
                )
                val allowed = action.candidates?.toSet()
                val targets = if (action.kind == "tiebreak") {
                    // A leader must only see the exact tied candidates supplied by the server.
                    allowed?.let { candidates -> aliveTargets.filter { it.userId in candidates } } ?: emptyList()
                } else {
                    aliveTargets.filter { allowed == null || it.userId in allowed }
                }
                if (targets.isEmpty()) {
                    Text("لا يوجد هدف صالح حالياً؛ أعد المحاولة بعد تحديث اللاعبين.", color = Color(0xFFFFD38A))
                }
                targets.forEach { target ->
                    TextButton(
                        enabled = busyActionId == null,
                        onClick = {
                            busyActionId = action.actionId
                            scope.launch {
                                try {
                                    if (action.kind == "tiebreak") {
                                        repository.resolveLeaderTiebreak(sessionId, action.actionId, target.userId)
                                    } else {
                                        repository.resolvePendingAction(sessionId, action.actionId, target.userId)
                                    }
                                    onResult(
                                        if (action.kind == "tiebreak") {
                                            "حسمت التعادل باختيار ${profiles[target.userId]?.displayName ?: "اللاعب"}."
                                        } else {
                                            "تم تنفيذ الإجراء الأخير على ${profiles[target.userId]?.displayName ?: "اللاعب"}."
                                        }
                                    )
                                    actions = actions.filterNot { it.actionId == action.actionId }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    onResult(error.message?.take(180) ?: "تعذر تنفيذ الإجراء.")
                                } finally {
                                    busyActionId = null
                                }
                            }
                        }
                    ) {
                        Text("استهداف ${profiles[target.userId]?.displayName ?: "لاعب"}", color = Color(0xFFE7D6B8))
                    }
                }
            }
        }
    }
}
