package com.sapogames.wolfcastle.offline

import kotlin.random.Random
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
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

    @Test
    fun validLegacyNightTargetStillWorksWhenNoIndividualVotesExist() {
        val engine = OfflineGameEngine(Random(29))
        val state = OfflineGameState(
            players = sixPlayers(),
            nightTargetId = "v1"
        )

        val resolved = engine.resolveNight(state)

        assertFalse("A valid legacy target should still be eliminated",
            resolved.livingPlayers.any { it.id == "v1" })
        assertEquals(5, resolved.livingPlayers.size)
    }

    @Test
    fun invalidLegacyNightTargetsAreIgnored() {
        val engine = OfflineGameEngine(Random(30))
        val players = listOf(
            OfflinePlayer("wolf", "ذئب", OfflineRole.WEREWOLF),
            OfflinePlayer("white", "ذئب أبيض", OfflineRole.WHITE_WOLF),
            OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER),
            OfflinePlayer("dead", "ميت", OfflineRole.VILLAGER, isAlive = false)
        )

        val wolfTarget = engine.resolveNight(
            OfflineGameState(players = players, nightTargetId = "wolf")
        )
        val whiteWolfTarget = engine.resolveNight(
            OfflineGameState(players = players, nightTargetId = "white")
        )
        val deadTarget = engine.resolveNight(
            OfflineGameState(players = players, nightTargetId = "dead")
        )

        assertEquals(3, wolfTarget.livingPlayers.size)
        assertEquals(3, whiteWolfTarget.livingPlayers.size)
        assertEquals(3, deadTarget.livingPlayers.size)
    }

    @Test
    fun forgedWolfVoteAgainstPackMemberIsIgnoredDuringNightResolution() {
        val engine = OfflineGameEngine(Random(20))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("w1", "ذئب 1", OfflineRole.WEREWOLF),
                OfflinePlayer("w2", "ذئب 2", OfflineRole.WEREWOLF),
                OfflinePlayer("v1", "قروي 1", OfflineRole.VILLAGER),
                OfflinePlayer("v2", "قروي 2", OfflineRole.VILLAGER)
            ),
            nightVotes = mapOf("w1" to "w2", "w2" to "v1")
        )

        val resolved = engine.resolveNight(state)

        assertTrue("The forged vote targeting a pack member must be discarded",
            resolved.livingPlayers.any { it.id == "w2" })
        assertFalse("The remaining valid vote should eliminate its villager target",
            resolved.livingPlayers.any { it.id == "v1" })
        assertEquals(3, resolved.livingPlayers.size)
        assertEquals(OfflineFaction.WOLVES, resolved.winner)
        assertEquals(OfflinePhase.FINISHED, resolved.phase)
    }

    @Test
    fun invalidIndividualWolfVotesDoNotFallBackToLegacyTarget() {
        val engine = OfflineGameEngine(Random(22))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("wolf", "ذئب", OfflineRole.WEREWOLF),
                OfflinePlayer("white", "الذئب الأبيض", OfflineRole.WHITE_WOLF),
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER)
            ),
            nightTargetId = "villager",
            nightVotes = mapOf("wolf" to "white")
        )

        val resolved = engine.resolveNight(state)

        assertEquals("An invalid individual vote must not trigger the legacy target",
            3, resolved.livingPlayers.size)
        assertEquals(OfflinePhase.DAY, resolved.phase)
    }

    @Test
    fun forgedWolfVoteAgainstWhiteWolfIsIgnoredDuringNightResolution() {
        val engine = OfflineGameEngine(Random(21))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("wolf", "ذئب", OfflineRole.WEREWOLF),
                OfflinePlayer("white", "الذئب الأبيض", OfflineRole.WHITE_WOLF),
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER)
            ),
            nightVotes = mapOf("wolf" to "white")
        )

        val resolved = engine.resolveNight(state)

        assertEquals(3, resolved.livingPlayers.size)
        assertEquals(OfflinePhase.DAY, resolved.phase)
    }

    @Test
    fun doctorProtectionPreventsWolfNightElimination() {
        val engine = OfflineGameEngine(Random(9))
        val state = OfflineGameState(
            players = sixPlayers(),
            nightVotes = mapOf("w1" to "v1", "w2" to "v1"),
            protectedPlayerIds = setOf("v1")
        )

        val resolved = engine.resolveNight(state)

        assertEquals(6, resolved.livingPlayers.size)
        assertEquals(OfflinePhase.DAY, resolved.phase)
        assertNull(resolved.winner)
    }

    @Test
    fun doctorAndBodyguardProtectionsBothPreventNightEliminations() {
        val engine = OfflineGameEngine(Random(23))
        val state = OfflineGameState(
            players = sixPlayers(),
            nightVotes = mapOf("w1" to "v1", "w2" to "v2"),
            protectedPlayerIds = setOf("v1"),
            protectedPlayerId = "v2"
        )

        val resolved = engine.resolveNight(state)

        assertTrue(resolved.livingPlayers.any { it.id == "v1" })
        assertTrue(resolved.livingPlayers.any { it.id == "v2" })
        assertEquals(6, resolved.livingPlayers.size)
        assertEquals(OfflinePhase.DAY, resolved.phase)
    }

    @Test
    fun humanDoctorAddsProtectionWithoutOverwritingExistingProtection() {
        val engine = OfflineGameEngine(Random(24))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("doctor", "طبيب", OfflineRole.DOCTOR, isHuman = true),
                OfflinePlayer("w1", "ذئب 1", OfflineRole.WEREWOLF),
                OfflinePlayer("w2", "ذئب 2", OfflineRole.WEREWOLF),
                OfflinePlayer("v1", "قروي 1", OfflineRole.VILLAGER),
                OfflinePlayer("v2", "قروي 2", OfflineRole.VILLAGER),
                OfflinePlayer("v3", "قروي 3", OfflineRole.VILLAGER)
            ),
            nightVotes = mapOf("w1" to "v1", "w2" to "v2"),
            protectedPlayerIds = setOf("v1")
        )

        val acted = engine.submitHumanNightAction(state, "v2")
        val resolved = engine.resolveNight(acted)

        assertTrue(acted.protectedPlayerIds.containsAll(setOf("v1", "v2")))
        assertTrue(resolved.livingPlayers.any { it.id == "v1" })
        assertTrue(resolved.livingPlayers.any { it.id == "v2" })
        assertEquals(6, resolved.livingPlayers.size)
    }

    @Test
    fun pendingHunterShotIsRejectedWhenPendingPlayerIsNotADeadHunter() {
        val engine = OfflineGameEngine(Random(25))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER),
                OfflinePlayer("target", "هدف", OfflineRole.VILLAGER)
            ),
            phase = OfflinePhase.DAY,
            pendingHunterId = "villager"
        )

        var rejected = false
        try {
            engine.resolveHunterShot(state, "target")
        } catch (_: IllegalStateException) {
            rejected = true
        }

        assertTrue("Only a dead hunter may have a pending shot", rejected)
        assertTrue(state.livingPlayers.any { it.id == "target" })
    }

    @Test
    fun eliminatedHunterCanShootAndTriggerVillageVictory() {
        val engine = OfflineGameEngine(Random(10))
        val players = listOf(
            OfflinePlayer("wolf", "ذئب", OfflineRole.WEREWOLF),
            OfflinePlayer("hunter", "صياد", OfflineRole.HUNTER),
            OfflinePlayer("v1", "قروي 1", OfflineRole.VILLAGER),
            OfflinePlayer("v2", "قروي 2", OfflineRole.VILLAGER),
            OfflinePlayer("v3", "قروي 3", OfflineRole.VILLAGER),
            OfflinePlayer("v4", "قروي 4", OfflineRole.VILLAGER)
        )
        val night = engine.resolveNight(
            OfflineGameState(players = players, nightVotes = mapOf("wolf" to "hunter"))
        )

        assertEquals("hunter", night.pendingHunterId)
        assertFalse(night.livingPlayers.any { it.id == "hunter" })

        val afterShot = engine.resolveHunterShot(night, "wolf")

        assertNull(afterShot.pendingHunterId)
        assertEquals(OfflineFaction.VILLAGE, afterShot.winner)
        assertEquals(OfflinePhase.FINISHED, afterShot.phase)
    }

    @Test
    fun hunterShotThatEliminatesTheLastPlayerEndsAsDraw() {
        val engine = OfflineGameEngine(Random(19))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("hunter", "صياد", OfflineRole.HUNTER, isAlive = false),
                OfflinePlayer("last", "آخر لاعب", OfflineRole.VILLAGER)
            ),
            phase = OfflinePhase.DAY,
            pendingHunterId = "hunter"
        )

        val resolved = engine.resolveHunterShot(state, "last")

        assertEquals(0, resolved.livingPlayers.size)
        assertNull(resolved.winner)
        assertEquals(OfflinePhase.FINISHED, resolved.phase)
    }

    @Test
    fun pendingNightHunterShotBlocksStartingDayVoting() {
        val engine = OfflineGameEngine(Random(26))
        val players = listOf(
            OfflinePlayer("wolf", "ذئب", OfflineRole.WEREWOLF),
            OfflinePlayer("hunter", "صياد", OfflineRole.HUNTER),
            OfflinePlayer("v1", "قروي 1", OfflineRole.VILLAGER),
            OfflinePlayer("v2", "قروي 2", OfflineRole.VILLAGER),
            OfflinePlayer("v3", "قروي 3", OfflineRole.VILLAGER),
            OfflinePlayer("v4", "قروي 4", OfflineRole.VILLAGER)
        )
        val afterNight = engine.resolveNight(
            OfflineGameState(players = players, nightVotes = mapOf("wolf" to "hunter"))
        )

        assertEquals("hunter", afterNight.pendingHunterId)
        assertEquals(OfflinePhase.DAY, afterNight.phase)
        var rejected = false
        try {
            engine.beginVoting(afterNight)
        } catch (_: IllegalStateException) {
            rejected = true
        }
        assertTrue("Day voting must wait for the hunter's shot", rejected)
    }

    @Test
    fun pendingVoteHunterShotBlocksTheNextNight() {
        val engine = OfflineGameEngine(Random(27))
        val players = listOf(
            OfflinePlayer("wolf", "ذئب", OfflineRole.WEREWOLF),
            OfflinePlayer("hunter", "صياد", OfflineRole.HUNTER),
            OfflinePlayer("v1", "قروي 1", OfflineRole.VILLAGER),
            OfflinePlayer("v2", "قروي 2", OfflineRole.VILLAGER),
            OfflinePlayer("v3", "قروي 3", OfflineRole.VILLAGER),
            OfflinePlayer("v4", "قروي 4", OfflineRole.VILLAGER)
        )
        val afterVote = engine.resolveVote(
            OfflineGameState(
                players = players,
                phase = OfflinePhase.VOTE,
                votes = mapOf(
                    "wolf" to "hunter", "v1" to "hunter", "v2" to "hunter",
                    "v3" to "hunter", "v4" to "hunter"
                )
            )
        )

        assertEquals("hunter", afterVote.pendingHunterId)
        assertEquals(OfflinePhase.NIGHT, afterVote.phase)
        var rejected = false
        try {
            engine.runBotNightActions(afterVote)
        } catch (_: IllegalStateException) {
            rejected = true
        }
        assertTrue("The next night must wait for the hunter's shot", rejected)
    }

    @Test
    fun resolvingNightHunterShotAllowsDayVotingToContinue() {
        val engine = OfflineGameEngine(Random(31))
        val players = listOf(
            OfflinePlayer("wolf", "ذئب", OfflineRole.WEREWOLF),
            OfflinePlayer("hunter", "صياد", OfflineRole.HUNTER),
            OfflinePlayer("v1", "قروي 1", OfflineRole.VILLAGER),
            OfflinePlayer("v2", "قروي 2", OfflineRole.VILLAGER),
            OfflinePlayer("v3", "قروي 3", OfflineRole.VILLAGER),
            OfflinePlayer("v4", "قروي 4", OfflineRole.VILLAGER)
        )
        val afterNight = engine.resolveNight(
            OfflineGameState(players = players, nightVotes = mapOf("wolf" to "hunter"))
        )

        val afterShot = engine.resolveHunterShot(afterNight, "v1")
        val voting = engine.beginVoting(afterShot)

        assertNull(afterShot.pendingHunterId)
        assertEquals(OfflinePhase.DAY, afterShot.phase)
        assertEquals(OfflinePhase.VOTE, voting.phase)
    }

    @Test
    fun resolvingVoteHunterShotAllowsTheNextNightToContinue() {
        val engine = OfflineGameEngine(Random(32))
        val players = listOf(
            OfflinePlayer("wolf", "ذئب", OfflineRole.WEREWOLF),
            OfflinePlayer("hunter", "صياد", OfflineRole.HUNTER),
            OfflinePlayer("v1", "قروي 1", OfflineRole.VILLAGER),
            OfflinePlayer("v2", "قروي 2", OfflineRole.VILLAGER),
            OfflinePlayer("v3", "قروي 3", OfflineRole.VILLAGER),
            OfflinePlayer("v4", "قروي 4", OfflineRole.VILLAGER)
        )
        val afterVote = engine.resolveVote(
            OfflineGameState(
                players = players,
                phase = OfflinePhase.VOTE,
                votes = mapOf("wolf" to "hunter", "v1" to "hunter")
            )
        )

        val afterShot = engine.resolveHunterShot(afterVote, "v1")
        val nextNight = engine.runBotNightActions(afterShot)

        assertNull(afterShot.pendingHunterId)
        assertEquals(OfflinePhase.NIGHT, afterShot.phase)
        assertEquals(OfflinePhase.NIGHT, nextNight.phase)
    }

    @Test
    fun hunterCannotResolveTheSameShotTwice() {
        val engine = OfflineGameEngine(Random(33))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("hunter", "صياد", OfflineRole.HUNTER, isAlive = false),
                OfflinePlayer("wolf", "ذئب", OfflineRole.WEREWOLF),
                OfflinePlayer("v1", "قروي", OfflineRole.VILLAGER)
            ),
            phase = OfflinePhase.DAY,
            pendingHunterId = "hunter"
        )
        val afterShot = engine.resolveHunterShot(state, "wolf")

        var rejected = false
        try {
            engine.resolveHunterShot(afterShot, "v1")
        } catch (_: IllegalStateException) {
            rejected = true
        }

        assertTrue("A resolved hunter shot must not be replayed", rejected)
        assertTrue(afterShot.livingPlayers.any { it.id == "v1" })
    }

    @Test
    fun playerCannotSubmitVoteAgainstThemself() {
        val engine = OfflineGameEngine(Random(28))
        val state = OfflineGameState(
            players = sixPlayers(),
            phase = OfflinePhase.VOTE
        )

        var rejected = false
        try {
            engine.submitVote(state, "v1", "v1")
        } catch (_: IllegalArgumentException) {
            rejected = true
        }

        assertTrue("A player must not vote for themself", rejected)
        assertTrue(state.votes.isEmpty())
    }

    @Test
    fun forgedSelfVotesAreIgnoredDuringVoteResolution() {
        val engine = OfflineGameEngine(Random(29))
        val state = OfflineGameState(
            players = sixPlayers(),
            phase = OfflinePhase.VOTE,
            votes = mapOf(
                "v1" to "v1",
                "v2" to "w1",
                "v3" to "w2",
                "v4" to "v1",
                "w1" to "v2",
                "w2" to "v3"
            )
        )

        val resolved = engine.resolveVote(state)

        assertEquals("Ignoring the self-vote leaves a tie among valid votes",
            6, resolved.livingPlayers.size)
        assertEquals(OfflinePhase.NIGHT, resolved.phase)
        assertTrue(resolved.log.last().contains("تعادل"))
    }

    @Test
    fun deadPlayerCannotCastVote() {
        val engine = OfflineGameEngine(Random(11))
        val state = OfflineGameState(
            players = sixPlayers().map {
                if (it.id == "v4") it.copy(isAlive = false) else it
            },
            phase = OfflinePhase.VOTE
        )

        var rejected = false
        try {
            engine.submitVote(state, "v4", "w1")
        } catch (_: IllegalArgumentException) {
            rejected = true
        }

        assertTrue("A dead player must not be allowed to vote", rejected)
    }

    @Test
    fun customWhiteWolfIsNotRandomlyAssignedBeforeItsOwnNightRulesExist() {
        val engine = OfflineGameEngine(Random(12))

        for (botCount in 5..11) {
            val state = engine.newGame("أنا", (1..botCount).map { "Bot $it" })
            assertFalse(state.players.any { it.role == OfflineRole.WHITE_WOLF })
        }
    }


    @Test
    fun humanWolfCannotTargetAnotherRegularWolf() {
        val engine = OfflineGameEngine(Random(16))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("human", "أنا", OfflineRole.WEREWOLF, isHuman = true),
                OfflinePlayer("wolf", "ذئب آخر", OfflineRole.WEREWOLF),
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER)
            )
        )

        var rejected = false
        try {
            engine.submitHumanNightAction(state, "wolf")
        } catch (_: IllegalArgumentException) {
            rejected = true
        }

        assertTrue("A regular wolf must not target a pack member", rejected)
        assertFalse(state.humanNightActionUsed)
        assertTrue(state.nightVotes.isEmpty())
    }

    @Test
    fun humanWolfCannotTargetWhiteWolf() {
        val engine = OfflineGameEngine(Random(17))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("human", "أنا", OfflineRole.WEREWOLF, isHuman = true),
                OfflinePlayer("white", "الذئب الأبيض", OfflineRole.WHITE_WOLF),
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER)
            )
        )

        var rejected = false
        try {
            engine.submitHumanNightAction(state, "white")
        } catch (_: IllegalArgumentException) {
            rejected = true
        }

        assertTrue("A regular wolf must not target the independent white wolf", rejected)
        assertFalse(state.humanNightActionUsed)
        assertTrue(state.nightVotes.isEmpty())
    }

    @Test
    fun humanWolfCanTargetVillager() {
        val engine = OfflineGameEngine(Random(18))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("human", "أنا", OfflineRole.WEREWOLF, isHuman = true),
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER)
            )
        )

        val acted = engine.submitHumanNightAction(state, "villager")

        assertTrue(acted.humanNightActionUsed)
        assertEquals("villager", acted.nightVotes["human"])
    }

    @Test
    fun whiteWolfCannotSubmitRegularPackNightAction() {
        val engine = OfflineGameEngine(Random(13))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("white", "الذئب الأبيض", OfflineRole.WHITE_WOLF, isHuman = true),
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER)
            )
        )

        var rejected = false
        try {
            engine.submitHumanNightAction(state, "villager")
        } catch (_: IllegalStateException) {
            rejected = true
        }

        assertTrue("White wolf must not use the regular pack vote", rejected)
        assertTrue(state.nightVotes.isEmpty())
    }

    @Test
    fun whiteWolfBotDoesNotCastRegularPackNightVote() {
        val engine = OfflineGameEngine(Random(14))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("white", "الذئب الأبيض", OfflineRole.WHITE_WOLF),
                OfflinePlayer("wolf", "ذئب", OfflineRole.WEREWOLF),
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER)
            )
        )

        val afterBots = engine.runBotNightActions(state)

        assertFalse("White wolf must not be recorded as a pack voter", "white" in afterBots.nightVotes)
        assertTrue(afterBots.nightVotes.keys.all { it == "wolf" })
    }

    @Test
    fun whiteWolfNightVoteCannotEliminateAsRegularPack() {
        val engine = OfflineGameEngine(Random(15))
        val state = OfflineGameState(
            players = listOf(
                OfflinePlayer("white", "الذئب الأبيض", OfflineRole.WHITE_WOLF),
                OfflinePlayer("villager", "قروي", OfflineRole.VILLAGER)
            ),
            nightVotes = mapOf("white" to "villager")
        )

        val resolved = engine.resolveNight(state)

        assertEquals(2, resolved.livingPlayers.size)
        assertEquals(OfflinePhase.DAY, resolved.phase)
        assertNull(resolved.winner)
    }

    @Test
    fun gameStateSurvivesJsonSaveAndRestoreIncludingPendingHunterAction() {
        val original = OfflineGameState(
            players = listOf(
                OfflinePlayer("hunter", "صياد", OfflineRole.HUNTER, isAlive = false),
                OfflinePlayer("wolf", "ذئب", OfflineRole.WEREWOLF),
                OfflinePlayer("seer", "عرّاف", OfflineRole.SEER, isHuman = true)
            ),
            phase = OfflinePhase.DAY,
            day = 4,
            nightTargetId = "wolf",
            nightVotes = mapOf("wolf" to "seer"),
            protectedPlayerId = "seer",
            protectedPlayerIds = setOf("seer"),
            humanNightActionUsed = true,
            votes = mapOf("wolf" to "seer"),
            pendingHunterId = "hunter",
            log = listOf("بدأت المباراة", "خرج الصياد"),
            winner = null
        )
        val json = Json { ignoreUnknownKeys = true }

        val saved = json.encodeToString(original)
        val restored = json.decodeFromString<OfflineGameState>(saved)

        assertEquals(original, restored)
        assertEquals("hunter", restored.pendingHunterId)
        assertEquals(OfflinePhase.DAY, restored.phase)
        assertEquals(4, restored.day)
        assertEquals(mapOf("wolf" to "seer"), restored.votes)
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
