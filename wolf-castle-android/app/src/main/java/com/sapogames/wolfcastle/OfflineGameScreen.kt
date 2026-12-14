package com.sapogames.wolfcastle

import androidx.compose.runtime.Composable

@Composable
internal fun OfflineGameScreen(onBack: () -> Unit, playerName: String = "أنت") {
    OfflinePassAndPlayScreen(onBack = onBack, playerName = playerName)
}
