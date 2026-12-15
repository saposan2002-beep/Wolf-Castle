package com.sapogames.wolfcastle

import android.os.Bundle
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.flow.merge

private val Night950 = Color(0xFF0A0B15)
private val Night900 = Color(0xFF090A14)
private val Surface800 = Color(0xFF161424)
private val Violet = Color(0xFFD5AD58)
private val Blue = Color(0xFFB8AFC0)
private val TextPrimary = Color(0xFFF0EDF4)
private val TextSecondary = Color(0xFFB8B2C4)
private val Border = Color(0xFF5A4930)

private enum class AuthPage { LOGIN, REGISTER, RECOVERY }
private enum class HomeTab { HOME, ROOMS, FRIENDS, PROFILE, SETTINGS, OFFLINE }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WolfCastleBackend.handleAuthIntent(intent)
        val crashFile = CrashDiagnostics.lastCrashFile(this)
        setContent {
            var showCrashReport by remember { mutableStateOf(crashFile != null) }
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(colorScheme = darkColorScheme(primary = Violet, background = Night950, surface = Surface800)) {
                    WolfCastleApp()
                    if (showCrashReport && crashFile != null) {
                        AlertDialog(
                            onDismissRequest = { showCrashReport = false },
                            title = { Text("تم رصد إغلاق غير متوقع") },
                            text = { Text("احتفظ التطبيق بتقرير تقني محلي عن آخر إغلاق. أرسله لنا بعد إعادة تجربة بدء المباراة حتى نحدد سبب المشكلة. لا يُرسل التقرير تلقائياً.") },
                            confirmButton = {
                                TextButton(onClick = {
                                    runCatching {
                                        val uri = FileProvider.getUriForFile(
                                            this@MainActivity,
                                            "${BuildConfig.APPLICATION_ID}.diagnostics",
                                            crashFile
                                        )
                                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        startActivity(Intent.createChooser(shareIntent, "إرسال تقرير عطل قلعة الذئب"))
                                    }
                                    showCrashReport = false
                                }) { Text("مشاركة التقرير") }
                            },
                            dismissButton = {
                                TextButton(onClick = { showCrashReport = false }) { Text("لاحقاً") }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        WolfCastleBackend.handleAuthIntent(intent)
    }
}

@Composable
private fun WolfCastleApp() {
    var inPreview by remember { mutableStateOf(false) }
    var signedInProfile by remember { mutableStateOf<PlayerProfile?>(null) }
    var authNotice by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val authRepository = WolfCastleAuthRepository()

        suspend fun refreshProfileAfterAuth(): Boolean {
            repeat(6) { attempt ->
                val profile = runCatching { authRepository.loadMyProfile() }.getOrNull()
                if (profile != null) {
                    signedInProfile = profile
                    authNotice = ""
                    return true
                }
                if (attempt < 5) delay(500)
            }
            authNotice = "تم الرجوع من Google، لكن تعذر تحميل ملف اللاعب. تحقق من جلسة الدخول وصلاحيات profiles ثم أعد المحاولة."
            return false
        }

        refreshProfileAfterAuth()
        launch {
            WolfCastleBackend.authSuccessEvents.collect {
                refreshProfileAfterAuth()
            }
        }
    }

    when {
        signedInProfile != null -> WolfCastleHome(
            onExit = {
                scope.launch {
                    runCatching { WolfCastleAuthRepository().signOut() }
                    signedInProfile = null
                    inPreview = false
                }
            },
            profile = signedInProfile,
            onProfileUpdated = { signedInProfile = it }
        )
        inPreview -> WolfCastleHome(onExit = { inPreview = false })
        else -> WolfCastleAuth(
            onAuthenticated = { signedInProfile = it; authNotice = "" },
            onPreview = { inPreview = true },
            initialNotice = authNotice
        )
    }
}

@Composable
private fun WolfCastleAuth(
    onAuthenticated: (PlayerProfile) -> Unit,
    onPreview: () -> Unit,
    initialNotice: String = ""
) {
    var page by remember { mutableStateOf(AuthPage.LOGIN) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf(initialNotice) }
    var isLoading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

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
            Brush.verticalGradient(listOf(Color(0xFF2A3E4C), Color(0xFF1B2D37), Night950, Color(0xFF101A21)))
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
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.linearGradient(listOf(Color(0xFFF4F8F9), Color(0xFFB8CBD2), Color(0xFF718995))),
                        RoundedCornerShape(25.dp)
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Text("☾", color = Night950, fontSize = 48.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("قلعة الذئب", color = TextPrimary, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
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
                            val validation = when (page) {
                                AuthPage.LOGIN -> if (email.isBlank() || password.isBlank()) "أدخل البريد الإلكتروني وكلمة المرور" else null
                                AuthPage.REGISTER -> when {
                                    name.isBlank() || email.isBlank() || password.isBlank() || confirmPassword.isBlank() -> "أكمل جميع الحقول"
                                    name.trim().length !in 2..24 -> "اسم اللاعب يجب أن يكون بين حرفين و24 حرفاً"
                                    password.length < 8 -> "يجب أن تتكون كلمة المرور من 8 أحرف على الأقل"
                                    password != confirmPassword -> "كلمتا المرور غير متطابقتين"
                                    else -> null
                                }
                                AuthPage.RECOVERY -> if (email.isBlank()) "أدخل بريدك الإلكتروني أولاً" else null
                            }
                            if (validation != null) {
                                notice = validation
                            } else {
                                scope.launch {
                                    isLoading = true
                                    notice = ""
                                    try {
                                        val repository = WolfCastleAuthRepository()
                                        when (page) {
                                            AuthPage.LOGIN -> onAuthenticated(repository.signIn(email, password))
                                            AuthPage.REGISTER -> {
                                                val profile = repository.signUp(name, email, password)
                                                if (profile == null) {
                                                    page = AuthPage.LOGIN
                                                    password = ""
                                                    confirmPassword = ""
                                                    notice = "تم إرسال طلب إنشاء الحساب. افتح رسالة التأكيد في بريدك الإلكتروني، ثم سجّل الدخول."
                                                } else {
                                                    onAuthenticated(profile)
                                                }
                                            }
                                            AuthPage.RECOVERY -> {
                                                repository.sendPasswordRecovery(email)
                                                notice = "إذا كان البريد مسجلاً، فستصلك رسالة استعادة كلمة المرور."
                                            }
                                        }
                                    } catch (error: Exception) {
                                        notice = error.message?.take(220) ?: "تعذر إكمال الطلب. تحقق من اتصال الإنترنت وحاول مجدداً."
                                    } finally {
                                        isLoading = false
                                    }
                                }
                            }
                        },
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(15.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Violet)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Text(
                                when (page) {
                                    AuthPage.LOGIN -> "تسجيل الدخول"
                                    AuthPage.REGISTER -> "إنشاء الحساب"
                                    AuthPage.RECOVERY -> "إرسال رابط الاستعادة"
                                },
                                fontSize = 15.sp, fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (page != AuthPage.RECOVERY) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    isLoading = true
                                    notice = ""
                                    try {
                                        WolfCastleAuthRepository().signInWithGoogle()
                                        notice = "أكمل تسجيل الدخول في صفحة Google، وسيعود التطبيق تلقائياً بعد نجاح التحقق."
                                    } catch (error: Exception) {
                                        notice = error.message?.take(220) ?: "تعذر بدء تسجيل الدخول بواسطة Google."
                                    } finally {
                                        isLoading = false
                                    }
                                }
                            },
                            enabled = !isLoading,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(15.dp),
                            border = BorderStroke(1.dp, Border.copy(alpha = .8f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                        ) {
                            Text("G", color = Color(0xFF4285F4), fontWeight = FontWeight.ExtraBold, fontSize = 19.sp)
                            Spacer(Modifier.width(10.dp))
                            Text("المتابعة بواسطة Google", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (notice.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(notice, color = Color(0xFFFFD38A), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(17.dp))
                    when (page) {
                        AuthPage.LOGIN -> {
                            TextButton(onClick = { page = AuthPage.RECOVERY; notice = "" }, modifier = Modifier.fillMaxWidth()) {
                                Text("نسيت كلمة المرور؟", color = Color(0xFFDCE7EB))
                            }
                            TextButton(onClick = { page = AuthPage.REGISTER; notice = "" }, modifier = Modifier.fillMaxWidth()) {
                                Text("ليس لديك حساب؟ إنشاء حساب جديد", color = Color(0xFFDCE7EB))
                            }
                            TextButton(onClick = onPreview, modifier = Modifier.fillMaxWidth()) {
                                Text("معاينة الواجهة الرئيسية (تجريبي)", color = TextSecondary)
                            }
                        }
                        AuthPage.REGISTER -> TextButton(onClick = { page = AuthPage.LOGIN; notice = "" }, modifier = Modifier.fillMaxWidth()) {
                            Text("لديك حساب بالفعل؟ تسجيل الدخول", color = Color(0xFFDCE7EB))
                        }
                        AuthPage.RECOVERY -> TextButton(onClick = { page = AuthPage.LOGIN; notice = "" }, modifier = Modifier.fillMaxWidth()) {
                            Text("العودة إلى تسجيل الدخول", color = Color(0xFFDCE7EB))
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
private fun WolfCastleHome(
    onExit: () -> Unit,
    profile: PlayerProfile? = null,
    onProfileUpdated: (PlayerProfile) -> Unit = {}
) {
    var tab by remember { mutableStateOf(HomeTab.HOME) }
    var isOnlineMatchActive by remember { mutableStateOf(false) }
    var isOnlineRoomActive by remember { mutableStateOf(false) }

    WolfCastleAudio(
        scene = if (tab != HomeTab.OFFLINE && !isOnlineMatchActive) {
            WolfCastleAudioScene.LOBBY
        } else {
            WolfCastleAudioScene.STOP
        },
        musicVolumeOverride = if (isOnlineRoomActive && !isOnlineMatchActive) 0.3f else null
    )

    Column(Modifier.fillMaxSize().background(Night950)) {
        when (tab) {
            HomeTab.OFFLINE -> {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    OfflineGameScreen(onBack = { tab = HomeTab.HOME }, playerName = profile?.displayName ?: "أنت")
                }
            }
            HomeTab.HOME -> {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    WolfCastleApprovedHome(
                        playerName = profile?.displayName ?: "لاعب القلعة",
                        onOnline = { tab = HomeTab.ROOMS },
                        onOffline = { tab = HomeTab.OFFLINE },
                        onRooms = { tab = HomeTab.ROOMS },
                        onFriends = { tab = HomeTab.FRIENDS },
                        onProfile = { tab = HomeTab.PROFILE }
                    )
                }
            }
            else -> {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 22.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("قلعة الذئب", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
                            Text(profile?.let { "مرحباً " + it.displayName } ?: "مرحباً بك في القلعة", color = TextSecondary, fontSize = 12.sp)
                        }
                        Surface(shape = RoundedCornerShape(16.dp), color = Violet.copy(alpha = .18f), border = BorderStroke(1.dp, Border.copy(alpha = .45f))) {
                            Text("🌙", modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp), color = TextPrimary, fontSize = 25.sp)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    if (profile == null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFF263640).copy(alpha = .55f),
                            border = BorderStroke(1.dp, Color(0xFF718995).copy(alpha = .45f))
                        ) {
                            Text("أنت الآن في وضع المعاينة؛ سجّل الدخول لاستخدام حسابك والغرف والأصدقاء.", modifier = Modifier.padding(12.dp), color = Color(0xFFD5E0E4), fontSize = 11.sp, textAlign = TextAlign.Center)
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                    when (tab) {
                        HomeTab.ROOMS -> RoomsScreen(
                            isAuthenticated = profile != null,
                            onMatchActiveChanged = { isOnlineMatchActive = it },
                            onRoomActiveChanged = { isOnlineRoomActive = it }
                        )
                        HomeTab.FRIENDS -> FriendsScreen(isAuthenticated = profile != null)
                        HomeTab.PROFILE -> ProfilePreview(profile, onProfileUpdated)
                        HomeTab.SETTINGS -> GameSettingsScreen()
                        else -> Unit
                    }
                }
            }
        }
        NavigationBar(containerColor = Color(0xFF0A0B15), contentColor = Color(0xFFF2E2B7)) {
            NavigationBarItem(selected = tab == HomeTab.HOME, onClick = { tab = HomeTab.HOME }, icon = { WolfCastleIcon(WolfIcon.HOME, Modifier.size(23.dp)) }, label = { Text("الرئيسية", fontSize = 10.sp) })
            NavigationBarItem(selected = tab == HomeTab.ROOMS, onClick = { tab = HomeTab.ROOMS }, icon = { WolfCastleIcon(WolfIcon.CASTLE, Modifier.size(23.dp)) }, label = { Text("الغرف", fontSize = 10.sp) })
            NavigationBarItem(selected = tab == HomeTab.FRIENDS, onClick = { tab = HomeTab.FRIENDS }, icon = { WolfCastleIcon(WolfIcon.FRIENDS, Modifier.size(23.dp)) }, label = { Text("الأصدقاء", fontSize = 10.sp) })
            NavigationBarItem(selected = tab == HomeTab.PROFILE, onClick = { tab = HomeTab.PROFILE }, icon = { WolfCastleIcon(WolfIcon.SHIELD, Modifier.size(23.dp)) }, label = { Text("ملفي", fontSize = 10.sp) })
            NavigationBarItem(selected = tab == HomeTab.SETTINGS, onClick = { tab = HomeTab.SETTINGS }, icon = { WolfCastleIcon(WolfIcon.SETTINGS, Modifier.size(23.dp)) }, label = { Text("الإعدادات", fontSize = 10.sp) })
        }
        TextButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) {
            Text(if (profile == null) "العودة إلى شاشة الدخول التجريبية" else "تسجيل الخروج", color = TextSecondary, fontSize = 11.sp)
        }
    }
}

@Composable
private fun GameSettingsScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("wolf_castle_settings", android.content.Context.MODE_PRIVATE) }
    var effectsVolume by remember { mutableFloatStateOf(prefs.getFloat("effects_volume", 0.8f)) }
    var musicVolume by remember { mutableFloatStateOf(prefs.getFloat("music_volume", 0.6f)) }
    var language by remember { mutableStateOf(prefs.getString("language", "ar") ?: "ar") }
    var languageMenu by remember { mutableStateOf(false) }

    Text("الإعدادات", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    Text("تحكم في تفضيلات اللعبة على هذا الجهاز.", color = TextSecondary, fontSize = 12.sp)
    Spacer(Modifier.height(18.dp))
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = Surface800, border = BorderStroke(1.dp, Border)) {
        Column(Modifier.padding(16.dp)) {
            Text("الصوت", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text("مستوى صوت المؤثرات", color = TextPrimary, fontSize = 13.sp)
            Slider(value = effectsVolume, onValueChange = { effectsVolume = it; prefs.edit().putFloat("effects_volume", it).apply() }, valueRange = 0f..1f)
            Text("${(effectsVolume * 100).toInt()}%", color = TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(10.dp))
            Text("مستوى صوت الموسيقى", color = TextPrimary, fontSize = 13.sp)
            Slider(value = musicVolume, onValueChange = { musicVolume = it; prefs.edit().putFloat("music_volume", it).apply() }, valueRange = 0f..1f)
            Text("${(musicVolume * 100).toInt()}%", color = TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(18.dp))
            Divider(color = Border.copy(alpha = .6f))
            Spacer(Modifier.height(14.dp))
            Text("اللغة", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { languageMenu = true }, modifier = Modifier.fillMaxWidth()) { Text(if (language == "ar") "العربية" else "English", color = TextPrimary) }
            DropdownMenu(expanded = languageMenu, onDismissRequest = { languageMenu = false }) {
                DropdownMenuItem(text = { Text("العربية") }, onClick = { language = "ar"; prefs.edit().putString("language", language).apply(); languageMenu = false })
                DropdownMenuItem(text = { Text("English") }, onClick = { language = "en"; prefs.edit().putString("language", language).apply(); languageMenu = false })
            }
            Spacer(Modifier.height(8.dp))
            Text("التفضيلات محفوظة محلياً. ربطها بتشغيل المؤثرات والموسيقى وتفعيل الترجمة الكاملة يتطلب استكمال محرك الصوت ونظام اللغات.", color = TextSecondary, fontSize = 10.sp)
        }
    }
}
@Composable
private fun WolfCastleIconShowcase() {
    val entries = listOf(
        WolfIcon.HOME to "الرئيسية",
        WolfIcon.CASTLE to "القلعة",
        WolfIcon.WOLVES to "الذئاب",
        WolfIcon.MOON to "القمر",
        WolfIcon.FOREST to "الغابة",
        WolfIcon.ROLES to "الأدوار",
        WolfIcon.STORE to "المتجر",
        WolfIcon.PROFILE to "الملف",
        WolfIcon.FRIENDS to "الأصدقاء",
        WolfIcon.TROPHY to "الإنجازات",
        WolfIcon.SETTINGS to "الإعدادات",
        WolfIcon.MIC to "الصوت",
        WolfIcon.CHAT to "الدردشة",
        WolfIcon.COIN to "العملات"
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = Surface800,
        border = BorderStroke(1.dp, Border)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("رموز عالم القلعة", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("حزمة أيقونات موحّدة مستوحاة من القلاع والذئاب والغابة الليلية", color = TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(14.dp))
            entries.chunked(4).forEach { rowEntries ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    rowEntries.forEach { (icon, label) ->
                        Column(
                            Modifier.weight(1f).background(Color(0xFF21323D), RoundedCornerShape(14.dp)).padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            WolfCastleIcon(icon, Modifier.size(42.dp))
                            Spacer(Modifier.height(7.dp))
                            Text(label, color = TextSecondary, fontSize = 10.sp)
                        }
                    }
                    repeat(4 - rowEntries.size) { Spacer(Modifier.weight(1f)) }
                }
                Spacer(Modifier.height(9.dp))
            }
        }
    }
}

@Composable
private fun HomeDashboard(message: String, setMessage: (String) -> Unit, openTab: (HomeTab) -> Unit, openOffline: () -> Unit) {
    Text("مرحباً بك في عالم الذئاب", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text("اختر طريقك في هذه الليلة.", color = TextSecondary, fontSize = 12.sp)
    Spacer(Modifier.height(14.dp))
    WolfCastleIconShowcase()
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = { openTab(HomeTab.ROOMS); setMessage("") },
            modifier = Modifier.weight(1f).height(58.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB98545))
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                WolfCastleIcon(WolfIcon.CASTLE, Modifier.size(22.dp))
                Text("ONLINE", fontWeight = FontWeight.ExtraBold, color = Color(0xFF171C1F))
            }
        }
        OutlinedButton(
            onClick = { setMessage(""); openOffline() },
            modifier = Modifier.weight(1f).height(58.dp),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, Color(0xFF91A8B2))
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                WolfCastleIcon(WolfIcon.WOLVES, Modifier.size(22.dp))
                Text("OFFLINE", fontWeight = FontWeight.Bold, color = TextPrimary)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    OutlinedButton(
        onClick = { openTab(HomeTab.FRIENDS); setMessage("") },
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(13.dp),
        border = BorderStroke(1.dp, Border)
    ) {
        WolfCastleIcon(WolfIcon.FRIENDS, Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text("إضافة أصدقاء", color = TextPrimary)
    }
    if (message.isNotBlank()) {
        Spacer(Modifier.height(10.dp))
        Text(message, color = Color(0xFFFFD38A), fontSize = 11.sp)
    }
    Spacer(Modifier.height(20.dp))
    SectionHeading("الغرف العامة", "عرض الغرف") { openTab(HomeTab.ROOMS) }
    Text("أنشئ غرفة أو انضم إلى لاعبين آخرين.", color = TextSecondary, fontSize = 12.sp)
    Spacer(Modifier.height(16.dp))
    SectionHeading("الأصدقاء", "قائمة الأصدقاء") { openTab(HomeTab.FRIENDS) }
    Text("ابحث عن أصدقائك باستخدام معرّف اللاعب.", color = TextSecondary, fontSize = 12.sp)
}

@Composable
private fun QuickAction(title: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier.height(82.dp), shape = RoundedCornerShape(17.dp), border = BorderStroke(1.dp, Border)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = title, tint = Color(0xFFDCE7EB), modifier = Modifier.size(23.dp))
            Text(title, color = TextPrimary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SectionHeading(title: String, action: String, onClick: () -> Unit) {
    val sectionIcon = when {
        title.contains("الغرف") -> WolfIcon.CASTLE
        title.contains("الأصدقاء") -> WolfIcon.FRIENDS
        title.contains("الإنجازات") -> WolfIcon.TROPHY
        title.contains("الملف") -> WolfIcon.PROFILE
        else -> WolfIcon.MOON
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WolfCastleIcon(sectionIcon, Modifier.size(22.dp))
            Text(title, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        TextButton(onClick = onClick, contentPadding = PaddingValues(0.dp)) {
            Text(action, color = Color(0xFFDCE7EB), fontSize = 11.sp)
        }
    }
}

@Composable
private fun PreviewRoomCard(name: String, details: String, status: String) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = Surface800, border = BorderStroke(1.dp, Border)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(modifier = Modifier.size(43.dp), shape = RoundedCornerShape(13.dp), color = Violet.copy(alpha = .18f)) {
                Box(contentAlignment = Alignment.Center) { Text("♜", color = Color(0xFFC8D7DD), fontSize = 22.sp) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(details, color = TextSecondary, fontSize = 10.sp)
            }
            Text(status, color = Color(0xFFFFD38A), fontSize = 9.sp)
        }
    }
}

@Composable
private fun RoomsScreen(
    isAuthenticated: Boolean,
    onMatchActiveChanged: (Boolean) -> Unit,
    onRoomActiveChanged: (Boolean) -> Unit
) {
    val repository = remember { WolfCastleSocialRepository() }
    val scope = rememberCoroutineScope()
    val diagnosticContext = LocalContext.current
    var rooms by remember { mutableStateOf<List<PublicRoom>>(emptyList()) }
    var roomName by remember { mutableStateOf("") }
    var createLocked by remember { mutableStateOf(false) }
    var createPassword by remember { mutableStateOf("") }
    var passwordRoom by remember { mutableStateOf<PublicRoom?>(null) }
    var joinPassword by remember { mutableStateOf("") }
    var activeRoom by remember { mutableStateOf<PublicRoom?>(null) }
    var isRoomHost by remember(activeRoom?.id) { mutableStateOf(false) }
    var lobbyMembers by remember { mutableStateOf<List<RoomMemberRow>>(emptyList()) }
    var lobbyProfiles by remember { mutableStateOf<Map<String, SocialPlayer>>(emptyMap()) }
    var roomFriends by remember { mutableStateOf<List<SocialPlayer>>(emptyList()) }
    var showInviteFriends by remember { mutableStateOf(false) }
    var incomingRoomInvites by remember { mutableStateOf<List<RoomInviteRow>>(emptyList()) }
    var inviteSenders by remember { mutableStateOf<Map<String, SocialPlayer>>(emptyMap()) }
    var lobbyBusy by remember { mutableStateOf(false) }
    var activeGameSessionId by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(activeGameSessionId != null) {
        onMatchActiveChanged(activeGameSessionId != null)
    }
    LaunchedEffect(activeRoom?.id) {
        onRoomActiveChanged(activeRoom != null)
    }
    DisposableEffect(Unit) {
        onDispose {
            onMatchActiveChanged(false)
            onRoomActiveChanged(false)
        }
    }

    suspend fun refresh() {
        loading = true
        try {
            rooms = repository.listPublicRooms()
            incomingRoomInvites = repository.loadIncomingRoomInvites()
            inviteSenders = repository.findPlayersByIds(incomingRoomInvites.map { it.senderId }).associateBy { it.id }
            notice = if (rooms.isEmpty() && incomingRoomInvites.isEmpty()) "لا توجد غرف عامة أو دعوات جديدة حالياً." else ""
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            notice = userFacingError(e)
        } finally { loading = false }
    }

    suspend fun join(room: PublicRoom, password: String? = null) {
        loading = true
        try {
            repository.joinRoom(room.id, password)
            activeRoom = room
            passwordRoom = null
            joinPassword = ""
            notice = ""
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            notice = userFacingError(e)
        } finally { loading = false }
    }

    LaunchedEffect(isAuthenticated) { if (isAuthenticated) refresh() }
    LaunchedEffect(activeRoom?.id) {
        val roomId = activeRoom?.id ?: return@LaunchedEffect
        // The room owner is immutable; read it once instead of querying /rooms on every poll.
        try {
            isRoomHost = repository.isRoomHost(roomId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            notice = userFacingError(error)
        }
        while (true) {
            try {
                // start_game creates one shared session for all room members.
                // Poll it from every device so non-host players leave the lobby too.
                val runningSessionId = repository.loadActiveGameSessionForRoom(roomId)
                if (runningSessionId != null) {
                    CrashDiagnostics.record(diagnosticContext, "LOBBY detected active game; roomId=$roomId sessionId=$runningSessionId")
                    activeGameSessionId = runningSessionId
                    return@LaunchedEffect
                }
                val members = repository.loadRoomMembers(roomId)
                lobbyMembers = members
                lobbyProfiles = repository.findPlayersByIds(members.map { it.userId }).associateBy { it.id }
                roomFriends = repository.loadFriends()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                notice = userFacingError(error)
            }
            delay(5000)
        }
    }
    Text("الغرف", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    Text("الغرف العامة التي تسمح للاعبين بالانضمام.", color = TextSecondary, fontSize = 12.sp)
    Spacer(Modifier.height(16.dp))
    if (!isAuthenticated) {
        EmptyState("استكشف الغرف بعد تسجيل الدخول", "سجّل الدخول لإنشاء غرفة أو استعراض الغرف العامة.")
        return
    }

    if (activeGameSessionId != null) {
        GameSessionScreen(
            sessionId = activeGameSessionId!!,
            onExit = { activeGameSessionId = null }
        )
        return
    }

    if (activeRoom != null) {
        val room = activeRoom!!
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = Surface800,
            border = BorderStroke(1.dp, Border)
        ) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.MeetingRoom, contentDescription = "الغرفة", tint = Color(0xFFDCE7EB), modifier = Modifier.size(42.dp))
                Spacer(Modifier.height(10.dp))
                Text(room.name, color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(if (room.hostName == "أنت") "أنت مضيف هذه الغرفة" else "المضيف: ${room.hostName}", color = TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))
                Text("أعضاء الغرفة", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("${lobbyMembers.count { it.isReady }} / ${lobbyMembers.size} جاهزون", color = TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showInviteFriends = true },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !lobbyBusy && lobbyMembers.size < room.maxPlayers
                ) { Text("دعوة صديق إلى الغرفة") }
                lobbyMembers.forEach { member ->
                    val player = lobbyProfiles[member.userId]
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(player?.avatarEmoji ?: "🐺", fontSize = 20.sp)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(player?.displayName ?: "لاعب", color = TextPrimary, fontSize = 12.sp)
                            Text("المقعد ${member.seatNo ?: "—"}", color = TextSecondary, fontSize = 10.sp)
                        }
                        Text(if (member.isReady) "جاهز" else "بانتظار الجاهزية",
                            color = if (member.isReady) Color(0xFFB7D4C1) else Color(0xFFFFD38A), fontSize = 10.sp)
                    }
                }
                val myLobbyMember = lobbyMembers.firstOrNull { it.userId == runCatching { repository.currentUserId() }.getOrDefault("") }
                if (isRoomHost) {
                    Spacer(Modifier.height(12.dp))
                    RoomRoleSetupPanel(room.id)
                    Spacer(Modifier.height(12.dp))
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        val nextReady = !(myLobbyMember?.isReady ?: false)
                        scope.launch {
                            lobbyBusy = true
                            try {
                                repository.setRoomReady(room.id, nextReady)
                                lobbyMembers = repository.loadRoomMembers(room.id)
                                notice = if (nextReady) "تم تسجيل جاهزيتك." else "تم إلغاء جاهزيتك."
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (e: Exception) {
                                notice = userFacingError(e)
                            } finally {
                                lobbyBusy = false
                            }
                        }
                    },
                    enabled = !lobbyBusy && myLobbyMember != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (myLobbyMember?.isReady == true) "إلغاء الجاهزية" else "أنا جاهز") }
                Spacer(Modifier.height(12.dp))
                LobbyVoiceControls(room.id)
                Spacer(Modifier.height(10.dp))
                if (isRoomHost) {
                    Button(
                        onClick = {
                            scope.launch {
                                loading = true
                                try {
                                    CrashDiagnostics.record(diagnosticContext, "START_GAME tapped; roomId=${room.id}")
                                    val startedSessionId = repository.startGame(room.id)
                                    CrashDiagnostics.record(diagnosticContext, "START_GAME RPC succeeded; sessionId=${startedSessionId}")
                                    activeGameSessionId = startedSessionId
                                    notice = ""
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (e: Exception) {
                                    CrashDiagnostics.record(diagnosticContext, "START_GAME failed: ${e::class.java.name}: ${e.message}")
                                    notice = userFacingError(e)
                                } finally {
                                    loading = false
                                }
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB98545))
                    ) {
                        Text(if (loading) "جارٍ بدء المباراة..." else "بدء المباراة")
                    }
                } else {
                    Text("بانتظار مالك الغرفة لبدء المباراة وإعداد الأدوار.", color = TextSecondary, fontSize = 11.sp)
                }
                if (notice.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(notice, color = Color(0xFFFFD38A), fontSize = 11.sp)
                }
                Text("معرّف الغرفة: ${room.id}", color = TextSecondary, fontSize = 10.sp, textAlign = TextAlign.Center)
                Text("${room.memberCount} / ${room.maxPlayers} لاعب", color = TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(18.dp))
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            loading = true
                            try {
                                repository.leaveRoom(room.id)
                                activeRoom = null
                                refresh()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (e: Exception) {
                                notice = userFacingError(e)
                            } finally {
                                loading = false
                            }
                        }
                    },
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("مغادرة الغرفة", color = TextPrimary) }
            }
        }
        if (showInviteFriends) {
            AlertDialog(
                onDismissRequest = { showInviteFriends = false },
                title = { Text("دعوة صديق") },
                text = {
                    Column {
                        if (roomFriends.isEmpty()) {
                            Text("لا توجد قائمة أصدقاء متاحة حالياً. أضف صديقاً أولاً.", color = TextSecondary)
                        } else {
                            roomFriends.forEach { friend ->
                                TextButton(
                                    onClick = {
                                        showInviteFriends = false
                                        scope.launch {
                                            lobbyBusy = true
                                            try {
                                                repository.sendRoomInvite(room.id, friend.id)
                                                notice = "تم إرسال دعوة إلى ${friend.displayName}. ستبقى صالحة لمدة 24 ساعة."
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (e: Exception) {
                                                notice = userFacingError(e)
                                            } finally {
                                                lobbyBusy = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("${friend.avatarEmoji}  ${friend.displayName}") }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showInviteFriends = false }) { Text("إغلاق") } }
            )
        }
        return
    }

    Button(
        onClick = { roomName = ""; createLocked = false; createPassword = ""; showCreate = true },
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = Violet)
    ) { Text("＋  إنشاء غرفة جديدة") }
    OutlinedButton(onClick = { scope.launch { refresh() } }, modifier = Modifier.fillMaxWidth(), enabled = !loading) {
        if (loading) CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
        else Text("تحديث قائمة الغرف", color = TextPrimary)
    }
    if (notice.isNotBlank()) {
        Spacer(Modifier.height(10.dp))
        Text(notice, color = Color(0xFFFFD38A), fontSize = 11.sp)
    }
    if (incomingRoomInvites.isNotEmpty()) {
        Text("دعوات الغرف الواردة", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        incomingRoomInvites.forEach { invite ->
            Surface(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                shape = RoundedCornerShape(14.dp),
                color = Surface800,
                border = BorderStroke(1.dp, Border)
            ) {
                Column(Modifier.padding(12.dp)) {
                    val senderName = inviteSenders[invite.senderId]?.displayName ?: "صديق"
                    Text("دعوة من $senderName", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Text("يمكنك دخول الغرفة بهذه الدعوة دون كلمة المرور.", color = TextSecondary, fontSize = 11.sp)
                    Button(
                        onClick = {
                            scope.launch {
                                loading = true
                                try {
                                    activeRoom = repository.acceptRoomInvite(invite.id)
                                    incomingRoomInvites = incomingRoomInvites.filterNot { it.id == invite.id }
                                    notice = "تم قبول الدعوة والانضمام إلى الغرفة."
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (e: Exception) {
                                    notice = userFacingError(e)
                                } finally {
                                    loading = false
                                }
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("قبول الدعوة والانضمام") }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    Text("الغرف العامة المتاحة", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    rooms.forEach { room ->
        Surface(
            Modifier.fillMaxWidth().padding(top = 9.dp),
            shape = RoundedCornerShape(16.dp),
            color = Surface800,
            border = BorderStroke(1.dp, Border)
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(room.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (room.isLocked) Icon(Icons.Outlined.Lock, contentDescription = "محمية بكلمة مرور", tint = Color(0xFFDCE7EB))
                }
                Text("المضيف: " + room.hostName, color = TextSecondary, fontSize = 10.sp)
                Text(room.memberCount.toString() + " / " + room.maxPlayers + " لاعب", color = TextSecondary, fontSize = 10.sp)
                if (room.status == "waiting") {
                    Button(
                        onClick = {
                            if (room.isLocked) {
                                passwordRoom = room
                                joinPassword = ""
                            } else {
                                scope.launch { join(room) }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Violet),
                        enabled = !loading && room.memberCount < room.maxPlayers
                    ) { Text(if (room.isLocked) "إدخال كلمة المرور والانضمام" else "انضم إلى الغرفة") }
                }
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("إنشاء غرفة جديدة") },
            text = {
                Column {
                    OutlinedTextField(
                        value = roomName,
                        onValueChange = { roomName = it.take(40) },
                        label = { Text("اسم الغرفة") },
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = createLocked, onCheckedChange = { createLocked = it })
                        Text("قفل الغرفة بكلمة مرور", color = TextPrimary)
                    }
                    if (createLocked) {
                        OutlinedTextField(
                            value = createPassword,
                            onValueChange = { createPassword = it.take(64) },
                            label = { Text("كلمة مرور الغرفة") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                        )
                        Text("لن يتمكن اللاعبون من الدخول دون كلمة المرور.", color = TextSecondary, fontSize = 10.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !loading && roomName.trim().length in 2..40 && (!createLocked || createPassword.length in 4..64),
                    onClick = {
                        scope.launch {
                            loading = true
                            CrashDiagnostics.record(diagnosticContext, "CREATE_ROOM tapped")
                            try {
                                CrashDiagnostics.record(diagnosticContext, "CREATE_ROOM rpc started")
                                val id = kotlinx.coroutines.withTimeout(30_000L) {
                                    repository.createRoom(
                                        roomName,
                                        password = if (createLocked) createPassword else null
                                    )
                                }
                                CrashDiagnostics.record(diagnosticContext, "CREATE_ROOM rpc completed")
                                // create_room_with_options already inserts the host into room_members.
                                activeRoom = PublicRoom(id, roomName.trim(), "أنت", 1, 12, "waiting", createLocked)
                                showCreate = false
                                notice = ""
                            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                                CrashDiagnostics.record(diagnosticContext, "CREATE_ROOM timed out after 30s")
                                notice = "استغرق إنشاء الغرفة وقتاً طويلاً ولم يصل رد من الخادم. حدّث قائمة الغرف قبل إعادة المحاولة."
                            } catch (cancelled: CancellationException) {
                                CrashDiagnostics.record(diagnosticContext, "CREATE_ROOM cancelled")
                                throw cancelled
                            } catch (e: Exception) {
                                CrashDiagnostics.record(diagnosticContext, "CREATE_ROOM failed: ${e::class.simpleName}: ${e.message}")
                                notice = userFacingError(e)
                            } finally {
                                loading = false
                            }
                        }
                    }
                ) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("جارٍ إنشاء الغرفة...")
                    } else {
                        Text("إنشاء ودخول الغرفة")
                    }
                }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("إلغاء") } }
        )
    }

    if (passwordRoom != null) {
        AlertDialog(
            onDismissRequest = { passwordRoom = null; joinPassword = "" },
            title = { Text("الغرفة محمية") },
            text = {
                OutlinedTextField(
                    value = joinPassword,
                    onValueChange = { joinPassword = it.take(64) },
                    label = { Text("كلمة مرور الغرفة") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
            },
            confirmButton = {
                TextButton(
                    enabled = joinPassword.isNotBlank() && !loading,
                    onClick = {
                        val room = passwordRoom ?: return@TextButton
                        scope.launch { join(room, joinPassword) }
                    }
                ) { Text("انضمام") }
            },
            dismissButton = { TextButton(onClick = { passwordRoom = null; joinPassword = "" }) { Text("إلغاء") } }
        )
    }
}

private fun userFacingError(error: Throwable): String {
    val raw = error.message.orEmpty()
    return when {
        raw.contains("لم يتم العثور على هذا المعرّف") ->
            "لم نعثر على هذا المعرّف. تأكد من نسخه كما يظهر في ملف اللاعب (WC-XXXXXXXX)."
        raw.contains("كلمة مرور الغرفة غير صحيحة") ->
            "كلمة مرور الغرفة غير صحيحة. تحقق منها وحاول مجدداً."
        raw.contains("الغرفة غير متاحة") ->
            "هذه الغرفة لم تعد متاحة أو بدأت المباراة بالفعل."
        raw.contains("الغرفة مكتملة") ->
            "اكتمل عدد لاعبي هذه الغرفة."
        raw.contains("هذه الغرفة خاصة") ->
            "هذه الغرفة خاصة وتحتاج إلى دعوة من المضيف."
        else -> {
            val safe = raw.substringBefore("\\nURL:")
                .substringBefore("\\nHeaders:")
                .substringBefore("URL:")
                .substringBefore("Headers:")
                .replace(Regex("Bearer\\s+[^\\s]+", RegexOption.IGNORE_CASE), "[محجوب]")
                .take(180)
            safe.ifBlank { "تعذر إكمال العملية. تحقق من الاتصال وحاول مجدداً." }
        }
    }
}

@Composable
private fun FriendsScreen(isAuthenticated: Boolean) {
    val repository = remember { WolfCastleSocialRepository() }
    val scope = rememberCoroutineScope()
    var playerId by remember { mutableStateOf("") }
    var friends by remember { mutableStateOf<List<SocialPlayer>>(emptyList()) }
    var requests by remember { mutableStateOf<List<FriendRequestRow>>(emptyList()) }
    var senders by remember { mutableStateOf<Map<String, SocialPlayer>>(emptyMap()) }
    var notice by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    suspend fun refresh() {
        loading = true
        try {
            friends = repository.loadFriends()
            requests = repository.loadIncomingFriendRequests()
            senders = repository.findPlayersByIds(requests.map { it.senderId }).associateBy { it.id }
            notice = ""
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            notice = userFacingError(e)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(isAuthenticated) { if (isAuthenticated) refresh() }
    Text("الأصدقاء", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    Text("أضف اللاعبين باستخدام معرّف Wolf Castle.", color = TextSecondary, fontSize = 12.sp)
    Spacer(Modifier.height(16.dp))
    if (!isAuthenticated) {
        EmptyState("الأصدقاء بانتظارك", "سجّل الدخول لإرسال طلبات الصداقة وإدارة قائمتك.")
        return
    }
    OutlinedTextField(
        value = playerId,
        onValueChange = { playerId = it.uppercase().take(24); notice = "" },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("معرّف اللاعب") },
        placeholder = { Text("مثال: WC-1234ABCD") },
        singleLine = true
    )
    Button(onClick = {
        scope.launch {
            try {
                repository.sendFriendRequest(playerId)
                playerId = ""
                notice = "تم إرسال طلب الصداقة."
                refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                notice = userFacingError(e)
            }
        }
    }, enabled = playerId.isNotBlank() && !loading, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Violet)) {
        Text("إرسال طلب صداقة")
    }
    OutlinedButton(onClick = { scope.launch { refresh() } }, modifier = Modifier.fillMaxWidth()) {
        if (loading) CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
        else Text("تحديث الأصدقاء والطلبات", color = TextPrimary)
    }
    if (notice.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
        Text(notice, color = Color(0xFFFFD38A), fontSize = 11.sp)
    }
    if (requests.isNotEmpty()) {
        Spacer(Modifier.height(18.dp))
        Text("طلبات الصداقة الواردة", color = TextPrimary, fontWeight = FontWeight.Bold)
        requests.forEach { request ->
            val sender = senders[request.senderId]
            Surface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(14.dp), color = Surface800, border = BorderStroke(1.dp, Border)) {
                Column(Modifier.padding(12.dp)) {
                    Text(sender?.displayName ?: "لاعب Wolf Castle", color = TextPrimary)
                    Text(sender?.playerId ?: request.senderId.take(8), color = TextSecondary, fontSize = 10.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                try {
                                    repository.respondToFriendRequest(request.id, true)
                                    refresh()
                                    notice = "تم قبول طلب الصداقة."
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (e: Exception) {
                                    notice = userFacingError(e)
                                }
                            }
                        }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Violet)) { Text("قبول") }
                        OutlinedButton(onClick = {
                            scope.launch {
                                try {
                                    repository.respondToFriendRequest(request.id, false)
                                    refresh()
                                    notice = "تم رفض طلب الصداقة."
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (e: Exception) {
                                    notice = userFacingError(e)
                                }
                            }
                        }, modifier = Modifier.weight(1f)) { Text("رفض", color = TextPrimary) }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(18.dp))
    Text("قائمة الأصدقاء", color = TextPrimary, fontWeight = FontWeight.Bold)
    if (friends.isEmpty()) {
        Spacer(Modifier.height(8.dp))
        EmptyState("لا يوجد أصدقاء بعد", "سيظهر أصدقاؤك هنا بعد قبول طلبات الصداقة.")
    } else {
        friends.forEach { friend ->
            Surface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(14.dp), color = Surface800, border = BorderStroke(1.dp, Border)) {
                Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(friend.avatarEmoji, fontSize = 25.sp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(friend.displayName, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(friend.playerId, color = TextSecondary, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfilePreview(
    initialProfile: PlayerProfile?,
    onProfileUpdated: (PlayerProfile) -> Unit
) {
    val scope = rememberCoroutineScope()
    var playerName by remember(initialProfile?.id, initialProfile?.displayName) { mutableStateOf(initialProfile?.displayName ?: "لاعب جديد") }
    var bio by remember(initialProfile?.id, initialProfile?.bio) { mutableStateOf(initialProfile?.bio ?: "أهلاً بك في عالمي!") }
    var avatarEmoji by remember(initialProfile?.id, initialProfile?.avatarEmoji) { mutableStateOf(initialProfile?.avatarEmoji ?: "🐺") }
    var selectedFrame by remember(initialProfile?.id, initialProfile?.avatarFrame) {
        mutableStateOf(if (initialProfile?.avatarFrame == "إطار أزرق" || initialProfile?.avatarFrame == "إطار فضي") "إطار فضي" else "إطار برونزي")
    }
    var selectedCover by remember(initialProfile?.id, initialProfile?.coverTheme) { mutableStateOf(initialProfile?.coverTheme ?: "قلعة الليل") }
    var selectedTitle by remember(initialProfile?.id, initialProfile?.playerTitle) { mutableStateOf(initialProfile?.playerTitle ?: "رحّالة جديد") }
    var status by remember { mutableStateOf("") }

    Text("ملفي الشخصي", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    Text("اصنع هويتك داخل القلعة", color = TextSecondary, fontSize = 12.sp)
    Spacer(Modifier.height(16.dp))
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = Surface800, border = BorderStroke(1.dp, Border)) {
        Column(Modifier.padding(18.dp)) {
            Box(Modifier.fillMaxWidth().height(148.dp)) {
                Image(
                    painter = painterResource(id = R.drawable.wolf_castle_profile_art),
                    contentDescription = "مشهد المحارب في قرية قلعة الذئب",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(Modifier.fillMaxSize().background(Color(0x44131E26)))
                Text(selectedCover, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp))
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(modifier = Modifier.size(76.dp), shape = RoundedCornerShape(25.dp), color = Violet.copy(alpha = .2f), border = BorderStroke(2.dp, if (selectedFrame == "هالة قمرية") Violet else Blue)) {
                    Box(contentAlignment = Alignment.Center) { Text(avatarEmoji, color = TextPrimary, fontSize = 34.sp, fontWeight = FontWeight.Bold) }
                }
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    Text(playerName, color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text("معرّف اللاعب: " + (initialProfile?.playerId ?: "معاينة"), color = TextSecondary, fontSize = 10.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("「$selectedTitle」", color = Color(0xFFDCE7EB), fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(bio, color = TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ProfileStat("المستوى", "1")
                ProfileStat("المباريات", "0")
                ProfileStat("الانتصارات", "0")
                ProfileStat("الخبرة", "0 XP")
            }
        }
    }

    Spacer(Modifier.height(20.dp))
    Text("تعديل الهوية", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    Spacer(Modifier.height(9.dp))
    Text("اسم اللاعب", color = TextSecondary, fontSize = 12.sp)
    OutlinedTextField(
        value = playerName, onValueChange = { playerName = it; status = "" },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        placeholder = { Text("اكتب اسمك") }, shape = RoundedCornerShape(13.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
            focusedBorderColor = Violet, unfocusedBorderColor = Border,
            focusedContainerColor = Night900, unfocusedContainerColor = Night900
        )
    )
    Spacer(Modifier.height(10.dp))
    Text("نبذة قصيرة", color = TextSecondary, fontSize = 12.sp)
    OutlinedTextField(
        value = bio, onValueChange = { if (it.length <= 90) bio = it; status = "" },
        modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 3,
        placeholder = { Text("اكتب نبذة عن نفسك") }, shape = RoundedCornerShape(13.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
            focusedBorderColor = Violet, unfocusedBorderColor = Border,
            focusedContainerColor = Night900, unfocusedContainerColor = Night900
        )
    )
    Spacer(Modifier.height(16.dp))
    ProfileChoiceSection("الصورة الرمزية", listOf("😀", "🐺", "🌙", "🦊", "🛡"), avatarEmoji) { avatarEmoji = it; status = "تم تغيير الصورة الرمزية." }
    Spacer(Modifier.height(13.dp))
    ProfileChoiceSection("إطار الصورة", listOf("إطار برونزي", "إطار فضي"), selectedFrame) { selectedFrame = it; status = "تم تغيير الإطار." }
    Spacer(Modifier.height(13.dp))
    ProfileChoiceSection("غلاف الملف", listOf("قلعة الليل", "الغابة الضبابية"), selectedCover) { selectedCover = it; status = "تم تغيير الغلاف." }
    Spacer(Modifier.height(13.dp))
    ProfileChoiceSection("اللقب", listOf("رحّالة جديد", "حارس القلعة", "صيّاد الظلال"), selectedTitle) { selectedTitle = it; status = "تم اختيار اللقب." }
    Spacer(Modifier.height(14.dp))
    Button(
        onClick = {
            if (initialProfile == null) {
                status = "هذه معاينة فقط. سجّل الدخول لحفظ الملف الشخصي."
            } else {
                scope.launch {
                    status = "جارٍ حفظ الملف الشخصي..."
                    try {
                        val storedFrame = selectedFrame
                        val updated = WolfCastleAuthRepository().updateProfile(playerName, bio, avatarEmoji, storedFrame, selectedCover, selectedTitle)
                        onProfileUpdated(updated)
                        status = "تم حفظ بيانات ملفك الشخصي في حسابك."
                    } catch (error: Exception) {
                        status = error.message?.take(180) ?: "تعذر حفظ الملف الشخصي."
                    }
                }
            }
        },
        modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Violet),
        shape = RoundedCornerShape(14.dp)
    ) { Text("حفظ الملف الشخصي") }
    if (status.isNotBlank()) {
        Spacer(Modifier.height(9.dp))
        Text(status, color = Color(0xFFFFD38A), fontSize = 11.sp)
    }
    Spacer(Modifier.height(16.dp))
    Text("الشارات والإنجازات", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AchievementTile("🌙", "أول ليلة", Modifier.weight(1f))
        AchievementTile("🛡", "حارس", Modifier.weight(1f))
        AchievementTile("★", "مستكشف", Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    Text("العناصر التجميلية لا تمنح أي أفضلية داخل المباراة.", color = TextSecondary, fontSize = 10.sp)
}

@Composable
private fun ProfileChoiceSection(heading: String, choices: List<String>, selected: String, onSelect: (String) -> Unit) {
    Text(heading, color = TextSecondary, fontSize = 12.sp)
    Spacer(Modifier.height(7.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        choices.forEach { choice ->
            FilterChip(
                selected = selected == choice, onClick = { onSelect(choice) },
                label = { Text(choice, fontSize = 10.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Violet.copy(alpha = .3f),
                    selectedLabelColor = TextPrimary, labelColor = TextSecondary
                )
            )
        }
    }
}

@Composable
private fun AchievementTile(symbol: String, title: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(14.dp), color = Surface800, border = BorderStroke(1.dp, Border)) {
        Column(Modifier.padding(vertical = 13.dp, horizontal = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(symbol, fontSize = 22.sp, color = Color(0xFFDCE7EB))
            Spacer(Modifier.height(5.dp))
            Text(title, color = TextSecondary, fontSize = 10.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ProfileStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(label, color = TextSecondary, fontSize = 10.sp)
    }
}

@Composable
private fun EmptyState(title: String, description: String) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = Surface800, border = BorderStroke(1.dp, Border)) {
        Column(Modifier.padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("♧", color = Color(0xFFDCE7EB), fontSize = 30.sp)
            Spacer(Modifier.height(8.dp))
            Text(title, color = TextPrimary, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Text(description, color = TextSecondary, fontSize = 11.sp, textAlign = TextAlign.Center)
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


private data class GameDeathReveal(
    val title: String,
    val playerIds: List<String>
)

@Composable
private fun GameSessionScreen(
    sessionId: String,
    onExit: () -> Unit
) {
    val repository = remember { WolfCastleSocialRepository() }
    val scope = rememberCoroutineScope()
    val diagnosticContext = LocalContext.current
    val myUserId = remember { runCatching { repository.currentUserId() }.getOrDefault("") }
    var game by remember(sessionId) { mutableStateOf<GameSessionState?>(null) }
    var roster by remember(sessionId) { mutableStateOf<List<SessionPlayerRow>>(emptyList()) }
    var gameEvents by remember(sessionId) { mutableStateOf<List<GameEventRow>>(emptyList()) }
    var playerProfiles by remember(sessionId) { mutableStateOf<Map<String, SocialPlayer>>(emptyMap()) }
    var myRole by remember(sessionId) { mutableStateOf<String?>(null) }
    var myRoleTargetId by remember(sessionId) { mutableStateOf<String?>(null) }
    var notice by remember(sessionId) { mutableStateOf("جارٍ تحميل حالة المباراة...") }
    var voteBusy by remember(sessionId) { mutableStateOf(false) }
    var votedTarget by remember(sessionId) { mutableStateOf<String?>(null) }
    var nightBusy by remember(sessionId) { mutableStateOf(false) }
    var nightTarget by remember(sessionId) { mutableStateOf<String?>(null) }
    var nightResult by remember(sessionId) { mutableStateOf<String?>(null) }
    var remainingSeconds by remember(sessionId) { mutableStateOf(0L) }
    var deathRevealToken by remember(sessionId) { mutableStateOf<String?>(null) }
    var pendingNightDeaths by remember(sessionId) { mutableStateOf<List<String>>(emptyList()) }
    var pendingVoteDeaths by remember(sessionId) { mutableStateOf<List<String>>(emptyList()) }
    var deathRevealQueue by remember(sessionId) { mutableStateOf<List<GameDeathReveal>>(emptyList()) }
    var gameResults by remember(sessionId) { mutableStateOf<GameResults?>(null) }
    var leaveBusy by remember(sessionId) { mutableStateOf(false) }
    // Serialize realtime and recovery refreshes so an older response cannot
    // overwrite a newer authoritative game snapshot.
    val snapshotMutex = remember(sessionId) { Mutex() }

    fun refreshDelayMillis(maxDelayMillis: Long): Long {
        val deadline = runCatching {
            game?.phaseEndsAt?.let {
                java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli()
            }
        }.getOrNull() ?: return maxDelayMillis
        val remaining = deadline - System.currentTimeMillis()
        // Wake at the deadline instead of waiting for the full recovery interval.
        // If the server blocks advancement (for example, a pending hunter action),
        // back off to a short retry rather than spinning.
        return if (remaining > 0L) remaining.coerceIn(1000L, maxDelayMillis) else 5000L
    }

    suspend fun refreshAuthoritativeSnapshot() = snapshotMutex.withLock {
        var diagnosticStage = "begin"
        try {
            CrashDiagnostics.record(diagnosticContext, "GAME_SCREEN refresh begin; sessionId=${sessionId}")
            val previousPhase = game?.phase
            val previousAliveIds = roster.filter { it.alive }.map { it.userId }.toSet()
            diagnosticStage = "load game_sessions"
            var freshGame = repository.loadGameSession(sessionId)
            val phaseDeadline = runCatching {
                freshGame.phaseEndsAt?.let {
                    java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli()
                }
            }.getOrNull()
            if (freshGame.phase != "finished" && phaseDeadline != null &&
                System.currentTimeMillis() >= phaseDeadline
            ) {
                // The server rechecks phase_ends_at under a row lock, so multiple
                // connected clients may safely attempt this transition.
                try {
                    repository.advancePhase(sessionId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A pending special action or another client may legitimately
                    // prevent this transition. The fresh read below remains authoritative.
                }
                // Read again because advance_phase may have changed the phase.
                freshGame = repository.loadGameSession(sessionId)
            }
            game = freshGame
            diagnosticStage = "load session_players"
            val freshRoster = repository.loadSessionPlayers(sessionId)
            val freshAliveIds = freshRoster.filter { it.alive }.map { it.userId }.toSet()
            val newlyDead = previousAliveIds - freshAliveIds
            if (newlyDead.isNotEmpty()) {
                when (previousPhase) {
                    "night" -> pendingNightDeaths = (pendingNightDeaths + newlyDead).distinct()
                    "vote" -> pendingVoteDeaths = (pendingVoteDeaths + newlyDead).distinct()
                }
                if (previousPhase in setOf("night", "vote")) {
                    deathRevealToken = "${freshGame.roundNo}:${newlyDead.sorted().joinToString(",")}"
                }
            }
            if (freshGame.phase in setOf("day", "finished") && pendingNightDeaths.isNotEmpty()) {
                deathRevealQueue = deathRevealQueue + GameDeathReveal("ضحايا الليل", pendingNightDeaths)
                pendingNightDeaths = emptyList()
            }
            if (freshGame.phase in setOf("night", "finished") && pendingVoteDeaths.isNotEmpty()) {
                deathRevealQueue = deathRevealQueue + GameDeathReveal("ضحايا التصويت", pendingVoteDeaths)
                pendingVoteDeaths = emptyList()
            }
            roster = freshRoster
            diagnosticStage = "load game_events"
            gameEvents = repository.loadGameEvents(sessionId)
            diagnosticStage = "load player profiles"
            playerProfiles = repository.findPlayersByIds(freshRoster.map { it.userId }).associateBy { it.id }
            diagnosticStage = "load private role"
            val roleData = repository.loadMyRole(sessionId)
            myRole = roleData?.get("role")?.toString()?.trim('"')
            myRoleTargetId = roleData?.get("target")?.toString()?.trim('"')
            if (freshGame.phase == "finished" && gameResults == null) {
                gameResults = repository.loadGameResults(sessionId)
            }
            diagnosticStage = "complete"
            CrashDiagnostics.record(diagnosticContext, "GAME_SCREEN refresh completed; phase=${freshGame.phase}; players=${freshRoster.size}")
            notice = ""
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            CrashDiagnostics.record(diagnosticContext, "GAME_SCREEN refresh failed at ${diagnosticStage}: ${e::class.java.name}: ${e.message}")
            notice = userFacingError(e)
        }
    }

    // Realtime notifications only invalidate the local view. Every refresh reads
    // the authoritative rows through RLS; private role data is never subscribed to.
    LaunchedEffect(sessionId) {
        val client = WolfCastleBackend.client
        val channel = client.channel("game-session-$sessionId")
        val gameChanges = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "game_sessions"
        }
        val playerChanges = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "session_players"
        }
        val eventChanges = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            table = "game_events"
        }
        try {
            launch {
                merge(gameChanges, playerChanges, eventChanges).collect {
                    refreshAuthoritativeSnapshot()
                }
            }
            channel.subscribe(blockUntilSubscribed = true)
            refreshAuthoritativeSnapshot()
            // Keep a recovery snapshot in case a device reconnects after missed events.
            // Refresh at the phase deadline rather than up to 20 seconds late.
            while (true) {
                delay(refreshDelayMillis(20000L))
                refreshAuthoritativeSnapshot()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            notice = "المزامنة الفورية غير متاحة حالياً؛ جارٍ استخدام التحديث الاحتياطي."
            while (true) {
                refreshAuthoritativeSnapshot()
                delay(refreshDelayMillis(5000L))
            }
        } finally {
            runCatching { client.realtime.removeChannel(channel) }
        }
    }

    val phase = game?.phase ?: "loading"
    LaunchedEffect(sessionId, phase) {
        if (phase != "finished") {
            while (true) {
                try {
                    repository.heartbeatGame(sessionId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    CrashDiagnostics.record(
                        diagnosticContext,
                        "GAME_SCREEN heartbeat failed: ${e::class.java.name}: ${e.message}"
                    )
                }
                delay(20_000L)
            }
        }
    }
    WolfCastleAudio(
        scene = when (phase) {
            "night" -> WolfCastleAudioScene.NIGHT
            "vote" -> WolfCastleAudioScene.VOTE
            else -> WolfCastleAudioScene.STOP
        },
        revealToken = deathRevealToken
    )
    LaunchedEffect(game?.phaseEndsAt, phase) {
        val deadline = runCatching {
            game?.phaseEndsAt?.let { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }
        }.getOrNull()
        if (deadline == null || phase == "finished") {
            remainingSeconds = 0
        } else {
            while (true) {
                remainingSeconds = ((deadline - System.currentTimeMillis()).coerceAtLeast(0L) + 999L) / 1000L
                if (remainingSeconds == 0L) break
                delay(1000)
            }
        }
    }
    LaunchedEffect(phase) {
        if (phase != "vote") votedTarget = null
        if (phase != "night") {
            nightTarget = null
            nightResult = null
        }
    }
    val phaseLabel = when (phase) {
        "day" -> "النهار — المناقشة"
        "vote" -> "التصويت"
        "night" -> "الليل"
        "finished" -> "انتهت المباراة"
        else -> "جارٍ تجهيز المباراة"
    }
    val roleLabels = mapOf(
        "werewolf" to "المستذئب",
        "seer" to "العرّاف",
        "doctor" to "الطبيب",
        "witch" to "الساحرة",
        "bodyguard" to "الحارس الشخصي",
        "hunter" to "الصياد",
        "mayor" to "العمدة",
        "priest" to "الكاهن",
        "medium" to "الوسيط",
        "little_girl" to "الفتاة الصغيرة",
        "cupid" to "كيوبيد",
        "jester" to "المهرج",
        "guardian_angel" to "الملاك الحارس",
        "serial_killer" to "القاتل المتسلسل",
        "arsonist" to "الحارق",
        "avenger" to "المنتقم",
        "tanner" to "الدباغ",
        "leader" to "القائد",
        "white_wolf" to "المستذئب الأبيض",
        "villager" to "القروي"
    )

    Column(
        // RoomsScreen already lives inside the parent screen scroll container.
        // Do not nest another verticalScroll here: Compose measures the child
        // with unbounded height and throws when the match screen is opened.
        Modifier.fillMaxWidth().padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("قلعة الذئب", color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("ساحة المباراة", color = TextSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(18.dp))
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = Surface800,
            border = BorderStroke(1.dp, Border)
        ) {
            Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("🔥", fontSize = 42.sp)
                Spacer(Modifier.height(8.dp))
                Text(phaseLabel, color = Color(0xFFE7D6B8), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("الجولة: ${game?.roundNo ?: "—"}", color = TextSecondary, fontSize = 12.sp)
                if (phase != "finished" && game?.phaseEndsAt != null) {
                    Spacer(Modifier.height(4.dp))
                    val minutesLeft = remainingSeconds / 60
                    val secondsLeft = remainingSeconds % 60
                    Text(
                        "الوقت المتبقي: %02d:%02d".format(minutesLeft, secondsLeft),
                        color = if (remainingSeconds <= 10) Color(0xFFFFB36B) else TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(14.dp))
                GameDiscussionVoiceControls(
                    sessionId = sessionId,
                    phase = phase,
                    isAlive = roster.firstOrNull { it.userId == myUserId }?.alive == true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                GameReactionPanel(sessionId = sessionId, myUserId = myUserId)
                if (notice.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(notice, color = Color(0xFFFFD38A), fontSize = 11.sp)
                }
            }
        }

        if (myRole != null) {
            Spacer(Modifier.height(14.dp))
            Surface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF263640),
                border = BorderStroke(1.dp, Color(0xFFB98545).copy(alpha = .7f))
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text("دورك السري", color = TextSecondary, fontSize = 11.sp)
                    Text(roleLabels[myRole] ?: "دور خاص", color = Color(0xFFE7D6B8), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (myRole == "guardian_angel" && myRoleTargetId != null) {
                        Text(
                            "الشخص المكلف بحمايته: " + (playerProfiles[myRoleTargetId]?.displayName ?: "اللاعب المحدد"),
                            color = Color(0xFFFFD38A), fontSize = 11.sp
                        )
                    }
                    Text("هذه المعلومة خاصة بك ولا تُعرض لبقية اللاعبين.", color = TextSecondary, fontSize = 10.sp)
                }
            }
        }

        RoleSpecialActions(
            sessionId = sessionId,
            role = myRole,
            phase = phase,
            roundNo = game?.roundNo ?: 1,
            players = roster,
            profiles = playerProfiles,
            onResult = { notice = it }
        )

        PendingRoleActionsPanel(
            sessionId = sessionId,
            phase = phase,
            players = roster,
            profiles = playerProfiles,
            onResult = { notice = it }
        )

        Spacer(Modifier.height(14.dp))
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = Surface800,
            border = BorderStroke(1.dp, Border)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("لاعبو المباراة", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("${roster.count { it.alive }} ناجون من أصل ${roster.size}", color = TextSecondary, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                roster.forEach { player ->
                    val profile = playerProfiles[player.userId]
                    val isMe = player.userId == myUserId
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(profile?.avatarEmoji ?: "🐺", fontSize = 22.sp)
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                (profile?.displayName ?: "لاعب") + if (isMe) " (أنت)" else "",
                                color = if (player.alive) TextPrimary else TextSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "المقعد ${player.seatNo} · " + if (player.alive) "على قيد الحياة" else "خرج من المباراة",
                                color = TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                        if (phase == "vote" && player.alive && !isMe) {
                            TextButton(
                                enabled = !voteBusy,
                                onClick = {
                                    voteBusy = true
                                    notice = ""
                                    scope.launch {
                                        try {
                                            repository.castVote(sessionId, player.userId)
                                            votedTarget = player.userId
                                            notice = "تم تسجيل صوتك."
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (e: Exception) {
                                            notice = userFacingError(e)
                                        } finally {
                                            voteBusy = false
                                        }
                                    }
                                }
                            ) { Text(if (votedTarget == player.userId) "صوتك" else if (votedTarget != null) "تغيير الصوت" else "صوّت", color = Color(0xFFE7D6B8), fontSize = 11.sp) }
                        }
                        val nightActionLabel = when (myRole) {
                            "werewolf" -> "هاجم"
                            "seer" -> "اكشف"
                            "doctor" -> "عالج"
                            "bodyguard" -> "احمِ"
                            "priest" -> "بارك"
                            "serial_killer" -> "اقتل"
                            "guardian_angel" -> "احمِ الشخص المكلف بحمايته"
                            else -> null
                        }
                        if (phase == "night" && nightActionLabel != null && player.alive &&
                            (!isMe || myRole == "doctor") &&
                            (myRole != "guardian_angel" || player.userId == myRoleTargetId)) {
                            TextButton(
                                enabled = !nightBusy,
                                onClick = {
                                    nightBusy = true
                                    notice = ""
                                    scope.launch {
                                        try {
                                            repository.submitNightAction(sessionId, player.userId)
                                            nightTarget = player.userId
                                            nightResult = if (myRole == "seer") {
                                                val inspectedRole = repository.loadSeerInspectedRole(sessionId, player.userId)
                                                "نتيجة الكشف: دور هذا اللاعب هو ${roleLabels[inspectedRole] ?: inspectedRole}."
                                            } else null
                                            notice = "تم إرسال الإجراء الليلي."
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (e: Exception) {
                                            notice = userFacingError(e)
                                        } finally {
                                            nightBusy = false
                                        }
                                    }
                                }
                            ) {
                                Text(
                                    if (nightTarget == player.userId) "تم الاختيار" else nightActionLabel,
                                    color = Color(0xFFE7D6B8),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                    if (player != roster.lastOrNull()) Divider(color = Border.copy(alpha = .45f))
                }
                if (phase == "vote" && votedTarget != null) {
                    Spacer(Modifier.height(8.dp))
                    Text("تم تسجيل اختيارك. يمكنك تغييره قبل انتهاء التصويت.", color = Color(0xFFB7D4C1), fontSize = 11.sp)
                }
                if (phase == "night" && nightTarget != null) {
                    Spacer(Modifier.height(8.dp))
                    Text("تم إرسال إجراء الليل. قد تتمكن من تغييره قبل انتهاء المرحلة.", color = Color(0xFFB7D4C1), fontSize = 11.sp)
                    if (nightResult != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(nightResult!!, color = Color(0xFFE7D6B8), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (roster.isEmpty()) {
                    Text("لم تصل قائمة اللاعبين بعد.", color = TextSecondary, fontSize = 11.sp)
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = Surface800,
            border = BorderStroke(1.dp, Border)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("سجل أحداث المباراة", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("آخر الأحداث المسجلة في هذه المباراة", color = TextSecondary, fontSize = 10.sp)
                Spacer(Modifier.height(8.dp))
                if (gameEvents.isEmpty()) {
                    Text("لا توجد أحداث مسجلة بعد.", color = TextSecondary, fontSize = 11.sp)
                } else {
                    gameEvents.filterNot { it.kind == "protect" }.take(12).forEach { event ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Text("الجولة ${event.roundNo} · ${event.kind}", color = Color(0xFFE7D6B8), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Text(event.message, color = TextPrimary, fontSize = 12.sp)
                        }
                        if (event != gameEvents.filterNot { it.kind == "protect" }.take(12).lastOrNull()) Divider(color = Border.copy(alpha = .4f))
                    }
                }
            }
        }

        if (phase == "finished" && gameResults != null) {
            Spacer(Modifier.height(14.dp))
            Surface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF263640),
                border = BorderStroke(1.dp, Color(0xFFD5AD58))
            ) {
                Column(Modifier.padding(16.dp)) {
                    val winnerText = when (gameResults?.winner) {
                        "wolves" -> "فاز فريق المستذئبين"
                        "villagers" -> "فاز فريق القرويين"
                        "lovers" -> "فاز العاشقان"
                        "jester" -> "فاز المهرج"
                        "tanner" -> "فاز الدباغ"
                        "white_wolf" -> "فاز المستذئب الأبيض"
                        "serial_killer" -> "فاز القاتل المتسلسل"
                        "arsonist" -> "فاز الحارق"
                        else -> "انتهت المباراة"
                    }
                    Text("🏆  نتيجة المباراة", color = Color(0xFFFFD38A), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(6.dp))
                    Text(winnerText, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(14.dp))
                    Text("أدوار اللاعبين", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    gameResults!!.players.sortedBy { it.seatNo }.forEach { resultPlayer ->
                        val roleName = roleLabels[resultPlayer.roleKey] ?: resultPlayer.roleKey
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("•", color = Color(0xFFFFD38A))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(resultPlayer.displayName, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(roleName, color = Color(0xFFFFD38A), fontSize = 12.sp)
                            }
                            Text(if (resultPlayer.alive) "ناجٍ" else "خرج", color = TextSecondary, fontSize = 10.sp)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        OutlinedButton(
            enabled = !leaveBusy,
            onClick = {
                if (!leaveBusy) {
                    leaveBusy = true
                    scope.launch {
                        try {
                            repository.leaveGame(sessionId)
                            leaveBusy = false
                            onExit()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            leaveBusy = false
                            notice = userFacingError(e)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (leaveBusy) "جارٍ مغادرة المباراة..." else "مغادرة المباراة", color = TextPrimary)
        }
        deathRevealQueue.firstOrNull()?.let { reveal ->
            AlertDialog(
                onDismissRequest = { deathRevealQueue = deathRevealQueue.drop(1) },
                title = { Text(reveal.title, color = Color(0xFFFFD38A), fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text(if (reveal.playerIds.isEmpty()) "لم يسقط أي لاعب." else "اللاعبون الذين خرجوا من المباراة:", color = TextSecondary)
                        reveal.playerIds.forEach { id ->
                            Text(
                                playerProfiles[id]?.displayName ?: "لاعب",
                                color = TextPrimary,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { deathRevealQueue = deathRevealQueue.drop(1) }) { Text("متابعة") }
                }
            )
        }
    }
}
