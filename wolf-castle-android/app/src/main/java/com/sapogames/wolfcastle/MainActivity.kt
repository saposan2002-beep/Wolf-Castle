package com.sapogames.wolfcastle

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
private val Blue = Color(0xFF438BFA)
private val TextPrimary = Color(0xFFF4F6FF)
private val TextSecondary = Color(0xFFA7B0C5)
private val Border = Color(0xFF303B55)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme {
                    WolfCastleLogin()
                }
            }
        }
    }
}

@Composable
private fun WolfCastleLogin() {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF17152F), Night950, Night900, Color(0xFF080D1C))
                )
            )
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                modifier = Modifier.size(92.dp),
                shape = RoundedCornerShape(28.dp),
                color = Violet.copy(alpha = 0.16f),
                border = androidx.compose.foundation.BorderStroke(1.dp, Violet.copy(alpha = 0.45f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("狼", color = TextPrimary, fontSize = 42.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(22.dp))
            Text(
                "WOLF CASTLE",
                color = TextPrimary,
                fontSize = 29.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "ليلتك تبدأ من هنا",
                color = TextSecondary,
                fontSize = 16.sp
            )
            Spacer(Modifier.height(34.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                color = Surface800.copy(alpha = 0.94f),
                border = androidx.compose.foundation.BorderStroke(1.dp, Border.copy(alpha = 0.8f))
            ) {
                Column(Modifier.padding(22.dp)) {
                    Text("مرحباً بعودتك", color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("سجّل الدخول للعودة إلى عالم الذئاب", color = TextSecondary, fontSize = 13.sp)
                    Spacer(Modifier.height(22.dp))

                    Text("البريد الإلكتروني", color = TextSecondary, fontSize = 13.sp)
                    Spacer(Modifier.height(7.dp))
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it; notice = "" },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("name@example.com", color = TextSecondary.copy(alpha = 0.65f)) },
                        leadingIcon = { Icon(Icons.Outlined.Email, contentDescription = null, tint = TextSecondary) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        shape = RoundedCornerShape(15.dp),
                        colors = fieldColors()
                    )
                    Spacer(Modifier.height(16.dp))

                    Text("كلمة المرور", color = TextSecondary, fontSize = 13.sp)
                    Spacer(Modifier.height(7.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; notice = "" },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("أدخل كلمة المرور", color = TextSecondary.copy(alpha = 0.65f)) },
                        leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null, tint = TextSecondary) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        shape = RoundedCornerShape(15.dp),
                        colors = fieldColors()
                    )
                    Spacer(Modifier.height(22.dp))

                    Button(
                        onClick = {
                            notice = if (email.isBlank() || password.isBlank()) {
                                "أدخل البريد الإلكتروني وكلمة المرور أولاً"
                            } else {
                                "واجهة تجريبية: تسجيل الدخول غير مربوط بالخادم بعد"
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Violet)
                    ) {
                        Text("تسجيل الدخول", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }

                    if (notice.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(notice, color = Color(0xFFFFD38A), fontSize = 12.sp, textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        "إنشاء حساب جديد  •  نسيت كلمة المرور؟",
                        modifier = Modifier.fillMaxWidth(),
                        color = Color(0xFFB9A4FF),
                        textAlign = TextAlign.Center,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
            Text("© 2026 Sapo Games. All Rights Reserved.", color = TextSecondary.copy(alpha = 0.6f), fontSize = 10.sp)
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    focusedBorderColor = Violet,
    unfocusedBorderColor = Border,
    cursorColor = Violet,
    focusedContainerColor = Night900,
    unfocusedContainerColor = Night900
)
