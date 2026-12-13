package com.sapogames.wolfcastle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private data class SetupRoleOption(val key: String, val label: String, val defaultCount: Int = 0)

@Composable
internal fun RoomRoleSetupPanel(roomId: String) {
    val repository = remember { WolfCastleSocialRepository() }
    val scope = rememberCoroutineScope()
    val roles = remember {
        listOf(
            SetupRoleOption("werewolf", "المستذئب", 1),
            SetupRoleOption("seer", "العرّاف", 1),
            SetupRoleOption("doctor", "الطبيب", 1),
            SetupRoleOption("witch", "الساحرة"),
            SetupRoleOption("bodyguard", "الحارس الشخصي"),
            SetupRoleOption("hunter", "الصياد"),
            SetupRoleOption("mayor", "العمدة"),
            SetupRoleOption("priest", "الكاهن"),
            SetupRoleOption("medium", "الوسيط"),
            SetupRoleOption("little_girl", "الفتاة الصغيرة"),
            SetupRoleOption("cupid", "العاشق"),
            SetupRoleOption("jester", "المهرج"),
            SetupRoleOption("guardian_angel", "الملاك الحارس"),
            SetupRoleOption("serial_killer", "القاتل المتسلسل"),
            SetupRoleOption("arsonist", "الحارق"),
            SetupRoleOption("avenger", "المنتقم"),
            SetupRoleOption("tanner", "الدباغ"),
            SetupRoleOption("leader", "القائد"),
            SetupRoleOption("white_wolf", "المستذئب الأبيض")
        )
    }
    var counts by remember(roomId) { mutableStateOf(roles.associate { it.key to it.defaultCount }) }
    var randomMode by remember(roomId) { mutableStateOf(false) }
    var loading by remember(roomId) { mutableStateOf(true) }
    var busy by remember(roomId) { mutableStateOf(false) }
    var notice by remember(roomId) { mutableStateOf("") }

    LaunchedEffect(roomId) {
        loading = true
        try {
            val setup = repository.loadRoomSetup(roomId)
            randomMode = setup["random_mode"]?.jsonPrimitive?.booleanOrNull ?: false
            val saved = setup["counts"]?.jsonObject
            counts = roles.associate { option ->
                option.key to (saved?.get(option.key)?.jsonPrimitive?.intOrNull ?: option.defaultCount)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            notice = error.message?.take(160) ?: "تعذر تحميل إعدادات الأدوار."
        } finally {
            loading = false
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color(0xFF202F39),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text("إعداد أدوار المباراة", color = Color(0xFFE7D6B8))
            Text("هذه الإعدادات خاصة بمضيف الغرفة. القروي يُضاف تلقائياً للمقاعد المتبقية.", color = Color(0xFFD5E0E4))
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                enabled = !loading && !busy,
                onClick = { randomMode = !randomMode },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (randomMode) "الوضع العشوائي: مفعّل" else "الوضع العشوائي: متوقف") }
            roles.forEach { option ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(option.label, color = Color.White)
                    Row {
                        TextButton(
                            enabled = !loading && !busy && (counts[option.key] ?: 0) > 0,
                            onClick = { counts = counts + (option.key to ((counts[option.key] ?: 0) - 1)) }
                        ) { Text("−") }
                        Text((counts[option.key] ?: 0).toString(), color = Color(0xFFE7D6B8), modifier = Modifier.padding(top = 10.dp))
                        TextButton(
                            enabled = !loading && !busy && (counts[option.key] ?: 0) < 20,
                            onClick = { counts = counts + (option.key to ((counts[option.key] ?: 0) + 1)) }
                        ) { Text("+") }
                    }
                }
            }
            Button(
                enabled = !loading && !busy,
                onClick = {
                    busy = true
                    notice = ""
                    scope.launch {
                        try {
                            val payload: JsonObject = buildJsonObject {
                                counts.forEach { (key, value) -> put(key, JsonPrimitive(value)) }
                            }
                            repository.saveRoomSetup(roomId, randomMode, payload)
                            val check = repository.checkRoomSetup(roomId)
                            val errors = check["errors"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content }
                                .orEmpty()
                            val warnings = check["warnings"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content }
                                .orEmpty()
                            notice = when {
                                errors.isNotEmpty() -> "تم الحفظ، لكن توجد ملاحظات تمنع البدء: " + errors.joinToString("، ")
                                warnings.isNotEmpty() -> "تم الحفظ. تنبيهات: " + warnings.joinToString("، ")
                                else -> "تم حفظ الإعدادات وهي صالحة لعدد اللاعبين الحالي."
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            notice = error.message?.take(200) ?: "تعذر حفظ إعدادات الأدوار."
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "جارٍ الحفظ..." else "حفظ إعدادات الأدوار") }
            if (loading) Text("جارٍ تحميل الإعدادات...", color = Color(0xFFFFD38A))
            if (notice.isNotBlank()) Text(notice, color = Color(0xFFFFD38A))
        }
    }
}
