package com.sapogames.wolfcastle

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun OfflineGameScreen(onBack: () -> Unit, playerName: String = "أنت") {
    var mode by remember { mutableStateOf<String?>(null) }
    when (mode) {
        "bots" -> OfflineBotsGameScreen(onBack = { mode = null }, playerName = playerName)
        "local" -> OfflinePassAndPlayScreen(onBack = { mode = null })
        else -> Column(
            Modifier.fillMaxSize().background(Color(0xFF131E26)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("اللعب دون إنترنت", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = onBack) { Text("رجوع", color = Color(0xFFE7D6B8)) }
            }
            Text("اختر طريقة اللعب المحلية:", color = Color(0xFFB0C0C7))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF172630)),
                border = BorderStroke(1.dp, Color(0xFF5A5145)),
                shape = RoundedCornerShape(16.dp),
                onClick = { mode = "local" }
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("عدة لاعبين على هاتف واحد", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("كل لاعب حقيقي يستلم الهاتف ليرى دوره سراً، ثم يخفيه ويمرر الهاتف.", color = Color(0xFFB0C0C7), fontSize = 13.sp)
                    Text("لا توجد Bots في هذا الوضع.", color = Color(0xFFE7D6B8), fontSize = 12.sp)
                }
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF172630)),
                border = BorderStroke(1.dp, Color(0xFF5A5145)),
                shape = RoundedCornerShape(16.dp),
                onClick = { mode = "bots" }
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("لاعب واحد ضد Bots", color = Color.White, fontWeight = FontWeight.Bold)
                    Text("تلعب وحدك ضد لاعبين آليين.", color = Color(0xFFB0C0C7), fontSize = 13.sp)
                }
            }
        }
    }
}

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sapogames.wolfcastle.offline.*

@Composable
internal fun OfflineBotsGameScreen(onBack: () -> Unit, playerName: String = "أنت") {
    val engine = remember { OfflineGameEngine() }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("wolf_castle_offline", Context.MODE_PRIVATE) }
    val json = remember { Json { ignoreUnknownKeys = true } }
    var restored by remember { mutableStateOf(false) }
    var game by remember { mutableStateOf<OfflineGameState?>(null) }
    LaunchedEffect(Unit) {
        val saved = prefs.getString("game_state", null)
        game = saved?.let { runCatching { json.decodeFromString<OfflineGameState>(it) }.getOrNull() }
        restored = true
    }
    LaunchedEffect(game, restored) {
        if (restored) {
            if (game == null) prefs.edit().remove("game_state").apply()
            else prefs.edit().putString("game_state", json.encodeToString(game)).apply()
        }
    }
    var botCount by remember { mutableIntStateOf(7) }
    var notice by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(Color(0xFF131E26)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("طور اللعب الفردي", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("OFFLINE · مباراة محلية ضد لاعبين آليين", color = Color(0xFFB0C0C7), fontSize = 11.sp)
            }
            TextButton(onClick = onBack) { Text("رجوع", color = Color(0xFFE7D6B8)) }
        }
        if (game == null) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF172630)), border = BorderStroke(1.dp, Color(0xFF5A5145))) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("إعداد المباراة", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("عدد اللاعبين الآليين: " + botCount, color = Color(0xFFE7D6B8))
                    Slider(value = botCount.toFloat(), onValueChange = { botCount = it.toInt().coerceIn(5, 11) }, valueRange = 5f..11f, steps = 5)
                    Text("إجمالي اللاعبين: " + (botCount + 1), color = Color(0xFFB0C0C7), fontSize = 12.sp)
                    Button(onClick = {
                        runCatching { game = engine.newGame(playerName.ifBlank { "أنت" }, (1..botCount).map { "لاعب آلي " + it }); notice = "" }
                            .onFailure { notice = it.message ?: "تعذر بدء المباراة" }
                    }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB98545))) {
                        Text("ابدأ المباراة", color = Color(0xFF171C1F), fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            val s = game!!
            val human = s.human
            LaunchedEffect(s.pendingHunterId) {
                val pending = s.pendingHunterId
                if (pending != null && pending != human?.id) {
                    val target = s.livingPlayers.filter { it.id != pending }.randomOrNull()
                    if (target != null) runCatching { game = engine.resolveHunterShot(s, target.id) }
                }
            }
            Text("اليوم " + s.day + " · " + phaseTitle(s.phase), color = Color(0xFFE7D6B8), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("دورك: " + (human?.role?.let { roleTitle(it) } ?: "غير معروف") + "    الأحياء: " + s.livingPlayers.size + "/" + s.players.size, color = Color.White)
            if (s.phase == OfflinePhase.FINISHED) {
                Text(when (s.winner) {
                    OfflineFaction.VILLAGE -> "انتصرت القرية!"
                    OfflineFaction.WOLVES -> "انتصرت الذئاب!"
                    OfflineFaction.NEUTRAL -> "انتصرت الجهة المحايدة!"
                    null -> "انتهت المباراة"
                }, color = Color(0xFFE7D6B8), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Button(onClick = { game = null; notice = "" }, modifier = Modifier.fillMaxWidth()) { Text("مباراة جديدة") }
            } else if (s.pendingHunterId == human?.id) {
                Text("أنت الصياد! اختر لاعباً ليأخذه معك.", color = Color(0xFFFFD38A))
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(s.livingPlayers.filter { it.id != s.pendingHunterId }, key = { it.id }) { p ->
                        PlayerActionRow(p.name, "إطلاق", true) {
                            runCatching { game = engine.resolveHunterShot(s, p.id); notice = "" }.onFailure { notice = it.message ?: "تعذر تنفيذ الطلقة" }
                        }
                    }
                }
            } else if (s.pendingHunterId == null) when (s.phase) {
                OfflinePhase.NIGHT -> {
                    Text("الليل: اختر هدفك إذا كان دورك يملك قدرة ليلية.", color = Color(0xFFB0C0C7), fontSize = 12.sp)
                    if (human?.isAlive == true && !s.humanNightActionUsed && human.role in listOf(OfflineRole.SEER, OfflineRole.DOCTOR, OfflineRole.BODYGUARD, OfflineRole.WEREWOLF)) {
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            items(s.livingPlayers.filter { it.id != human.id }, key = { it.id }) { p ->
                                val label = when (human.role) {
                                    OfflineRole.SEER -> "اكشف"
                                    OfflineRole.DOCTOR, OfflineRole.BODYGUARD -> "احمِ"
                                    else -> "استهدف"
                                }
                                PlayerActionRow(p.name, label, true) {
                                    runCatching { game = engine.submitHumanNightAction(s, p.id); notice = "تم تسجيل اختيارك." }
                                        .onFailure { notice = it.message ?: "تعذر تسجيل الإجراء" }
                                }
                            }
                        }
                    } else Text(if (s.humanNightActionUsed) "استخدمت قدرتك لهذه الليلة. يمكنك انتظار الصباح." else "لا تملك إجراءً ليلياً. يمكنك إنهاء الليل.", color = Color(0xFFB0C0C7))
                    Button(onClick = {
                        runCatching { game = engine.resolveNight(engine.runBotNightActions(s)); notice = "" }
                            .onFailure { notice = it.message ?: "تعذر إنهاء الليل" }
                    }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB98545))) {
                        Text("إنهاء الليل", color = Color(0xFF171C1F), fontWeight = FontWeight.Bold)
                    }
                }
                OfflinePhase.DAY -> {
                    Text("أحداث المباراة", color = Color.White, fontWeight = FontWeight.Bold)
                    LazyColumn(Modifier.weight(1f)) { items(s.log.takeLast(10).reversed()) { Text("• " + it, color = Color(0xFFB0C0C7), fontSize = 12.sp, modifier = Modifier.padding(vertical = 3.dp)) } }
                    Button(onClick = { game = engine.beginVoting(s); notice = "" }, modifier = Modifier.fillMaxWidth()) { Text("ابدأ التصويت") }
                }
                OfflinePhase.VOTE -> {
                    Text("صوّت لإخراج لاعب من المباراة.", color = Color(0xFFB0C0C7), fontSize = 12.sp)
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(s.livingPlayers.filter { it.id != human?.id }, key = { it.id }) { p ->
                            PlayerActionRow(p.name, if (s.votes[human?.id] == p.id) "تم التصويت" else "صوّت", human?.isAlive == true) {
                                runCatching { if (human != null) game = engine.submitVote(s, human.id, p.id); notice = "تم تسجيل صوتك." }
                                    .onFailure { notice = it.message ?: "تعذر تسجيل التصويت" }
                            }
                        }
                    }
                    Button(onClick = {
                        runCatching { game = engine.resolveVote(engine.runBotVotes(s)); notice = "" }
                            .onFailure { notice = it.message ?: "تعذر حسم التصويت" }
                    }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB98545))) {
                        Text("حسم التصويت", color = Color(0xFF171C1F), fontWeight = FontWeight.Bold)
                    }
                }
                OfflinePhase.FINISHED -> Unit
            }
            if (s.phase != OfflinePhase.FINISHED) {
                Text("اللاعبون", color = Color.White, fontWeight = FontWeight.Bold)
                Text(s.players.joinToString(" · ") { (if (it.isAlive) "● " else "○ ") + it.name + if (it.isHuman) " (أنت)" else "" }, color = Color(0xFFB0C0C7), fontSize = 10.sp)
            }
            Text("آخر الأحداث", color = Color(0xFFE7D6B8), fontWeight = FontWeight.Bold)
            Text(s.log.takeLast(3).joinToString("\n"), color = Color(0xFFB0C0C7), fontSize = 10.sp)
        }
        if (notice.isNotBlank()) Text(notice, color = Color(0xFFFFD38A), fontSize = 12.sp)
    }
}

@Composable
private fun PlayerActionRow(name: String, action: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(color = Color(0xFF21323D), shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, Color(0xFF5A5145))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = Color.White, modifier = Modifier.weight(1f), fontSize = 13.sp)
            TextButton(onClick = onClick, enabled = enabled) { Text(action, color = Color(0xFFE7D6B8)) }
        }
    }
}

private fun phaseTitle(p: OfflinePhase) = when (p) {
    OfflinePhase.NIGHT -> "الليل"
    OfflinePhase.DAY -> "النهار"
    OfflinePhase.VOTE -> "التصويت"
    OfflinePhase.FINISHED -> "انتهت المباراة"
}
private fun roleTitle(r: OfflineRole) = when (r) {
    OfflineRole.VILLAGER -> "قروي"
    OfflineRole.SEER -> "عرّاف"
    OfflineRole.DOCTOR -> "طبيب"
    OfflineRole.BODYGUARD -> "حارس شخصي"
    OfflineRole.HUNTER -> "صياد"
    OfflineRole.WEREWOLF -> "ذئب"
    OfflineRole.WHITE_WOLF -> "ذئب أبيض"
}
