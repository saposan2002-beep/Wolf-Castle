package com.sapogames.wolfcastle

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.clickable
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

private data class SetupRoleOption(val key: String, val label: String, val description: String, val defaultCount: Int = 0)

@Composable
internal fun RoomRoleSetupPanel(roomId: String) {
    val repository = remember { WolfCastleSocialRepository() }
    val scope = rememberCoroutineScope()
    val roles = remember {
        listOf(
            SetupRoleOption("werewolf", "المستذئب", "ينتمي إلى فريق المستذئبين ويحاول التخلص من القرويين.", 1),
            SetupRoleOption("seer", "العرّاف", "يفحص لاعباً ليكشف حقيقة انتمائه أو هويته وفق قواعد المباراة.", 1),
            SetupRoleOption("doctor", "الطبيب", "يختار لاعباً لحمايته من القتل خلال الليل."),
            SetupRoleOption("witch", "الساحرة", "تمتلك جرعات خاصة يمكنها التأثير في اللاعبين أثناء الليل."),
            SetupRoleOption("bodyguard", "الحارس الشخصي", "يحمي لاعباً من الخطر وفق قواعد الحماية."),
            SetupRoleOption("hunter", "الصياد", "يمتلك قدرة انتقامية لمواجهة لاعب عند تحقق شرط دوره."),
            SetupRoleOption("mayor", "العمدة", "يمتلك تأثيراً خاصاً في التصويت أو قيادة القرية."),
            SetupRoleOption("priest", "الكاهن", "يمتلك قدرة دينية خاصة لمساعدة القرية وفق قواعد الدور."),
            SetupRoleOption("medium", "الوسيط", "يتواصل مع لاعب ميت للحصول على معلومة عن فريقه أو دوره."),
            SetupRoleOption("little_girl", "الفتاة الصغيرة", "تحاول التجسس على المستذئبين ليلاً مع احتمال كشفها."),
            SetupRoleOption("cupid", "العاشق", "يربط لاعبين بعلاقة عاطفية في بداية المباراة."),
            SetupRoleOption("jester", "المهرج", "يسعى لتحقيق شرط فوزه الخاص بدلاً من الفوز التقليدي للفريق."),
            SetupRoleOption("guardian_angel", "الملاك الحارس", "يحمي هدفاً محدداً من الخطر وفق شروط قدرته."),
            SetupRoleOption("serial_killer", "القاتل المتسلسل", "يلعب منفرداً ويسعى للفوز عبر القضاء على بقية اللاعبين."),
            SetupRoleOption("arsonist", "الحارق", "يجهز لاعبين بالوقود ثم يشعلهم في الوقت المناسب."),
            SetupRoleOption("avenger", "المنتقم", "يمتلك قدرة انتقامية عند تحقق شرطها في المباراة."),
            SetupRoleOption("tanner", "الدباغ", "يسعى إلى تحقيق شرط فوزه الشخصي المرتبط بموته."),
            SetupRoleOption("leader", "القائد", "يمتلك تأثيراً قيادياً خاصاً ضمن فريقه."),
            SetupRoleOption("white_wolf", "المستذئب الأبيض", "مستذئب بقدرة خاصة تسمح له بتنفيذ هجوم منفصل في ليالٍ محددة.")
        )
    }
    var counts by remember(roomId) { mutableStateOf(roles.associate { it.key to it.defaultCount }) }
    var randomMode by remember(roomId) { mutableStateOf(false) }
    var loading by remember(roomId) { mutableStateOf(true) }
    var busy by remember(roomId) { mutableStateOf(false) }
    var notice by remember(roomId) { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf<SetupRoleOption?>(null) }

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

    selectedRole?.let { role ->
        AlertDialog(
            onDismissRequest = { selectedRole = null },
            title = { Text(role.label) },
            text = { Text(role.description) },
            confirmButton = {
                TextButton(onClick = { selectedRole = null }) { Text("حسناً") }
            }
        )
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
                    Column(Modifier.weight(1f).clickable { selectedRole = option }.padding(vertical = 4.dp)) {
                        Text(option.label, color = Color.White)
                        Text(option.description, color = Color(0xFFB8C7CE), style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                        Text("اضغط لمعرفة التفاصيل", color = Color(0xFFE7D6B8), style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
                    }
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
