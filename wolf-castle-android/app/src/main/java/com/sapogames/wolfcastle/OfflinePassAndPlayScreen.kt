package com.sapogames.wolfcastle

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sapogames.wolfcastle.offline.LocalMatchPhase
import com.sapogames.wolfcastle.offline.LocalMatchState
import com.sapogames.wolfcastle.offline.LocalPassAndPlayMatchEngine
import com.sapogames.wolfcastle.offline.OfflineFaction
import com.sapogames.wolfcastle.offline.OfflineRole
import com.sapogames.wolfcastle.offline.PassAndPlayEngine
import com.sapogames.wolfcastle.offline.PassAndPlayState

private val OfflineBackground = Color(0xFF0A0B15)
private val OfflineCard = Color(0xFF161424)
private val OfflineText = Color(0xFFB8B2C4)
private val OfflineGold = Color(0xFFD5AD58)

@Composable
internal fun OfflinePassAndPlayScreen(onBack: () -> Unit, playerName: String = "أنت") {
    val setupEngine = remember { PassAndPlayEngine() }
    val matchEngine = remember { LocalPassAndPlayMatchEngine() }
    var namesText by remember(playerName) { mutableStateOf(listOf(playerName.trim().replace("\n", " ").ifBlank { "لاعب 1" }, "لاعب 2", "لاعب 3", "لاعب 4", "لاعب 5", "لاعب 6").joinToString("\n")) }
    var setup by remember { mutableStateOf<PassAndPlayState?>(null) }
    var match by remember { mutableStateOf<LocalMatchState?>(null) }
    var error by remember { mutableStateOf("") }
    var nightActionReady by remember { mutableStateOf(false) }
    var voteReady by remember { mutableStateOf(false) }
    var privateFeedback by remember { mutableStateOf<String?>(null) }
    var deathRevealToken by remember { mutableStateOf<String?>(null) }
    var previousPhase by remember { mutableStateOf<LocalMatchPhase?>(null) }
    var previousAliveIds by remember { mutableStateOf<Set<String>?>(null) }

    LaunchedEffect(match?.phase, match?.players?.map { "${it.id}:${it.isAlive}" }) {
        val current = match
        val currentPhase = current?.phase
        val currentAliveIds = current?.players?.filter { it.isAlive }?.map { it.id }?.toSet()
        val previousAlive = previousAliveIds
        if (previousPhase == LocalMatchPhase.NIGHT &&
            currentPhase in setOf(LocalMatchPhase.DAY, LocalMatchPhase.FINISHED) &&
            previousAlive != null
        ) {
            val newlyDead = previousAlive - currentAliveIds.orEmpty()
            if (newlyDead.isNotEmpty()) deathRevealToken = "${current?.day}:${newlyDead.sorted().joinToString(",")}"
        }
        previousPhase = currentPhase
        previousAliveIds = currentAliveIds
    }

    WolfCastleAudio(
        scene = when (match?.phase) {
            LocalMatchPhase.NIGHT -> WolfCastleAudioScene.NIGHT
            LocalMatchPhase.VOTE -> WolfCastleAudioScene.VOTE
            else -> WolfCastleAudioScene.STOP
        },
        revealToken = deathRevealToken
    )

    Column(
        Modifier.fillMaxSize().background(OfflineBackground).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("اللعب الجماعي المحلي", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = onBack) { Text("رجوع", color = OfflineGold) }
        }

        val distribution = setup
        val game = match
        when {
            distribution == null -> {
                Text("أدخل أسماء جميع المشاركين، كل اسم في سطر مستقل (من 6 إلى 16 لاعباً).", color = OfflineText, fontSize = 13.sp)
                OutlinedTextField(
                    value = namesText,
                    onValueChange = { namesText = it; error = "" },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    label = { Text("أسماء اللاعبين") },
                    minLines = 6,
                    maxLines = 16
                )
                Button(
                    onClick = {
                        runCatching {
                            setupEngine.newSession(namesText.lines().map { it.trim() }.filter { it.isNotEmpty() })
                        }.onSuccess { setup = it; error = "" }
                            .onFailure { error = it.message ?: "تعذر إعداد المباراة." }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("توزيع الأدوار السرية") }
            }

            !distribution.distributionComplete -> {
                val player = distribution.currentPlayer
                Text("توزيع الأدوار السرية", color = OfflineGold, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text("اللاعب ${distribution.currentPlayerIndex + 1} من ${distribution.players.size}", color = OfflineText)
                Text("مرّر الهاتف إلى ${player?.name}، وتأكد أن الآخرين لا ينظرون إلى الشاشة.", color = Color.White)
                Spacer(Modifier.weight(1f))
                if (!distribution.roleVisible) {
                    Text("الدور مخفي حالياً.", color = OfflineText)
                    Button(
                        onClick = {
                            runCatching { setup = setupEngine.revealCurrentRole(distribution) }
                                .onFailure { error = it.message ?: "تعذر إظهار الدور." }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("أنا ${player?.name} — أظهر دوري") }
                } else {
                    Text("دورك السري", color = OfflineText)
                    Text(roleName(distribution.visibleRole), color = Color(0xFFFFD38A), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text("احفظ دورك ولا تُرِه للاعبين الآخرين.", color = Color.White)
                    Button(
                        onClick = {
                            runCatching { setup = setupEngine.concealAndPass(distribution) }
                                .onFailure { error = it.message ?: "تعذر إخفاء الدور." }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (distribution.currentPlayerIndex == distribution.players.lastIndex) "إخفاء الدور وإنهاء التوزيع" else "إخفاء الدور وتمرير الهاتف")
                    }
                }
            }

            game == null -> {
                Text("اكتمل توزيع الأدوار", color = OfflineGold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("أصبح لكل لاعب دور سري. ستبدأ الآن جولات الليل والنهار والتصويت، مع تمرير الهاتف بين أصحاب الأدوار.", color = OfflineText)
                Button(
                    onClick = {
                        runCatching { match = matchEngine.start(distribution.players); error = "" }
                            .onFailure { error = it.message ?: "تعذر بدء المباراة." }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("ابدأ المباراة") }
                OutlinedButton(
                    onClick = { setup = null; error = "" },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("إعداد مباراة جديدة") }
            }

            else -> {
                Text("اليوم ${game.day} · ${phaseName(game.phase)}", color = OfflineGold, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("الأحياء: ${game.livingPlayers.size} من ${game.players.size}", color = Color.White)
                val revealedVictims = if (
                    game.phase in setOf(LocalMatchPhase.DAY, LocalMatchPhase.FINISHED) &&
                    deathRevealToken?.startsWith("${game.day}:") == true
                ) {
                    deathRevealToken!!.substringAfter(':').split(',').mapNotNull { id ->
                        game.players.firstOrNull { it.id == id }?.name
                    }
                } else emptyList()
                if (revealedVictims.isNotEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xFF321D27),
                        border = BorderStroke(1.dp, OfflineGold.copy(alpha = .8f))
                    ) {
                        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("☠️", fontSize = 34.sp)
                            Text("كشف ضحايا الليل", color = Color(0xFFFFD38A), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            revealedVictims.forEach { victim ->
                                Text(victim, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                            }
                            Text("لن ننسى من سقط في ظلام القلعة", color = OfflineText, fontSize = 11.sp)
                        }
                    }
                }

                if (game.phase == LocalMatchPhase.FINISHED) {
                    Text(winnerName(game.winner), color = Color(0xFFFFD38A), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("انتهت المباراة.", color = OfflineText)
                    Button(onClick = { setup = null; match = null; error = ""; privateFeedback = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("بدء مباراة جديدة")
                    }
                } else if (game.pendingHunterId != null) {
                    val hunter = game.players.firstOrNull { it.id == game.pendingHunterId }
                    Text("قدرة الصياد", color = OfflineGold, fontWeight = FontWeight.Bold)
                    Text("مرّر الهاتف إلى ${hunter?.name}. عليه اختيار لاعب واحد قبل متابعة المباراة.", color = Color.White)
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(game.livingPlayers.filter { it.id != game.pendingHunterId }, key = { it.id }) { target ->
                            OfflineTargetRow(target.name, "إطلاق", true) {
                                runCatching { match = matchEngine.resolveHunterShot(game, target.id); error = "" }
                                    .onFailure { error = it.message ?: "تعذر تنفيذ طلقة الصياد." }
                            }
                        }
                    }
                } else when (game.phase) {
                    LocalMatchPhase.NIGHT -> {
                        val actor = game.nextNightPlayer
                        when {
                            privateFeedback != null -> {
                                Text("تم إنهاء دورك السري", color = OfflineGold, fontWeight = FontWeight.Bold)
                                Text(privateFeedback!!, color = Color(0xFFFFD38A), fontSize = 16.sp)
                                Spacer(Modifier.weight(1f))
                                Button(
                                    onClick = { privateFeedback = null; nightActionReady = false },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("إخفاء النتيجة وتمرير الهاتف") }
                            }
                            actor != null && !nightActionReady -> {
                                Text("أفعال الليل", color = OfflineGold, fontWeight = FontWeight.Bold)
                                Text("مرّر الهاتف إلى ${actor.name}. لا تسمح لبقية اللاعبين برؤية الشاشة.", color = Color.White)
                                Spacer(Modifier.weight(1f))
                                Button(onClick = { nightActionReady = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text("أنا ${actor.name} — ابدأ دوري")
                                }
                            }
                            actor != null && !hasNightAction(actor.role) -> {
                                Text("دور ${actor.name} · ${roleName(actor.role)}", color = OfflineGold, fontWeight = FontWeight.Bold)
                                Text("لا يملك دورك فعلاً ليلياً. أخفِ الشاشة ومرّر الهاتف للاعب التالي.", color = OfflineText)
                                Spacer(Modifier.weight(1f))
                                Button(
                                    onClick = {
                                        runCatching {
                                            match = matchEngine.skipNightTurn(game, actor.id)
                                            privateFeedback = "لا تملك فعلاً ليلياً هذه الليلة."
                                            nightActionReady = false
                                            error = ""
                                        }.onFailure { error = it.message ?: "تعذر إنهاء دورك." }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("إخفاء الدور وتمرير الهاتف") }
                            }
                            actor != null -> {
                                Text("دور ${actor.name} · ${roleName(actor.role)}", color = OfflineGold, fontWeight = FontWeight.Bold)
                                Text(nightInstruction(actor.role), color = OfflineText)
                                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(game.livingPlayers.filter { it.id != actor.id && (actor.role != OfflineRole.WEREWOLF || it.role !in setOf(OfflineRole.WEREWOLF, OfflineRole.WHITE_WOLF)) }, key = { it.id }) { target ->
                                        OfflineTargetRow(target.name, actionName(actor.role), true) {
                                            runCatching {
                                                match = matchEngine.submitNightAction(game, actor.id, target.id)
                                                privateFeedback = if (actor.role == OfflineRole.SEER) {
                                                    "${target.name}: ${factionName(target.role.faction)}."
                                                } else {
                                                    "تم تسجيل اختيار ${actor.name} بسرية."
                                                }
                                                nightActionReady = false
                                                error = ""
                                            }.onFailure { error = it.message ?: "تعذر تسجيل الفعل الليلي." }
                                        }
                                    }
                                }
                            }
                            else -> {
                                Text("انتهى دور كل لاعب حي خلال الليل.", color = OfflineText)
                                Text("عند الضغط على الزر ستُحسم هجمات الذئاب والحماية وتظهر نتيجة الليل.", color = OfflineText, fontSize = 12.sp)
                                Spacer(Modifier.weight(1f))
                                Button(
                                    onClick = {
                                        runCatching { match = matchEngine.resolveNight(game); error = ""; nightActionReady = false }
                                            .onFailure { error = it.message ?: "تعذر حسم الليل." }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("حسم أحداث الليل") }
                            }
                        }
                    }

                    LocalMatchPhase.DAY -> {
                        Text("أحداث الليل", color = OfflineGold, fontWeight = FontWeight.Bold)
                        LazyColumn(Modifier.weight(1f)) {
                            items(game.log.takeLast(8).reversed()) { event ->
                                Text("• $event", color = OfflineText, modifier = Modifier.padding(vertical = 4.dp))
                            }
                        }
                        Button(
                            onClick = {
                                runCatching { match = matchEngine.beginVoting(game); voteReady = false; error = "" }
                                    .onFailure { error = it.message ?: "تعذر بدء التصويت." }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("بدء التصويت النهاري") }
                    }

                    LocalMatchPhase.VOTE -> {
                        val voter = game.nextVoter
                        if (voter == null) {
                            Text("اكتملت أصوات جميع اللاعبين الأحياء.", color = OfflineText)
                            Spacer(Modifier.weight(1f))
                            Button(
                                onClick = {
                                    runCatching { match = matchEngine.resolveVote(game); error = ""; voteReady = false }
                                        .onFailure { error = it.message ?: "تعذر حسم التصويت." }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("حسم التصويت وإعلان النتيجة") }
                        } else if (!voteReady) {
                            Text("التصويت السري", color = OfflineGold, fontWeight = FontWeight.Bold)
                            Text("مرّر الهاتف إلى ${voter.name}. لا تسمح للآخرين برؤية اختياره.", color = Color.White)
                            Spacer(Modifier.weight(1f))
                            Button(onClick = { voteReady = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("أنا ${voter.name} — صوّت الآن")
                            }
                        } else {
                            Text("صوت ${voter.name} سراً", color = OfflineGold, fontWeight = FontWeight.Bold)
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(game.livingPlayers.filter { it.id != voter.id }, key = { it.id }) { target ->
                                    OfflineTargetRow(target.name, "تصويت", true) {
                                        runCatching {
                                            match = matchEngine.submitVote(game, voter.id, target.id)
                                            voteReady = false
                                            error = ""
                                        }.onFailure { error = it.message ?: "تعذر تسجيل التصويت." }
                                    }
                                }
                            }
                        }
                    }

                    LocalMatchPhase.FINISHED -> Unit
                }

                if (game.phase != LocalMatchPhase.FINISHED) {
                    Text("حالة اللاعبين", color = OfflineGold, fontWeight = FontWeight.Bold)
                    Text(
                        game.players.joinToString(" · ") { (if (it.isAlive) "● " else "○ ") + it.name },
                        color = OfflineText, fontSize = 11.sp
                    )
                    Text("آخر الأحداث: " + game.log.takeLast(2).joinToString(" — "), color = OfflineText, fontSize = 10.sp)
                }
            }
        }
        if (error.isNotBlank()) Text(error, color = Color(0xFFFFD38A), fontSize = 12.sp)
    }
}

@Composable
private fun OfflineTargetRow(name: String, action: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        color = Color(0xFF161424),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFF5A4930))
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(name, color = Color.White, modifier = Modifier.weight(1f), fontSize = 13.sp)
            TextButton(onClick = onClick, enabled = enabled) { Text(action, color = OfflineGold) }
        }
    }
}

private fun phaseName(phase: LocalMatchPhase) = when (phase) {
    LocalMatchPhase.NIGHT -> "الليل"
    LocalMatchPhase.DAY -> "النهار"
    LocalMatchPhase.VOTE -> "التصويت"
    LocalMatchPhase.FINISHED -> "انتهت المباراة"
}

private fun winnerName(winner: OfflineFaction?) = when (winner) {
    OfflineFaction.VILLAGE -> "انتصرت القرية!"
    OfflineFaction.WOLVES -> "انتصرت الذئاب!"
    OfflineFaction.NEUTRAL -> "انتصرت الجهة المحايدة!"
    null -> "انتهت المباراة بالتعادل."
}

private fun factionName(faction: OfflineFaction) = when (faction) {
    OfflineFaction.VILLAGE -> "من القرية"
    OfflineFaction.WOLVES -> "من الذئاب"
    OfflineFaction.NEUTRAL -> "محايد"
}

private fun roleName(role: OfflineRole?) = when (role) {
    OfflineRole.VILLAGER -> "قروي"
    OfflineRole.SEER -> "عرّاف"
    OfflineRole.DOCTOR -> "طبيب"
    OfflineRole.BODYGUARD -> "حارس شخصي"
    OfflineRole.HUNTER -> "صياد"
    OfflineRole.WEREWOLF -> "ذئب"
    OfflineRole.WHITE_WOLF -> "ذئب أبيض"
    null -> "مخفي"
}

private fun nightInstruction(role: OfflineRole) = when (role) {
    OfflineRole.WEREWOLF -> "اختر هدفاً مع بقية الذئاب. تُحسم النتيجة بالأكثرية."
    OfflineRole.SEER -> "اكشف انتماء لاعب واحد. ستظهر النتيجة لك وحدك قبل تمرير الهاتف."
    OfflineRole.DOCTOR -> "اختر لاعباً واحداً لحمايته من هجوم الذئاب."
    OfflineRole.BODYGUARD -> "اختر لاعباً واحداً لحمايته من هجوم الذئاب."
    else -> "لا يوجد فعل ليلي لهذا الدور."
}

private fun actionName(role: OfflineRole) = when (role) {
    OfflineRole.WEREWOLF -> "استهداف"
    OfflineRole.SEER -> "كشف"
    OfflineRole.DOCTOR, OfflineRole.BODYGUARD -> "حماية"
    else -> "اختيار"
}

private fun hasNightAction(role: OfflineRole) = role in setOf(
    OfflineRole.WEREWOLF, OfflineRole.SEER, OfflineRole.DOCTOR, OfflineRole.BODYGUARD
)
