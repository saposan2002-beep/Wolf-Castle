package com.sapogames.wolfcastle.offline

import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
data class PassAndPlayPlayer(val id: String, val name: String, val role: OfflineRole, val isAlive: Boolean = true)

@Serializable
data class PassAndPlayState(
    val players: List<PassAndPlayPlayer>,
    val currentPlayerIndex: Int = 0,
    val roleVisible: Boolean = false,
    val distributionComplete: Boolean = false
) {
    val currentPlayer: PassAndPlayPlayer?
        get() = players.getOrNull(currentPlayerIndex)

    /** A role is exposed only after the current player explicitly reveals it. */
    val visibleRole: OfflineRole?
        get() = if (roleVisible && !distributionComplete) currentPlayer?.role else null
}

/** Private role handoff foundation for local, human-only pass-and-play games. */
class PassAndPlayEngine(private val random: Random = Random.Default) {
    fun newSession(playerNames: List<String>): PassAndPlayState {
        require(playerNames.size in 6..16) { "يجب أن يكون عدد اللاعبين بين 6 و16." }
        require(playerNames.all { it.isNotBlank() }) { "أدخل اسماً لكل لاعب." }
        require(playerNames.map { it.trim().lowercase() }.toSet().size == playerNames.size) {
            "يجب أن تكون أسماء اللاعبين مختلفة."
        }

        val count = playerNames.size
        val wolfCount = (count / 4).coerceAtLeast(1)
        val roles = buildList {
            repeat(wolfCount) { add(OfflineRole.WEREWOLF) }
            add(OfflineRole.SEER)
            add(OfflineRole.DOCTOR)
            if (count >= 8) add(OfflineRole.HUNTER)
            if (count >= 10) add(OfflineRole.BODYGUARD)
            while (size < count) add(OfflineRole.VILLAGER)
        }.shuffled(random)

        return PassAndPlayState(
            players = playerNames.mapIndexed { index, name ->
                PassAndPlayPlayer("local_$index", name.trim(), roles[index])
            }
        )
    }

    fun revealCurrentRole(state: PassAndPlayState): PassAndPlayState {
        check(!state.distributionComplete) { "تم توزيع الأدوار بالفعل." }
        check(!state.roleVisible) { "الدور ظاهر بالفعل." }
        check(state.currentPlayer != null) { "لا يوجد لاعب حالي." }
        return state.copy(roleVisible = true)
    }

    /** Conceals the current role before handing the device to the next player. */
    fun concealAndPass(state: PassAndPlayState): PassAndPlayState {
        check(!state.distributionComplete) { "تم توزيع الأدوار بالفعل." }
        check(state.roleVisible) { "يجب على اللاعب مشاهدة دوره قبل تمرير الهاتف." }
        val nextIndex = state.currentPlayerIndex + 1
        return if (nextIndex >= state.players.size) {
            state.copy(
                currentPlayerIndex = state.players.size,
                roleVisible = false,
                distributionComplete = true
            )
        } else {
            state.copy(currentPlayerIndex = nextIndex, roleVisible = false)
        }
    }
}
