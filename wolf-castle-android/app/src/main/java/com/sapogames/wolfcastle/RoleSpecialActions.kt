package com.sapogames.wolfcastle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun RoleSpecialActions(
    sessionId: String,
    role: String?,
    phase: String,
    roundNo: Int,
    players: List<SessionPlayerRow>,
    profiles: Map<String, SocialPlayer>,
    onResult: (String) -> Unit
) {
    if (phase != "night" || role == null || role !in setOf("witch", "white_wolf", "arsonist", "cupid", "little_girl", "medium")) return

    val repository = remember { WolfCastleSocialRepository() }
    val scope = rememberCoroutineScope()
    val me = remember { runCatching { repository.currentUserId() }.getOrDefault("") }
    var busy by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf<String?>(null) }
    var second by remember { mutableStateOf<String?>(null) }
    var mediumQuestion by remember(sessionId) { mutableStateOf("team") }

    fun runAction(block: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                onResult(block())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onResult(error.message?.take(180) ?: "تعذر تنفيذ القدرة.")
            } finally {
                busy = false
            }
        }
    }

    // Cupid may select themself as one of the two lovers; other role targets
    // continue to exclude the acting player.
    val aliveTargets = players.filter { it.alive && (it.userId != me || role == "cupid") }
    val deadTargets = players.filter { !it.alive }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color(0xFF263640),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("قدرتك الخاصة", color = Color(0xFFE7D6B8))
            Spacer(Modifier.height(6.dp))
            when (role) {
                "witch" -> {
                    Text("يمكنك استخدام كل جرعة مرة واحدة طوال المباراة.", color = Color(0xFFD5E0E4))
                    Button(enabled = !busy, onClick = {
                        runAction {
                            repository.useWitchPotion(sessionId, "sleep")
                            "تم استخدام إكسير التنويم لهذه الليلة."
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("استخدام إكسير التنويم") }
                    Text("جرعة السم — اختر لاعباً حياً:", color = Color(0xFFD5E0E4))
                    aliveTargets.forEach { player ->
                        TextButton(enabled = !busy, onClick = {
                            runAction {
                                repository.useWitchPotion(sessionId, "poison", player.userId)
                                "تم إرسال جرعة السم إلى ${profiles[player.userId]?.displayName ?: "اللاعب"}."
                            }
                        }) { Text("سمّم ${profiles[player.userId]?.displayName ?: "لاعباً"}") }
                    }
                }
                "white_wolf" -> {
                    Text("اختر هدف هجوم القطيع. يتحقق الخادم من صحة الهدف وقواعد الهجوم.", color = Color(0xFFD5E0E4))
                    aliveTargets.forEach { player ->
                        TextButton(enabled = !busy, onClick = {
                            runAction {
                                repository.useWhiteWolfAction(sessionId, "pack", player.userId)
                                "تم تسجيل اختيار هجوم القطيع على ${profiles[player.userId]?.displayName ?: "اللاعب"}."
                            }
                        }) { Text("هجوم القطيع: ${profiles[player.userId]?.displayName ?: "لاعب"}") }
                    }
                    if (roundNo % 2 == 0) {
                        Text("القتل المنفصل متاح في الليالي الزوجية؛ اختر مستذئباً عادياً.", color = Color(0xFFFFD38A))
                        aliveTargets.forEach { player ->
                            TextButton(enabled = !busy, onClick = {
                                runAction {
                                    repository.useWhiteWolfAction(sessionId, "hunt", player.userId)
                                    "تم تسجيل محاولة القتل المنفصل على ${profiles[player.userId]?.displayName ?: "اللاعب"}."
                                }
                            }) { Text("القتل المنفصل: ${profiles[player.userId]?.displayName ?: "لاعب"}") }
                        }
                    }
                }
                "arsonist" -> {
                    Text("ضع الوقود على لاعب أو أشعل جميع الأهداف التي جهزتها سابقاً.", color = Color(0xFFD5E0E4))
                    aliveTargets.forEach { player ->
                        TextButton(enabled = !busy, onClick = {
                            runAction {
                                repository.useArsonistAction(sessionId, "fuel", player.userId)
                                "تم وضع الوقود على ${profiles[player.userId]?.displayName ?: "اللاعب"}."
                            }
                        }) { Text("ضع الوقود على ${profiles[player.userId]?.displayName ?: "لاعب"}") }
                    }
                    OutlinedButton(enabled = !busy, onClick = {
                        runAction {
                            repository.useArsonistAction(sessionId, "ignite")
                            "تم تنفيذ الإشعال."
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("إشعال الأهداف المجهزة") }
                }
                "cupid" -> {
                    Text("اختر لاعبين مختلفين لربطهما. هذه القدرة متاحة في الليلة الأولى فقط.", color = Color(0xFFD5E0E4))
                    aliveTargets.forEach { player ->
                        val label = profiles[player.userId]?.displayName ?: "لاعب"
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(label, color = Color.White)
                            TextButton(enabled = !busy, onClick = {
                                if (first == null || (first != null && second != null)) {
                                    first = player.userId
                                    second = null
                                } else if (first != player.userId) {
                                    second = player.userId
                                }
                            }) {
                                Text(when (player.userId) {
                                    first -> "الأول ✓"
                                    second -> "الثاني ✓"
                                    else -> "اختيار"
                                })
                            }
                        }
                    }
                    Button(enabled = !busy && first != null && second != null && roundNo == 1, onClick = {
                        runAction {
                            repository.linkCupidPlayers(sessionId, first!!, second!!)
                            "تم ربط اللاعبين المختارين."
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("تأكيد ربط اللاعبين") }
                }
                "little_girl" -> {
                    Text("تستطيع محاولة التجسس ثلاث مرات كحد أقصى، ومحاولة واحدة في الليلة.", color = Color(0xFFD5E0E4))
                    Button(enabled = !busy, onClick = {
                        runAction {
                            val result = repository.useLittleGirlSpy(sessionId)
                            val detected = result["detected"]?.toString()?.toBooleanStrictOrNull()
                            if (detected == true) "تم كشف تجسسك هذه الليلة." else {
                                val wolfId = result["wolf_id"]?.toString()?.trim('"')
                                val wolfName = wolfId?.let { profiles[it]?.displayName }
                                if (wolfName != null) "نجح التجسس. المستذئب الذي اكتشفته: $wolfName."
                                else "نجح التجسس، لكن لم تتوفر بيانات اسم اللاعب."
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("محاولة التجسس") }
                }
                "medium" -> {
                    Text("اختر نوع السؤال أولاً، ثم اختر لاعباً ميتاً.", color = Color(0xFFD5E0E4))
                    Column(Modifier.fillMaxWidth()) {
                        listOf(
                            "team" to "ما فريقه؟",
                            "is_wolf" to "هل كان مستذئباً؟",
                            "role" to "ما دوره؟"
                        ).forEach { (key, label) ->
                            OutlinedButton(
                                enabled = !busy,
                                onClick = { mediumQuestion = key },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (mediumQuestion == key) "✓ $label" else label) }
                        }
                    }
                    if (deadTargets.isEmpty()) Text("لا يوجد لاعب ميت يمكن سؤاله بعد.", color = Color(0xFFFFD38A))
                    deadTargets.forEach { player ->
                        TextButton(enabled = !busy, onClick = {
                            runAction {
                                val result = repository.askMedium(sessionId, player.userId, mediumQuestion)
                                val answer = result["answer"]?.toString()?.trim('"') ?: "غير معروف"
                                val questionLabel = when (mediumQuestion) {
                                    "team" -> "فريقه"
                                    "is_wolf" -> "هل كان مستذئباً"
                                    else -> "دوره"
                                }
                                "إجابة الروح عن $questionLabel: $answer."
                            }
                        }) {
                            Text("اسأل ${profiles[player.userId]?.displayName ?: "اللاعب"}")
                        }
                    }
                }
            }
            if (busy) Text("جارٍ تنفيذ القدرة...", color = Color(0xFFFFD38A))
        }
    }
}
