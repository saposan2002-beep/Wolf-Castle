package com.sapogames.wolfcastle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sapogames.wolfcastle.offline.PassAndPlayEngine
import com.sapogames.wolfcastle.offline.PassAndPlayState
import com.sapogames.wolfcastle.offline.OfflineRole

@Composable
internal fun OfflinePassAndPlayScreen(onBack: () -> Unit) {
    val engine = remember { PassAndPlayEngine() }
    var namesText by remember { mutableStateOf("لاعب 1\nلاعب 2\nلاعب 3\nلاعب 4\nلاعب 5\nلاعب 6") }
    var session by remember { mutableStateOf<PassAndPlayState?>(null) }
    var error by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().background(Color(0xFF131E26)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("اللعب الجماعي المحلي", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = onBack) { Text("رجوع", color = Color(0xFFE7D6B8)) }
        }
        val s = session
        if (s == null) {
            Text("أدخل اسم كل لاعب في سطر مستقل (من 6 إلى 16 لاعباً).", color = Color(0xFFB0C0C7), fontSize = 13.sp)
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
                    runCatching { engine.newSession(namesText.lines().map { it.trim() }.filter { it.isNotEmpty() }) }
                        .onSuccess { session = it; error = "" }
                        .onFailure { error = it.message ?: "تعذر إعداد المباراة." }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("توزيع الأدوار السرية") }
        } else if (s.distributionComplete) {
            Text("اكتمل توزيع الأدوار على جميع اللاعبين.", color = Color(0xFFE7D6B8), fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("لم يبدأ اللعب بعد؛ هذه المرحلة تختبر تسليم الهاتف وإخفاء الأدوار. ستُضاف مراحل الليل والنهار والتصويت بعد اعتماد هذا الأساس.", color = Color(0xFFB0C0C7), fontSize = 13.sp)
            Button(onClick = { session = null; error = "" }, modifier = Modifier.fillMaxWidth()) { Text("إعداد توزيع جديد") }
        } else {
            val player = s.currentPlayer
            Text("تسليم الهاتف", color = Color(0xFFE7D6B8), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("اللاعب ${s.currentPlayerIndex + 1} من ${s.players.size}", color = Color(0xFFB0C0C7))
            Text("مرّر الهاتف إلى ${player?.name}، وتأكد أن الآخرين لا ينظرون إلى الشاشة.", color = Color.White)
            if (!s.roleVisible) {
                Spacer(Modifier.weight(1f))
                Text("الدور مخفي حالياً.", color = Color(0xFFB0C0C7))
                Button(onClick = {
                    runCatching { session = engine.revealCurrentRole(s) }
                        .onFailure { error = it.message ?: "تعذر إظهار الدور." }
                }, modifier = Modifier.fillMaxWidth()) { Text("أنا ${player?.name} — أظهر دوري") }
            } else {
                Spacer(Modifier.weight(1f))
                Text("دورك السري", color = Color(0xFFB0C0C7))
                Text(roleName(s.visibleRole), color = Color(0xFFFFD38A), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text("احفظ دورك ولا تُرِه للاعبين الآخرين.", color = Color.White)
                Button(onClick = {
                    runCatching { session = engine.concealAndPass(s) }
                        .onFailure { error = it.message ?: "تعذر إخفاء الدور." }
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (s.currentPlayerIndex == s.players.lastIndex) "إخفاء الدور وإنهاء التوزيع" else "إخفاء الدور وتمرير الهاتف")
                }
            }
        }
        if (error.isNotBlank()) Text(error, color = Color(0xFFFFD38A), fontSize = 12.sp)
    }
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
