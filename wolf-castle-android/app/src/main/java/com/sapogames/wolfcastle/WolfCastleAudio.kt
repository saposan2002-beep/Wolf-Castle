package com.sapogames.wolfcastle

import android.media.MediaPlayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

internal enum class WolfCastleAudioScene { STOP, LOBBY, NIGHT, VOTE }

/**
 * Maintains one player only: phase loops replace each other and death reveals
 * are one-shot events. Raw resource names: lobby_music, night_drone,
 * vote_bell, and death_reveal.
 */
@Composable
internal fun WolfCastleAudio(
    scene: WolfCastleAudioScene,
    revealToken: String? = null,
    musicVolumeOverride: Float? = null
) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("wolf_castle_settings", android.content.Context.MODE_PRIVATE)
    }
    var musicVolume by remember(preferences) {
        mutableFloatStateOf(preferences.getFloat("music_volume", 0.6f).coerceIn(0f, 1f))
    }
    var effectsVolume by remember(preferences) {
        mutableFloatStateOf(preferences.getFloat("effects_volume", 0.8f).coerceIn(0f, 1f))
    }
    val effectiveMusicVolume = (musicVolumeOverride ?: musicVolume).coerceIn(0f, 1f)
    val playerState = remember { mutableStateOf<MediaPlayer?>(null) }
    var playerUsesEffectsVolume by remember { mutableStateOf(false) }
    var playedRevealToken by remember { mutableStateOf<String?>(null) }

    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            when (key) {
                "music_volume" -> musicVolume = (prefs?.getFloat(key, 0.6f) ?: 0.6f).coerceIn(0f, 1f)
                "effects_volume" -> effectsVolume = (prefs?.getFloat(key, 0.8f) ?: 0.8f).coerceIn(0f, 1f)
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    LaunchedEffect(scene, revealToken) {
        val playReveal = revealToken != null && revealToken != playedRevealToken
        if (playReveal) playedRevealToken = revealToken
        val resourceName = if (playReveal) "death_reveal" else when (scene) {
            WolfCastleAudioScene.LOBBY -> "lobby_music"
            WolfCastleAudioScene.NIGHT -> "night_drone"
            WolfCastleAudioScene.VOTE -> "vote_bell"
            WolfCastleAudioScene.STOP -> null
        }

        playerState.value?.let { old ->
            runCatching { old.setOnCompletionListener(null) }
            runCatching { old.stop() }
            runCatching { old.release() }
        }
        playerState.value = null
        if (resourceName == null) return@LaunchedEffect

        val resourceId = context.resources.getIdentifier(resourceName, "raw", context.packageName)
        if (resourceId == 0) return@LaunchedEffect
        val player = MediaPlayer.create(context, resourceId) ?: return@LaunchedEffect
        val usesEffects = playReveal || scene == WolfCastleAudioScene.VOTE
        val volume = if (usesEffects) effectsVolume else effectiveMusicVolume
        player.isLooping = !playReveal
        player.setVolume(volume, volume)
        if (playReveal) {
            player.setOnCompletionListener { completed ->
                runCatching { completed.release() }
                if (playerState.value === completed) playerState.value = null
            }
        }
        playerState.value = player
        playerUsesEffectsVolume = usesEffects
        player.start()
    }

    LaunchedEffect(effectiveMusicVolume, effectsVolume) {
        playerState.value?.let { player ->
            val volume = if (playerUsesEffectsVolume) effectsVolume else effectiveMusicVolume
            runCatching { player.setVolume(volume, volume) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            playerState.value?.let { player ->
                runCatching { player.setOnCompletionListener(null) }
                runCatching { player.stop() }
                runCatching { player.release() }
            }
            playerState.value = null
        }
    }
}
