package com.sapogames.wolfcastle.offline

import kotlin.random.Random
import kotlinx.serialization.Serializable

@Serializable
enum class OfflinePhase { NIGHT, DAY, VOTE, FINISHED }
@Serializable
enum class OfflineFaction { VILLAGE, WOLVES, NEUTRAL }
@Serializable
enum class OfflineRole(val faction: OfflineFaction) {
    VILLAGER(OfflineFaction.VILLAGE), SEER(OfflineFaction.VILLAGE),
    DOCTOR(OfflineFaction.VILLAGE), BODYGUARD(OfflineFaction.VILLAGE),
    HUNTER(OfflineFaction.VILLAGE), WEREWOLF(OfflineFaction.WOLVES),
    WHITE_WOLF(OfflineFaction.NEUTRAL)
}

@Serializable
data class OfflinePlayer(
    val id: String, val name: String, val role: OfflineRole,
    val isHuman: Boolean = false, val isAlive: Boolean = true
)

@Serializable
data class OfflineGameState(
    val players: List<OfflinePlayer>,
    val phase: OfflinePhase = OfflinePhase.NIGHT,
    val day: Int = 1,
    val nightTargetId: String? = null,
    val nightVotes: Map<String, String> = emptyMap(),
    val protectedPlayerId: String? = null,
    val protectedPlayerIds: Set<String> = emptySet(),
    val humanNightActionUsed: Boolean = false,
    val votes: Map<String, String> = emptyMap(),
    val pendingHunterId: String? = null,
    val log: List<String> = emptyList(),
    val winner: OfflineFaction? = null
) {
    val livingPlayers get() = players.filter { it.isAlive }
    val human get() = players.firstOrNull { it.isHuman }
}

/** Local-only rules core. It deliberately has no Supabase or LiveKit dependency. */
class OfflineGameEngine(private val random: Random = Random.Default) {
    fun newGame(humanName: String, botNames: List<String>): OfflineGameState {
        require(humanName.isNotBlank())
        require(botNames.size >= 5) { "تحتاج المباراة إلى خمسة لاعبين آليين على الأقل" }
        require(botNames.none { it.isBlank() })
        val count = botNames.size + 1
        val wolves = (count / 4).coerceAtLeast(1)
        val roles = buildList {
            repeat(wolves) { add(OfflineRole.WEREWOLF) }
            add(OfflineRole.SEER)
            add(OfflineRole.DOCTOR)
            if (count >= 8) add(OfflineRole.HUNTER)
            if (count >= 10) add(OfflineRole.BODYGUARD)
            while (size < count) add(OfflineRole.VILLAGER)
        }.shuffled(random)
        val players = (listOf(humanName) + botNames).mapIndexed { index, name ->
            OfflinePlayer("offline_$index", name, roles[index], isHuman = index == 0)
        }
        return OfflineGameState(players, log = listOf("بدأت المباراة. دورك: ${players.first().role.arabicName()}."))
    }

    fun submitHumanNightAction(state: OfflineGameState, targetId: String): OfflineGameState {
        check(state.phase == OfflinePhase.NIGHT && state.winner == null)
        checkNoPendingHunterAction(state)
        val human = state.human ?: error("اللاعب غير موجود")
        require(human.isAlive) { "لا يمكنك تنفيذ فعل بعد خروجك" }
        require(!state.humanNightActionUsed) { "لقد استخدمت قدرتك في هذه الليلة بالفعل" }
        val target = state.livingPlayers.firstOrNull { it.id == targetId } ?: error("الهدف غير صالح")
        require(target.id != human.id) { "لا يمكنك اختيار نفسك" }
        return when (human.role) {
            OfflineRole.SEER -> state.copy(humanNightActionUsed = true, log = state.log + "نتيجة الكشف: ${target.name} ${target.role.faction.arabicName()}.")
            OfflineRole.DOCTOR, OfflineRole.BODYGUARD -> state.copy(
                protectedPlayerId = target.id, protectedPlayerIds = state.protectedPlayerIds + target.id, humanNightActionUsed = true, log = state.log + "اخترت حماية ${target.name}."
            )
            OfflineRole.WEREWOLF -> {
                require(target.role != OfflineRole.WEREWOLF && target.role != OfflineRole.WHITE_WOLF) {
                    "لا يمكنك استهداف ذئب من القطيع أو الذئب الأبيض"
                }
                state.copy(
                    nightTargetId = target.id,
                    nightVotes = state.nightVotes + (human.id to target.id), humanNightActionUsed = true,
                    log = state.log + "تم تسجيل اختيارك الليلي."
                )
            }
            OfflineRole.WHITE_WOLF -> error("قدرات الذئب الأبيض غير مفعلة بعد")
            else -> error("هذا الدور لا يملك فعلاً ليلياً حالياً")
        }
    }

    /** Let every living bot perform its private night decision before resolving the night. */
    fun runBotNightActions(state: OfflineGameState): OfflineGameState {
        check(state.phase == OfflinePhase.NIGHT && state.winner == null)
        checkNoPendingHunterAction(state)
        val alive = state.livingPlayers
        var next = state
        alive.filter { !it.isHuman }.forEach { bot ->
            when (bot.role) {
                OfflineRole.WEREWOLF -> {
                    val target = alive.filter { candidate ->
                        candidate.id != bot.id &&
                            candidate.role != OfflineRole.WEREWOLF &&
                            candidate.role != OfflineRole.WHITE_WOLF
                    }.randomOrNull(random)
                    if (target != null) next = next.copy(nightVotes = next.nightVotes + (bot.id to target.id))
                }
                OfflineRole.DOCTOR, OfflineRole.BODYGUARD -> {
                    val target = alive.filterNot { it.id == bot.id }.randomOrNull(random)
                    if (target != null) next = next.copy(protectedPlayerId = target.id, protectedPlayerIds = next.protectedPlayerIds + target.id)
                }
                else -> Unit
            }
        }
        return next
    }

    fun resolveNight(state: OfflineGameState): OfflineGameState {
        check(state.phase == OfflinePhase.NIGHT && state.winner == null)
        checkNoPendingHunterAction(state)
        val alive = state.livingPlayers
        val validNightVotes = state.nightVotes.filter { (actor, target) ->
            alive.any { it.id == actor && it.role == OfflineRole.WEREWOLF } &&
                alive.any {
                    it.id == target &&
                        it.role != OfflineRole.WEREWOLF &&
                        it.role != OfflineRole.WHITE_WOLF
                }
        }
        val nightVoteCounts = validNightVotes.values.groupingBy { it }.eachCount()
        val highestNightVoteCount = nightVoteCounts.values.maxOrNull()
        val nightLeaders = nightVoteCounts.filterValues { it == highestNightVoteCount }.keys
        // A tied pack vote must not silently favor the human's stored target or an
        // alphabetically first player. Keep the legacy target only for old states
        // that contain no individual night votes at all.
        val legacyWolfTarget = state.nightTargetId?.takeIf { targetId ->
            alive.any {
                it.id == targetId &&
                    it.role != OfflineRole.WEREWOLF &&
                    it.role != OfflineRole.WHITE_WOLF
            }
        }
        val wolfTarget = when {
            nightLeaders.size == 1 -> nightLeaders.single()
            state.nightVotes.isEmpty() -> legacyWolfTarget
            else -> null
        }
        val protected = state.protectedPlayerIds + listOfNotNull(state.protectedPlayerId)
        val victim = wolfTarget?.takeIf { it !in protected }
        val players = state.players.map { if (it.id == victim) it.copy(isAlive = false) else it }
        val hunter = victim?.takeIf { id -> state.players.first { it.id == id }.role == OfflineRole.HUNTER }
        val winner = if (hunter != null) null else determineWinner(players)
        val log = if (victim == null) state.log + "لم يخرج أحد خلال الليل."
            else state.log + "${state.players.first { it.id == victim }.name} خرج خلال الليل."
        return state.copy(players = players,
            phase = if (winner != null || players.none { it.isAlive }) OfflinePhase.FINISHED else OfflinePhase.DAY,
            nightTargetId = null, nightVotes = emptyMap(), protectedPlayerId = null, protectedPlayerIds = emptySet(), humanNightActionUsed = false,
            votes = emptyMap(), pendingHunterId = hunter, winner = winner, log = log)
    }

    fun beginVoting(state: OfflineGameState): OfflineGameState {
        check(state.phase == OfflinePhase.DAY && state.winner == null)
        checkNoPendingHunterAction(state)
        return state.copy(phase = OfflinePhase.VOTE, log = state.log + "بدأ التصويت.")
    }

    fun submitVote(state: OfflineGameState, voterId: String, targetId: String): OfflineGameState {
        check(state.phase == OfflinePhase.VOTE && state.winner == null)
        checkNoPendingHunterAction(state)
        require(state.livingPlayers.any { it.id == voterId }) { "المصوّت غير حي أو غير موجود" }
        require(state.livingPlayers.any { it.id == targetId }) { "الهدف غير صالح" }
        require(voterId != targetId) { "لا يمكنك التصويت ضد نفسك" }
        return state.copy(votes = state.votes + (voterId to targetId))
    }

    /** Bots cast one vote each; dead bots never vote and cannot target dead players. */
    fun runBotVotes(state: OfflineGameState): OfflineGameState {
        check(state.phase == OfflinePhase.VOTE && state.winner == null)
        checkNoPendingHunterAction(state)
        var next = state
        val living = state.livingPlayers
        living.filter { !it.isHuman }.forEach { bot ->
            val candidates = living.filterNot { it.id == bot.id }
            if (candidates.isNotEmpty()) {
                val target = if (bot.role == OfflineRole.WEREWOLF) {
                    candidates.filter { it.role.faction == OfflineFaction.VILLAGE }.ifEmpty { candidates }.random(random)
                } else {
                    candidates.filter { it.role == OfflineRole.WEREWOLF }.randomOrNull(random)
                        ?: candidates.random(random)
                }
                next = next.copy(votes = next.votes + (bot.id to target.id))
            }
        }
        return next
    }

    fun resolveVote(state: OfflineGameState): OfflineGameState {
        check(state.phase == OfflinePhase.VOTE && state.winner == null)
        checkNoPendingHunterAction(state)
        val aliveIds = state.livingPlayers.map { it.id }.toSet()
        val validVotes = state.votes.filter { (voter, target) ->
            voter in aliveIds && target in aliveIds && voter != target
        }
        val voteCounts = validVotes.values.groupingBy { it }.eachCount()
        val highestVoteCount = voteCounts.values.maxOrNull()
        val leaders = voteCounts.filterValues { it == highestVoteCount }.keys
        val eliminated = leaders.singleOrNull()
        val players = state.players.map { if (it.id == eliminated) it.copy(isAlive = false) else it }
        val hunter = eliminated?.takeIf { id -> state.players.first { it.id == id }.role == OfflineRole.HUNTER }
        val winner = if (hunter != null) null else determineWinner(players)
        val log = state.log + (eliminated?.let { id -> "${state.players.first { it.id == id }.name} خرج بالتصويت." }
            ?: if (leaders.size > 1) "تعادل التصويت؛ لم يتم إقصاء أحد." else "انتهى التصويت دون إقصاء.")
        return state.copy(players = players, phase = if (winner != null || players.none { it.isAlive }) OfflinePhase.FINISHED else OfflinePhase.NIGHT,
            day = if (winner == null) state.day + 1 else state.day, votes = emptyMap(),
            pendingHunterId = hunter, winner = winner, log = log)
    }

    /** Resolve the hunter's mandatory shot after the hunter is eliminated. */
    fun resolveHunterShot(state: OfflineGameState, targetId: String): OfflineGameState {
        val hunterId = state.pendingHunterId ?: error("لا يوجد فعل صياد معلّق")
        val hunter = state.players.firstOrNull { it.id == hunterId }
            ?: error("الصياد المعلّق غير موجود")
        check(hunter.role == OfflineRole.HUNTER && !hunter.isAlive) {
            "الفعل المعلّق يجب أن يعود إلى صياد خرج من المباراة"
        }
        val target = state.livingPlayers.firstOrNull { it.id == targetId }
            ?: error("هدف الصياد غير صالح")
        require(target.id != hunterId) { "لا يمكن للصياد استهداف نفسه" }
        val players = state.players.map { if (it.id == targetId) it.copy(isAlive = false) else it }
        val winner = determineWinner(players)
        val log = state.log + "${target.name} خرج بطلقة الصياد."
        return state.copy(players = players, pendingHunterId = null,
            phase = if (winner != null || players.none { it.isAlive }) OfflinePhase.FINISHED else state.phase,
            winner = winner, log = log)
    }

    private fun checkNoPendingHunterAction(state: OfflineGameState) {
        check(state.pendingHunterId == null) {
            "يجب حل طلقة الصياد المعلّقة قبل متابعة الجولة"
        }
    }

    private fun determineWinner(players: List<OfflinePlayer>): OfflineFaction? {
        val alive = players.filter { it.isAlive }
        val wolves = alive.count { it.role == OfflineRole.WEREWOLF }
        val whiteWolves = alive.count { it.role == OfflineRole.WHITE_WOLF }
        val village = alive.count { it.role.faction == OfflineFaction.VILLAGE }

        return when {
            // No surviving players is a draw, not a village victory.
            alive.isEmpty() -> null
            // The white wolf is an independent survivor, not a member of the wolf team.
            alive.size == 1 && whiteWolves == 1 -> OfflineFaction.NEUTRAL
            // The village cannot win while an independent white wolf is still alive.
            wolves == 0 && whiteWolves == 0 -> OfflineFaction.VILLAGE
            // The regular pack wins only when no independent white wolf remains.
            whiteWolves == 0 && wolves >= village -> OfflineFaction.WOLVES
            else -> null
        }
    }
}

private fun OfflineRole.arabicName() = when (this) {
    OfflineRole.VILLAGER -> "قروي"; OfflineRole.SEER -> "عرّاف"; OfflineRole.DOCTOR -> "طبيب"
    OfflineRole.BODYGUARD -> "حارس"; OfflineRole.HUNTER -> "صياد"; OfflineRole.WEREWOLF -> "ذئب"
    OfflineRole.WHITE_WOLF -> "ذئب أبيض"
}
private fun OfflineFaction.arabicName() = when (this) {
    OfflineFaction.VILLAGE -> "من القرية"; OfflineFaction.WOLVES -> "من الذئاب"; OfflineFaction.NEUTRAL -> "محايد"
}
