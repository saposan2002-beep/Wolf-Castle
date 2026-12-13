package com.sapogames.wolfcastle.offline

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineGameEngineTest {
    @Test
    fun newGameAssignsOneRolePerPlayerAndKeepsHumanPlayer() {
        val engine = OfflineGameEngine(Random(7))
        val state = engine.newGame("أنا", listOf("Bot 1", "Bot 2", "Bot 3", "Bot 4", "Bot 5"))

        assertEquals(6, state.players.size)
        assertEquals(1, state.players.count { it.isHuman })
        assertEquals(1, state.players.count { it.role == OfflineRole.WEREWOLF })
        assertEquals(1, state.players.count { it.role == OfflineRole.SEER })
        assertEquals(1, state.players.count { it.role == OfflineRole.DOCTOR })
    }

    @Test
    fun humanCanUseOnlyOneNightActionPerNight() {
        val engine = OfflineGameEngine(Random(1))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("human", "أنا", OfflineRole.SEER, isHuman = true),
                OfflinePlayer("target", "الهدف", OfflineRole.VILLAGER)
            )
        )

        val acted = engine.submitHumanNightAction(state, "target")
        assertTrue(acted.humanNightActionUsed)

        var rejected = false
        try {
            engine.submitHumanNightAction(acted, "target")
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("A second human night action must be rejected", rejected)
    }

    @Test
    fun tiedWolfVotesDoNotEliminateAnyPlayer() {
        val engine = OfflineGameEngine(Random(2))
        val state = OfflineGameState(
            players = sixPlayers(),
            nightTargetId = "v1",
            nightVotes = mapOf("w1" to "v1", "w2" to "v2")
        )

        val resolved = engine.resolveNight(state)

        assertEquals(6, resolved.livingPlayers.size)
        assertEquals(OfflinePhase.DAY, resolved.phase)
        assertNull(resolved.winner)
    }

    @Test
    fun tiedDayVotesDoNotEliminateAnyPlayer() {
        val engine = OfflineGameEngine(Random(3))
        val state = OfflineGameState(
            players = sixPlayers(),
            phase = OfflinePhase.VOTE,
            votes = mapOf(
                "v1" to "w1",
                "v2" to "w1",
                "v3" to "w2",
                "v4" to "w2"
            )
        )

        val resolved = engine.resolveVote(state)

        assertEquals(6, resolved.livingPlayers.size)
        assertEquals(OfflinePhase.NIGHT, resolved.phase)
        assertNull(resolved.winner)
        assertTrue(resolved.log.last().contains("تعادل"))
    }

    @Test
    fun whiteWolfDoesNotTriggerVillageVictoryWhileAnotherPlayerLives() {
        val engine = OfflineGameEngine(Random(4))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("white", "الذئب الأبيض", OfflineRole.WHITE_WOLF),
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER)
            ),
            phase = OfflinePhase.VOTE
        )

        val resolved = engine.resolveVote(state)

        assertNull(resolved.winner)
        assertFalse(resolved.phase == OfflinePhase.FINISHED)
    }

    @Test
    fun whiteWolfWinsWhenItIsTheLastSurvivor() {
        val engine = OfflineGameEngine(Random(5))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("white", "الذئب الأبيض", OfflineRole.WHITE_WOLF),
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER, isAlive = false)
            ),
            phase = OfflinePhase.VOTE
        )

        val resolved = engine.resolveVote(state)

        assertEquals(OfflineFaction.NEUTRAL, resolved.winner)
        assertEquals(OfflinePhase.FINISHED, resolved.phase)
    }

    @Test
    fun villageWinsWhenNoKillerRemains() {
        val engine = OfflineGameEngine(Random(6))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER),
                OfflinePlayer("wolf", "مستذئب", OfflineRole.WEREWOLF, isAlive = false)
            ),
            phase = OfflinePhase.VOTE
        )

        val resolved = engine.resolveVote(state)

        assertEquals(OfflineFaction.VILLAGE, resolved.winner)
    }

    @Test
    fun regularWolvesWinAtParityWhenNoIndependentKillerRemains() {
        val engine = OfflineGameEngine(Random(8))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("wolf", "مستذئب", OfflineRole.WEREWOLF),
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER)
            ),
            phase = OfflinePhase.VOTE
        )

        val resolved = engine.resolveVote(state)

        assertEquals(OfflineFaction.WOLVES, resolved.winner)
    }

    private fun sixPlayers() = listOf(
        OfflinePlayer("w1", "ذئب 1", OfflineRole.WEREWOLF),
        OfflinePlayer("w2", "ذئب 2", OfflineRole.WEREWOLF),
        OfflinePlayer("v1", "قروي 1", OfflineRole.VILLAGER),
        OfflinePlayer("v2", "قروي 2", OfflineRole.VILLAGER),
        OfflinePlayer("v3", "قروي 3", OfflineRole.VILLAGER),
        OfflinePlayer("v4", "قروي 4", OfflineRole.VILLAGER)
    )
}
