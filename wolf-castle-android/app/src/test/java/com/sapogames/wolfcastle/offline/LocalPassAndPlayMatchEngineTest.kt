package com.sapogames.wolfcastle.offline

import org.junit.Assert.*
import org.junit.Test

class LocalPassAndPlayMatchEngineTest {
    private val engine = LocalPassAndPlayMatchEngine()

    private fun players() = listOf(
        PassAndPlayPlayer("w1", "ذئب 1", OfflineRole.WEREWOLF),
        PassAndPlayPlayer("w2", "ذئب 2", OfflineRole.WEREWOLF),
        PassAndPlayPlayer("s", "عرّاف", OfflineRole.SEER),
        PassAndPlayPlayer("d", "طبيب", OfflineRole.DOCTOR),
        PassAndPlayPlayer("v1", "قروي 1", OfflineRole.VILLAGER),
        PassAndPlayPlayer("v2", "قروي 2", OfflineRole.VILLAGER)
    )

    private fun completeNight(start: LocalMatchState): LocalMatchState {
        var state = start
        state = engine.submitNightAction(state, "w1", "v1")
        state = engine.submitNightAction(state, "w2", "v1")
        state = engine.submitNightAction(state, "s", "v2")
        state = engine.submitNightAction(state, "d", "v1")
        state.livingPlayers.filter { it.role !in setOf(OfflineRole.WEREWOLF, OfflineRole.SEER, OfflineRole.DOCTOR, OfflineRole.BODYGUARD) }
            .forEach { state = engine.skipNightTurn(state, it.id) }
        return state
    }

    @Test
    fun nightActionsAreRecordedOnceAndWolfCannotTargetPackMember() {
        val state = engine.start(players())
        val next = engine.submitNightAction(state, "w1", "v1")
        assertTrue("The wolf action is recorded", "w1" in next.nightActionActors)
        assertThrows(IllegalArgumentException::class.java) {
            engine.submitNightAction(next, "w1", "v2")
        }
        assertThrows(IllegalArgumentException::class.java) {
            engine.submitNightAction(state, "w1", "w2")
        }
    }

    @Test
    fun nightCannotResolveUntilEveryLivingRoleWithActionHasActed() {
        val state = engine.start(players())
        assertThrows(IllegalStateException::class.java) { engine.resolveNight(state) }
        val afterWolf = engine.submitNightAction(state, "w1", "v1")
        assertEquals("w2", afterWolf.nextNightPlayer?.id)
    }

    @Test
    fun protectedTargetSurvivesWolfAttackAndNightAdvancesToDay() {
        val afterActions = completeNight(engine.start(players()))
        val state = engine.resolveNight(afterActions)
        assertTrue(state.livingPlayers.any { it.id == "v1" })
        assertEquals(LocalMatchPhase.DAY, state.phase)
        assertEquals(1, state.day)
    }

    @Test
    fun dayVotingRequiresEveryLivingPlayerAndPreventsSelfVote() {
        var state = engine.resolveNight(completeNight(engine.start(players())))
        state = engine.beginVoting(state)
        assertThrows(IllegalArgumentException::class.java) { engine.submitVote(state, "w1", "w1") }
        assertThrows(IllegalStateException::class.java) { engine.resolveVote(state) }
        state.livingPlayers.forEach { voter ->
            val target = if (voter.id == "w1" || voter.id == "w2") "v2" else "w1"
            state = engine.submitVote(state, voter.id, target)
        }
        assertNull(state.nextVoter)
        state = engine.resolveVote(state)
        assertFalse(state.livingPlayers.any { it.id == "v2" })
        assertEquals(LocalMatchPhase.NIGHT, state.phase)
        assertEquals(2, state.day)
    }

    @Test
    fun tieInWolfNightVoteDoesNotEliminateAnyone() {
        val players = listOf(
            PassAndPlayPlayer("w1", "ذئب 1", OfflineRole.WEREWOLF),
            PassAndPlayPlayer("w2", "ذئب 2", OfflineRole.WEREWOLF),
            PassAndPlayPlayer("s", "عرّاف", OfflineRole.SEER),
            PassAndPlayPlayer("d", "طبيب", OfflineRole.DOCTOR),
            PassAndPlayPlayer("v1", "قروي 1", OfflineRole.VILLAGER),
            PassAndPlayPlayer("v2", "قروي 2", OfflineRole.VILLAGER)
        )
        var state = engine.start(players)
        state = engine.submitNightAction(state, "w1", "v1")
        state = engine.submitNightAction(state, "w2", "v2")
        state = engine.submitNightAction(state, "s", "v1")
        state = engine.submitNightAction(state, "d", "v1")
        state = engine.skipNightTurn(state, "v1")
        state = engine.skipNightTurn(state, "v2")
        state = engine.resolveNight(state)
        assertEquals(6, state.livingPlayers.size)
        assertTrue(state.log.last().contains("تعادل"))
    }

    @Test
    fun eliminatedHunterCanShootAndFinishTheMatch() {
        val players = listOf(
            PassAndPlayPlayer("w", "ذئب", OfflineRole.WEREWOLF),
            PassAndPlayPlayer("h", "صياد", OfflineRole.HUNTER),
            PassAndPlayPlayer("s", "عرّاف", OfflineRole.SEER),
            PassAndPlayPlayer("d", "طبيب", OfflineRole.DOCTOR),
            PassAndPlayPlayer("v1", "قروي 1", OfflineRole.VILLAGER),
            PassAndPlayPlayer("v2", "قروي 2", OfflineRole.VILLAGER)
        )
        var state = engine.start(players)
        state = engine.submitNightAction(state, "w", "v1")
        state = engine.submitNightAction(state, "s", "v2")
        state = engine.submitNightAction(state, "d", "v2")
        state = engine.skipNightTurn(state, "h")
        state = engine.skipNightTurn(state, "v1")
        state = engine.skipNightTurn(state, "v2")
        state = engine.resolveNight(state)
        state = engine.beginVoting(state)
        state.livingPlayers.forEach { voter ->
            state = engine.submitVote(state, voter.id, if (voter.id == "w") "v2" else "h")
        }
        state = engine.resolveVote(state)
        assertEquals("h", state.pendingHunterId)
        assertTrue(state.votes.isNotEmpty())
        state = engine.resolveHunterShot(state, "w")
        assertEquals(OfflineFaction.VILLAGE, state.winner)
        assertEquals(LocalMatchPhase.FINISHED, state.phase)
        assertTrue(state.votes.isEmpty())
    }

    @Test
    fun deadPlayersCannotVoteOrAct() {
        val players = players().map { if (it.id == "v1") it.copy(isAlive = false) else it }
        val state = engine.start(players)
        assertThrows(IllegalStateException::class.java) {
            engine.submitNightAction(state, "v1", "v2")
        }
    }
}
