package com.sapogames.wolfcastle

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val CastleInk = Color(0xFF080914)
private val CastleGold = Color(0xFFD8B65F)
private val CastleCream = Color(0xFFF2E2B7)
private val CastleMuted = Color(0xFFB7AFC4)
private val CastlePanel = Color(0xD9161425)

@Composable
internal fun WolfCastleApprovedHome(
    playerName: String,
    onOnline: () -> Unit,
    onOffline: () -> Unit,
    onRooms: () -> Unit,
    onFriends: () -> Unit,
    onProfile: () -> Unit
) {
    Box(Modifier.fillMaxSize().background(CastleInk)) {
        Image(
            painter = painterResource(R.drawable.wolf_castle_home_art),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color(0x55050712),
                    .34f to Color(0x66070917),
                    .72f to Color(0xF0080914),
                    1f to CastleInk
                )
            )
        )
        Column(
            Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onProfile,
                    shape = RoundedCornerShape(30.dp),
                    color = Color(0x990B0B18),
                    border = BorderStroke(1.dp, CastleGold.copy(alpha = .35f))
                ) {
                    Row(
                        Modifier.padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Surface(shape = CircleShape, color = Color(0xFF392A55), border = BorderStroke(1.dp, CastleGold.copy(alpha = .5f))) {
                            Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.Person, contentDescription = null, tint = CastleCream, modifier = Modifier.size(18.dp))
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(playerName.ifBlank { "لاعب القلعة" }, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text("ملف اللاعب", color = CastleMuted, fontSize = 9.sp)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = RoundedCornerShape(30.dp), color = Color(0x99070F13), border = BorderStroke(1.dp, Color(0x5534D399))) {
                        Row(Modifier.padding(horizontal = 11.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(6.dp).background(Color(0xFF34D399), CircleShape))
                            Text("متصل", color = Color(0xFF8DE8C3), fontSize = 9.sp)
                        }
                    }
                    Surface(
                        onClick = onProfile,
                        shape = CircleShape,
                        color = Color(0x99080712),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = .14f))
                    ) {
                        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Settings, contentDescription = "الإعدادات", tint = CastleGold, modifier = Modifier.size(17.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(42.dp))
            Text("لعبة الخداع الاجتماعي", color = CastleGold, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
            Spacer(Modifier.height(8.dp))
            Icon(Icons.Outlined.Shield, contentDescription = null, tint = CastleGold, modifier = Modifier.size(48.dp))
            Text("قلعة الذئب", color = CastleCream, fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            Text("W O L F   C A S T L E", color = Color(0xFFB69ACF), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)

            Spacer(Modifier.weight(1f))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = CastlePanel,
                border = BorderStroke(1.dp, CastleGold.copy(alpha = .25f))
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFF272137), border = BorderStroke(1.dp, CastleGold.copy(alpha = .28f))) {
                        Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                            Text("☾", color = CastleGold, fontSize = 25.sp)
                        }
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text("القلعة تنتظر قرارك", color = CastleCream, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("اختر حلفاءك، واكشف من يختبئ في الظلام.", color = CastleMuted, fontSize = 9.sp, textAlign = TextAlign.End)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onOnline,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CastleGold, contentColor = Color(0xFF191307))
            ) {
                Icon(Icons.Outlined.Wifi, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.size(8.dp))
                Text("اللعب أونلاين", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onOffline,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, CastleGold.copy(alpha = .48f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CastleCream)
            ) {
                Icon(Icons.Outlined.Groups, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.size(8.dp))
                Text("اللعب الجماعي أوفلاين", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onFriends,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = .14f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CastleCream)
                ) {
                    Icon(Icons.Outlined.Groups, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("الأصدقاء", fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = onRooms,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = .14f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CastleCream)
                ) {
                    Icon(Icons.Outlined.MeetingRoom, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("الغرف", fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}
