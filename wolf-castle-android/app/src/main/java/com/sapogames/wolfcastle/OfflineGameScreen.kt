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
    Column(
        Modifier.fillMaxSize().background(Color(0xFF131E26)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("اللعب دون إنترنت", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = onBack) { Text("رجوع", color = Color(0xFFE7D6B8)) }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF172630)),
            border = BorderStroke(1.dp, Color(0xFF5A5145)),
            shape = RoundedCornerShape(16.dp),
            onClick = { }
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("عدة لاعبين على هاتف واحد", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    "جميع المشاركين لاعبون حقيقيون. يمرّر اللاعبون الهاتف لإظهار أدوارهم السرية وتنفيذ أفعال الليل والتصويت.",
                    color = Color(0xFFB0C0C7), fontSize = 13.sp
                )
            }
        }
        OfflinePassAndPlayScreen(onBack = onBack)
    }
}
