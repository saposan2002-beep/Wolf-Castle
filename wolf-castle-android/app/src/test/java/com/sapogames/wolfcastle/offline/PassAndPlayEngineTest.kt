package com.sapogames.wolfcastle.offline

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class PassAndPlayEngineTest {
    @Test
    fun sessionAssignsOneRoleToEachRealPlayerAndNoBots() {
        val state = PassAndPlayEngine(Random(4)).newSession((1..8).map { "لاعب $it" })
        assertEquals(8, state.players.size)
        assertTrue(state.players.all { it.id.startsWith("local_") })
        assertEquals(2, state.players.count { it.role == OfflineRole.WEREWOLF })
        assertEquals(1, state.players.count { it.role == OfflineRole.SEER })
        assertEquals(1, state.players.count { it.role == OfflineRole.DOCTOR })
        assertEquals(1, state.players.count { it.role == OfflineRole.HUNTER })
        assertTrue(state.players.all { it.role != OfflineRole.WHITE_WOLF })
    }

    @Test
    fun rolesStayHiddenUntilCurrentPlayerReveals() {
        val engine = PassAndPlayEngine(Random(5))
        val state = engine.newSession((1..6).map { "لاعب $it" })
        assertNull(state.visibleRole)
        val revealed = engine.revealCurrentRole(state)
        assertEquals(revealed.currentPlayer?.role, revealed.visibleRole)
    }

    @Test
    fun passingConcealsRoleAndMovesToNextRealPlayer() {
        val engine = PassAndPlayEngine(Random(6))
        val first = engine.newSession((1..6).map { "لاعب $it" })
        val revealed = engine.revealCurrentRole(first)
        val passed = engine.concealAndPass(revealed)
        assertEquals(1, passed.currentPlayerIndex)
        assertFalse(passed.roleVisible)
        assertNull(passed.visibleRole)
        assertEquals("لاعب 2", passed.currentPlayer?.name)
    }

    @Test
    fun cannotPassBeforeRoleWasViewed() {
        val engine = PassAndPlayEngine(Random(7))
        val state = engine.newSession((1..6).map { "لاعب $it" })
        assertThrows(IllegalStateException::class.java) { engine.concealAndPass(state) }
    }

    @Test
    fun lastPlayerCompletesDistributionAndLeavesNoRoleVisible() {
        val engine = PassAndPlayEngine(Random(8))
        var state = engine.newSession((1..6).map { "لاعب $it" })
        repeat(state.players.size) {
            state = engine.revealCurrentRole(state)
            state = engine.concealAndPass(state)
        }
        assertTrue(state.distributionComplete)
        assertFalse(state.roleVisible)
        assertNull(state.visibleRole)
        assertNull(state.currentPlayer)
    }

    @Test
    fun rejectsInvalidOrDuplicatePlayerNames() {
        val engine = PassAndPlayEngine(Random(9))
        assertThrows(IllegalArgumentException::class.java) { engine.newSession(listOf("A", "B", "C")) }
        assertThrows(IllegalArgumentException::class.java) {
            engine.newSession(listOf("A", "B", "C", "D", "E", "a"))
        }
    }
}
