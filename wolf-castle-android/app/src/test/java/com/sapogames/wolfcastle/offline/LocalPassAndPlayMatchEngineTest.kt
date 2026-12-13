package com.sapogames.wolfcastle.offline

import org.junit.Assert.*
import org.junit.Test

class LocalPassAndPlayMatchEngineTest {
    private val engine = LocalPassAndPlayMatchEngine()
    private fun players() = listOf(
        PassAndPlayPlayer("w1","ذئب 1",OfflineRole.WEREWOLF),
        PassAndPlayPlayer("w2","ذئب 2",OfflineRole.WEREWOLF),
        PassAndPlayPlayer("s","عرّاف",OfflineRole.SEER),
        PassAndPlayPlayer("d","طبيب",OfflineRole.DOCTOR),
        PassAndPlayPlayer("v1","قروي 1",OfflineRole.VILLAGER),
        PassAndPlayPlayer("v2","قروي 2",OfflineRole.VILLAGER)
    )

    @Test fun nightActionsArePrivateAndValidated() {
        val state = engine.start(players())
        val next = engine.submitNightAction(state,"w1","v1")
        assertFalse(next.nightActions.containsKey("w1").not())
        assertThrows(IllegalArgumentException::class.java) { engine.submitNightAction(next,"w1","v2") }
        assertThrows(IllegalArgumentException::class.java) { engine.submitNightAction(state,"w1","w2") }
    }

    @Test fun protectedTargetSurvivesWolfAttack() {
        var state = engine.start(players())
        state = engine.submitNightAction(state,"w1","v1")
        state = engine.submitNightAction(state,"w2","v1")
        state = engine.submitNightAction(state,"d","v1")
        state = engine.resolveNight(state)
        assertTrue(state.livingPlayers.any { it.id == "v1" })
        assertEquals(LocalMatchPhase.DAY,state.phase)
    }

    @Test fun dayVotingEliminatesUniqueTopTargetAndAdvancesNight() {
        var state = engine.start(players())
        state = engine.submitNightAction(state,"w1","v1")
        state = engine.submitNightAction(state,"w2","v1")
        state = engine.resolveNight(state)
        state = engine.beginVoting(state)
        state.livingPlayers.forEach { voter ->
            val target = if (voter.id == "w1" || voter.id == "w2") "v2" else "w1"
            state = engine.submitVote(state,voter.id,target)
        }
        state = engine.resolveVote(state)
        assertFalse(state.livingPlayers.any { it.id == "v2" })
        assertEquals(LocalMatchPhase.NIGHT,state.phase)
        assertEquals(2,state.day)
    }

    @Test fun cannotResolveNightBeforeAllWolvesAct() {
        val state = engine.start(players())
        assertThrows(IllegalStateException::class.java) { engine.resolveNight(state) }
    }

    @Test fun votingRequiresEveryLivingPlayerAndPreventsSelfVote() {
        var state = engine.start(players())
        state = engine.submitNightAction(state,"w1","v1")
        state = engine.submitNightAction(state,"w2","v1")
        state = engine.resolveNight(state)
        state = engine.beginVoting(state)
        assertThrows(IllegalArgumentException::class.java) { engine.submitVote(state,"w1","w1") }
        assertThrows(IllegalStateException::class.java) { engine.resolveVote(state) }
    }
}
