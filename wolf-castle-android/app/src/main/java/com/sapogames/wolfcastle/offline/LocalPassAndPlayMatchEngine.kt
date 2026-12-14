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
    val nightActionActors: Set<String> = emptySet(),
    val protectedIds: Set<String> = emptySet(),
    val votes: Map<String, String> = emptyMap(),
    val pendingHunterId: String? = null,
    val winner: OfflineFaction? = null,
    val log: List<String> = emptyList()
) {
    val livingPlayers get() = players.filter { it.isAlive }
    val nextNightPlayer: PassAndPlayPlayer?
        get() = livingPlayers.firstOrNull { it.id !in nightActionActors }
    val nextVoter: PassAndPlayPlayer?
        get() = livingPlayers.firstOrNull { it.id !in votes }
}

class LocalPassAndPlayMatchEngine {
    fun start(players: List<PassAndPlayPlayer>): LocalMatchState {
        require(players.size in 6..16) { "يجب أن يكون عدد اللاعبين بين 6 و16." }
        require(players.map { it.id }.toSet().size == players.size) { "معرّفات اللاعبين يجب أن تكون فريدة." }
        require(players.all { it.name.isNotBlank() }) { "اسم كل لاعب مطلوب." }
        require(players.count { it.role == OfflineRole.WEREWOLF } >= 1) { "يجب أن يوجد ذئب واحد على الأقل." }
        return LocalMatchState(players = players, log = listOf("بدأت المباراة. حلّ الليل الأول."))
    }

    fun submitNightAction(state: LocalMatchState, actorId: String, targetId: String): LocalMatchState {
        check(state.phase == LocalMatchPhase.NIGHT && state.winner == null)
        check(state.pendingHunterId == null) { "يجب حل فعل الصياد أولاً." }
        val actor = state.livingPlayers.firstOrNull { it.id == actorId } ?: error("اللاعب غير حي أو غير موجود")
        val target = state.livingPlayers.firstOrNull { it.id == targetId } ?: error("الهدف غير صالح")
        require(actor.id != target.id) { "لا يمكنك اختيار نفسك" }
        require(state.nextNightPlayer?.id == actorId) { "يجب تمرير الهاتف حسب ترتيب اللاعبين." }
        require(actor.role in NIGHT_ACTION_ROLES) { "هذا الدور لا يملك فعلاً ليلياً." }
        require(actor.id !in state.nightActionActors) { "نفذت فعلك الليلي بالفعل." }
        if (actor.role == OfflineRole.WEREWOLF) {
            require(target.role !in setOf(OfflineRole.WEREWOLF, OfflineRole.WHITE_WOLF)) {
                "لا يمكن للذئب استهداف عضو من القطيع."
            }
        }
        return when (actor.role) {
            OfflineRole.DOCTOR, OfflineRole.BODYGUARD -> state.copy(
                protectedIds = state.protectedIds + targetId,
                nightActionActors = state.nightActionActors + actorId
            )
            else -> state.copy(
                nightActions = state.nightActions + (actorId to targetId),
                nightActionActors = state.nightActionActors + actorId
            )
        }
    }

    fun skipNightTurn(state: LocalMatchState, actorId: String): LocalMatchState {
        check(state.phase == LocalMatchPhase.NIGHT && state.winner == null)
        val actor = state.livingPlayers.firstOrNull { it.id == actorId } ?: error("اللاعب غير حي أو غير موجود")
        require(state.nextNightPlayer?.id == actorId) { "يجب تمرير الهاتف حسب ترتيب اللاعبين." }
        require(actor.role !in NIGHT_ACTION_ROLES) { "هذا الدور يملك فعلاً ليلياً ويجب أن ينفذه." }
        require(actor.id !in state.nightActionActors) { "أنهيت دورك الليلي بالفعل." }
        return state.copy(nightActionActors = state.nightActionActors + actorId)
    }

    fun resolveNight(state: LocalMatchState): LocalMatchState {
        check(state.phase == LocalMatchPhase.NIGHT && state.winner == null)
        check(state.pendingHunterId == null) { "يجب حل فعل الصياد أولاً." }
        check(state.nextNightPlayer == null) { "يجب أن ينهي جميع أصحاب الأفعال الليلية أدوارهم." }
        val wolves = state.livingPlayers.filter { it.role == OfflineRole.WEREWOLF }
        val counts = state.nightActions.filterKeys { id -> wolves.any { it.id == id } }
            .values.groupingBy { it }.eachCount()
        val highest = counts.values.maxOrNull()
        val leaders = counts.filterValues { it == highest }.keys
        val targetId = leaders.singleOrNull()
        val victimId = targetId?.takeUnless { it in state.protectedIds }
        val players = state.players.map { if (it.id == victimId) it.copy(isAlive = false) else it }
        val hunter = victimId?.takeIf { id -> state.players.first { it.id == id }.role == OfflineRole.HUNTER }
        val winner = if (hunter != null) null else determineWinner(players)
        val event = when {
            victimId == null && leaders.size > 1 -> "تعادل تصويت الذئاب؛ لم يخرج أحد."
            victimId == null && targetId != null -> "نجحت الحماية ولم يخرج أحد."
            victimId == null -> "لم يخرج أحد خلال الليل."
            else -> "${state.players.first { it.id == victimId }.name} خرج خلال الليل."
        }
        return state.copy(
            players = players,
            phase = if (winner != null || players.none { it.isAlive }) LocalMatchPhase.FINISHED else LocalMatchPhase.DAY,
            nightActions = emptyMap(),
            nightActionActors = emptySet(),
            protectedIds = emptySet(),
            votes = emptyMap(),
            pendingHunterId = hunter,
            winner = winner,
            log = state.log + event
        )
    }

    fun beginVoting(state: LocalMatchState): LocalMatchState {
        check(state.phase == LocalMatchPhase.DAY && state.winner == null)
        check(state.pendingHunterId == null) { "يجب حل فعل الصياد أولاً." }
        return state.copy(phase = LocalMatchPhase.VOTE, log = state.log + "بدأ التصويت؛ مرّر الهاتف لكل لاعب حي.")
    }

    fun submitVote(state: LocalMatchState, voterId: String, targetId: String): LocalMatchState {
        check(state.phase == LocalMatchPhase.VOTE && state.winner == null)
        check(state.pendingHunterId == null) { "يجب حل فعل الصياد أولاً." }
        require(state.nextVoter?.id == voterId) { "يجب تمرير الهاتف حسب ترتيب التصويت." }
        require(state.livingPlayers.any { it.id == voterId }) { "المصوّت غير حي أو غير موجود" }
        require(state.livingPlayers.any { it.id == targetId }) { "الهدف غير صالح" }
        require(voterId != targetId) { "لا يمكنك التصويت ضد نفسك" }
        require(voterId !in state.votes) { "لقد صوت بالفعل." }
        return state.copy(votes = state.votes + (voterId to targetId))
    }

    fun resolveVote(state: LocalMatchState): LocalMatchState {
        check(state.phase == LocalMatchPhase.VOTE && state.winner == null)
        check(state.pendingHunterId == null) { "يجب حل فعل الصياد أولاً." }
        check(state.nextVoter == null) { "ينبغي أن يصوت جميع اللاعبين الأحياء." }
        val counts = state.votes.values.groupingBy { it }.eachCount()
        val highest = counts.values.maxOrNull()
        val leaders = counts.filterValues { it == highest }.keys
        val eliminated = leaders.singleOrNull()
        val players = state.players.map { if (it.id == eliminated) it.copy(isAlive = false) else it }
        val hunter = eliminated?.takeIf { id -> state.players.first { it.id == id }.role == OfflineRole.HUNTER }
        val winner = if (hunter != null) null else determineWinner(players)
        val event = eliminated?.let { id -> "${state.players.first { it.id == id }.name} خرج بالتصويت." }
            ?: "تعادل التصويت؛ لم يخرج أحد."
        return state.copy(
            players = players,
            phase = if (winner != null || players.none { it.isAlive }) LocalMatchPhase.FINISHED
                else if (hunter != null) LocalMatchPhase.VOTE else LocalMatchPhase.NIGHT,
            day = if (hunter == null && winner == null) state.day + 1 else state.day,
            votes = if (hunter != null) state.votes else emptyMap(),
            pendingHunterId = hunter,
            winner = winner,
            log = state.log + event
        )
    }

    fun resolveHunterShot(state: LocalMatchState, targetId: String): LocalMatchState {
        val hunterId = state.pendingHunterId ?: error("لا يوجد فعل صياد معلّق")
        val hunter = state.players.firstOrNull { it.id == hunterId } ?: error("الصياد غير موجود")
        check(hunter.role == OfflineRole.HUNTER && !hunter.isAlive) { "الفعل المعلّق لا يعود إلى صياد خرج." }
        val target = state.livingPlayers.firstOrNull { it.id == targetId } ?: error("هدف الصياد غير صالح")
        require(target.id != hunterId) { "لا يمكن للصياد استهداف نفسه." }
        val players = state.players.map { if (it.id == targetId) it.copy(isAlive = false) else it }
        val winner = determineWinner(players)
        val wasResolvingVote = state.phase == LocalMatchPhase.VOTE
        return state.copy(
            players = players,
            pendingHunterId = null,
            phase = if (winner != null || players.none { it.isAlive }) LocalMatchPhase.FINISHED
                else if (wasResolvingVote) LocalMatchPhase.NIGHT else state.phase,
            day = if (wasResolvingVote && winner == null) state.day + 1 else state.day,
            votes = if (wasResolvingVote) emptyMap() else state.votes,
            winner = winner,
            log = state.log + "${target.name} خرج بطلقة الصياد."
        )
    }

    private fun determineWinner(players: List<PassAndPlayPlayer>): OfflineFaction? {
        val alive = players.filter { it.isAlive }
        if (alive.isEmpty()) return null
        val wolves = alive.count { it.role == OfflineRole.WEREWOLF }
        val whiteWolves = alive.count { it.role == OfflineRole.WHITE_WOLF }
        val village = alive.count { it.role.faction == OfflineFaction.VILLAGE }
        return when {
            alive.size == 1 && whiteWolves == 1 -> OfflineFaction.NEUTRAL
            wolves == 0 && whiteWolves == 0 -> OfflineFaction.VILLAGE
            whiteWolves == 0 && wolves >= village -> OfflineFaction.WOLVES
            else -> null
        }
    }

    private companion object {
        val NIGHT_ACTION_ROLES = setOf(
            OfflineRole.WEREWOLF, OfflineRole.SEER, OfflineRole.DOCTOR, OfflineRole.BODYGUARD
        )
    }
}
