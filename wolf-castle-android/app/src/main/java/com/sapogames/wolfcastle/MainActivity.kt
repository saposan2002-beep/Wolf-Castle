package com.sapogames.wolfcastle

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Night950 = Color(0xFF080B16)
private val Night900 = Color(0xFF0D1222)
private val Surface800 = Color(0xFF151D32)
private val Violet = Color(0xFF8B5CF6)
private val TextPrimary = Color(0xFFF4F6FF)
private val TextSecondary = Color(0xFFA7B0C5)
private val Border = Color(0xFF303B55)

private enum class AuthPage { LOGIN, REGISTER, RECOVERY }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = darkColorScheme(primary = Violet, background = Night950, surface = Surface800)) {
                    WolfCastleAuth()
                }
            }
        }
    }
}

@Composable
private fun WolfCastleAuth() {
    var page by remember { mutableStateOf(AuthPage.LOGIN) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    val title = when (page) {
        AuthPage.LOGIN -> "مرحباً بعودتك"
        AuthPage.REGISTER -> "أنشئ حسابك"
        AuthPage.RECOVERY -> "استعادة كلمة المرور"
    }
    val subtitle = when (page) {
        AuthPage.LOGIN -> "سجّل الدخول للعودة إلى عالم الذئاب"
        AuthPage.REGISTER -> "ابدأ رحلتك وابنِ هويتك في Wolf Castle"
        AuthPage.RECOVERY -> "سنساعدك على استعادة الوصول إلى حسابك"
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF17152F), Night950, Night900, Color(0xFF080D1C)))
        ).padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                modifier = Modifier.size(78.dp),
                shape = RoundedCornerShape(25.dp),
                color = Violet.copy(alpha = .16f),
                border = BorderStroke(1.dp, Violet.copy(alpha = .45f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("狼", color = TextPrimary, fontSize = 38.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("WOLF CASTLE", color = TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
            Spacer(Modifier.height(6.dp))
            Text("ليلتك تبدأ من هنا", color = TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(26.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(25.dp),
                color = Surface800.copy(alpha = .96f),
                border = BorderStroke(1.dp, Border.copy(alpha = .85f))
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text(title, color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(subtitle, color = TextSecondary, fontSize = 12.sp)
                    Spacer(Modifier.height(20.dp))

                    if (page == AuthPage.REGISTER) {
                        AuthField("اسم اللاعب", name, { name = it; notice = "" }, "اسمك داخل اللعبة", Icons.Outlined.Person)
                        Spacer(Modifier.height(13.dp))
                    }
                    AuthField("البريد الإلكتروني", email, { email = it; notice = "" }, "name@example.com", Icons.Outlined.Email, KeyboardType.Email)
                    if (page != AuthPage.RECOVERY) {
                        Spacer(Modifier.height(13.dp))
                        AuthField("كلمة المرور", password, { password = it; notice = "" }, "أدخل كلمة المرور", Icons.Outlined.Lock, KeyboardType.Password, true)
                    }
                    if (page == AuthPage.REGISTER) {
                        Spacer(Modifier.height(13.dp))
                        AuthField("تأكيد كلمة المرور", confirmPassword, { confirmPassword = it; notice = "" }, "أعد كتابة كلمة المرور", Icons.Outlined.Lock, KeyboardType.Password, true)
                    }
                    Spacer(Modifier.height(20.dp))

                    Button(
                        onClick = {
                            notice = when (page) {
                                AuthPage.LOGIN -> if (email.isBlank() || password.isBlank()) "أدخل البريد الإلكتروني وكلمة المرور" else "واجهة تجريبية: تسجيل الدخول لم يُربط بالخادم بعد"
                                AuthPage.REGISTER -> when {
                                    name.isBlank() || email.isBlank() || password.isBlank() || confirmPassword.isBlank() -> "أكمل جميع الحقول"
                                    password.length < 8 -> "يجب أن تتكون كلمة المرور من 8 أحرف على الأقل"
                                    password != confirmPassword -> "كلمتا المرور غير متطابقتين"
                                    else -> "واجهة تجريبية: إنشاء الحساب لم يُربط بالخادم بعد"
                                }
                                AuthPage.RECOVERY -> if (email.isBlank()) "أدخل بريدك الإلكتروني أولاً" else "واجهة تجريبية: إرسال رابط الاستعادة غير مفعّل بعد"
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(15.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Violet)
                    ) {
                        Text(
                            when (page) {
                                AuthPage.LOGIN -> "تسجيل الدخول"
                                AuthPage.REGISTER -> "إنشاء الحساب"
                                AuthPage.RECOVERY -> "إرسال رابط الاستعادة"
                            },
                            fontSize = 15.sp, fontWeight = FontWeight.Bold
                        )
                    }

                    if (notice.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(notice, color = Color(0xFFFFD38A), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(17.dp))
                    when (page) {
                        AuthPage.LOGIN -> {
                            TextButton(onClick = { page = AuthPage.RECOVERY; notice = "" }, modifier = Modifier.fillMaxWidth()) {
                                Text("نسيت كلمة المرور؟", color = Color(0xFFC3B3FF))
                            }
                            TextButton(onClick = { page = AuthPage.REGISTER; notice = "" }, modifier = Modifier.fillMaxWidth()) {
                                Text("ليس لديك حساب؟ إنشاء حساب جديد", color = Color(0xFFC3B3FF))
                            }
                        }
                        AuthPage.REGISTER -> TextButton(onClick = { page = AuthPage.LOGIN; notice = "" }, modifier = Modifier.fillMaxWidth()) {
                            Text("لديك حساب بالفعل؟ تسجيل الدخول", color = Color(0xFFC3B3FF))
                        }
                        AuthPage.RECOVERY -> TextButton(onClick = { page = AuthPage.LOGIN; notice = "" }, modifier = Modifier.fillMaxWidth()) {
                            Text("العودة إلى تسجيل الدخول", color = Color(0xFFC3B3FF))
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Text("© 2026 Sapo Games. All Rights Reserved.", color = TextSecondary.copy(alpha = .6f), fontSize = 10.sp)
        }
    }
}

@Composable
private fun AuthField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    keyboardType: KeyboardType = KeyboardType.Text,
    secret: Boolean = false
) {
    Text(label, color = TextSecondary, fontSize = 12.sp)
    Spacer(Modifier.height(6.dp))
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = { Text(placeholder, color = TextSecondary.copy(alpha = .65f), fontSize = 13.sp) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = TextSecondary) },
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            focusedBorderColor = Violet,
            unfocusedBorderColor = Border,
            cursorColor = Violet,
            focusedContainerColor = Night900,
            unfocusedContainerColor = Night900
        )
    )
}
