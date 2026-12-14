package com.sapogames.wolfcastle.offline

import kotlinx.serialization.Serializable

@Serializable
enum class OfflineFaction { VILLAGE, WOLVES, NEUTRAL }

@Serializable
enum class OfflineRole(val faction: OfflineFaction) {
    VILLAGER(OfflineFaction.VILLAGE),
    SEER(OfflineFaction.VILLAGE),
    DOCTOR(OfflineFaction.VILLAGE),
    BODYGUARD(OfflineFaction.VILLAGE),
    HUNTER(OfflineFaction.VILLAGE),
    WEREWOLF(OfflineFaction.WOLVES),
    WHITE_WOLF(OfflineFaction.NEUTRAL)
}
