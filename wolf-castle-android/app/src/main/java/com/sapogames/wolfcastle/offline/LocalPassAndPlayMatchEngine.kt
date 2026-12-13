package com.sapogames.wolfcastle.offline

import kotlinx.serialization.Serializable

@Serializable
enum class LocalMatchPhase { NIGHT, DAY, VOTE, FINISHED }

@Serializable
data class LocalMatchState(
    val players: List<PassAndPlayPlayer>,
    val phase: LocalMatchPhase = LocalMatchPhase.NIGHT,
    val day: Int = 1,
    val nightActions: Map<String, String> = emptyMap(),
    val protectedIds: Set<String> = emptySet(),
    val votes: Map<String, String> = emptyMap(),
    val winner: OfflineFaction? = null,
    val log: List<String> = emptyList()
) {
    val livingPlayers get() = players.filter { it.isAlive }
}

@Serializable
data class LocalMatchPlayer(
    val id: String,
    val name: String,
    val role: OfflineRole,
    val isAlive: Boolean = true
)

@Serializable
data class PassAndPlayPlayer(
    val id: String,
    val name: String,
    val role: OfflineRole,
    val isAlive: Boolean = true
)

class LocalPassAndPlayMatchEngine {
    fun start(players: List<PassAndPlayPlayer>): LocalMatchState {
        require(players.size in 6..16)
        require(players.map { it.id }.toSet().size == players.size)
        require(players.all { it.name.isNotBlank() })
        return LocalMatchState(players = players, log = listOf("بدأت المباراة."))
    }

    fun submitNightAction(state: LocalMatchState, actorId: String, targetId: String): LocalMatchState {
        check(state.phase == LocalMatchPhase.NIGHT && state.winner == null)
        val actor = state.livingPlayers.firstOrNull { it.id == actorId } ?: error("اللاعب غير حي أو غير موجود")
        val target = state.livingPlayers.firstOrNull { it.id == targetId } ?: error("الهدف غير صالح")
        require(actor.id != target.id) { "لا يمكنك اختيار نفسك" }
        require(actor.role in setOf(OfflineRole.WEREWOLF, OfflineRole.SEER, OfflineRole.DOCTOR, OfflineRole.BODYGUARD)) {
            "هذا الدور لا يملك فعلاً ليلياً."
        }
        require(actor.id !in state.nightActions && actor.id !in state.protectedIds) { "نفذت فعلك الليلي بالفعل." }
        when (actor.role) {
            OfflineRole.WEREWOLF -> require(target.role !in setOf(OfflineRole.WEREWOLF, OfflineRole.WHITE_WOLF)) {
                "لا يمكن للذئب استهداف عضو من القطيع."
            }
            OfflineRole.DOCTOR, OfflineRole.BODYGUARD -> Unit
            OfflineRole.SEER -> Unit
            else -> Unit
        }
        return when (actor.role) {
            OfflineRole.DOCTOR, OfflineRole.BODYGUARD ->
                state.copy(protectedIds = state.protectedIds + targetId, log = state.log + "تم تسجيل الحماية.")
            else -> state.copy(nightActions = state.nightActions + (actorId to targetId),
                log = state.log + "تم تسجيل الفعل الليلي.")
        }
    }

    fun resolveNight(state: LocalMatchState): LocalMatchState {
        check(state.phase == LocalMatchPhase.NIGHT && state.winner == null)
        val wolves = state.livingPlayers.filter { it.role == OfflineRole.WEREWOLF }
        check(wolves.all { it.id in state.nightActions }) { "يجب أن ينهي جميع الذئاب اختيارهم الليلي." }
        val counts = state.nightActions.filterKeys { id -> wolves.any { it.id == id } }
            .values.groupingBy { it }.eachCount()
        val top = counts.values.maxOrNull()
        val leaders = counts.filterValues { it == top }.keys
        val victimId = leaders.singleOrNull()?.takeUnless { it in state.protectedIds }
        val players = state.players.map { if (it.id == victimId) it.copy(isAlive = false) else it }
        val winner = winner(players)
        return state.copy(players = players, phase = if (winner == null) LocalMatchPhase.DAY else LocalMatchPhase.FINISHED,
            nightActions = emptyMap(), protectedIds = emptySet(), votes = emptyMap(), winner = winner,
            log = state.log + (victimId?.let { id -> "${state.players.first { it.id == id }.name} خرج خلال الليل." }
                ?: "انتهى الليل دون خروج لاعب."))
    }

    fun beginVoting(state: LocalMatchState): LocalMatchState {
        check(state.phase == LocalMatchPhase.DAY && state.winner == null)
        return state.copy(phase = LocalMatchPhase.VOTE, log = state.log + "بدأ التصويت.")
    }

    fun submitVote(state: LocalMatchState, voterId: String, targetId: String): LocalMatchState {
        check(state.phase == LocalMatchPhase.VOTE && state.winner == null)
        require(state.livingPlayers.any { it.id == voterId }) { "المصوّت غير حي أو غير موجود" }
        require(state.livingPlayers.any { it.id == targetId }) { "الهدف غير صالح" }
        require(voterId != targetId) { "لا يمكنك التصويت ضد نفسك" }
        require(voterId !in state.votes) { "لقد صوت بالفعل." }
        return state.copy(votes = state.votes + (voterId to targetId))
    }

    fun resolveVote(state: LocalMatchState): LocalMatchState {
        check(state.phase == LocalMatchPhase.VOTE && state.winner == null)
        check(state.livingPlayers.all { it.id in state.votes }) { "ينبغي أن يصوت جميع اللاعبين الأحياء." }
        val counts = state.votes.values.groupingBy { it }.eachCount()
        val max = counts.values.maxOrNull()
        val leaders = counts.filterValues { it == max }.keys
        val eliminated = leaders.singleOrNull()
        val players = state.players.map { if (it.id == eliminated) it.copy(isAlive = false) else it }
        val winner = winner(players)
        return state.copy(players = players, phase = if (winner == null) LocalMatchPhase.NIGHT else LocalMatchPhase.FINISHED,
            day = if (winner == null) state.day + 1 else state.day, votes = emptyMap(), winner = winner,
            log = state.log + (eliminated?.let { id -> "${state.players.first { it.id == id }.name} خرج بالتصويت." }
                ?: "تعادل التصويت؛ لم يخرج أحد."))
    }

    private fun winner(players: List<PassAndPlayPlayer>): OfflineFaction? {
        val alive = players.filter { it.isAlive }
        if (alive.isEmpty()) return null
        val wolves = alive.count { it.role == OfflineRole.WEREWOLF }
        val white = alive.count { it.role == OfflineRole.WHITE_WOLF }
        val village = alive.count { it.role.faction == OfflineFaction.VILLAGE }
        return when {
            wolves == 0 && white == 0 -> OfflineFaction.VILLAGE
            white == 0 && wolves >= village -> OfflineFaction.WOLVES
            alive.size == 1 && white == 1 -> OfflineFaction.NEUTRAL
            else -> null
        }
    }
}
