package com.sapogames.wolfcastle

import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class PublicRoom(
    val id: String,
    val name: String,
    @SerialName("host_name") val hostName: String,
    @SerialName("member_count") val memberCount: Int,
    @SerialName("max_players") val maxPlayers: Int,
    val status: String,
    @SerialName("is_locked") val isLocked: Boolean = false
)

@Serializable
data class FriendRequestRow(
    val id: String,
    @SerialName("sender_id") val senderId: String,
    @SerialName("receiver_id") val receiverId: String,
    val status: String,
    @SerialName("created_at") val createdAt: String
)

@Serializable
private data class FriendshipRow(
    @SerialName("friend_id") val friendId: String
)

@Serializable
data class SocialPlayer(
    val id: String,
    @SerialName("player_id") val playerId: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("avatar_emoji") val avatarEmoji: String = "😀",
    val bio: String = "",
    @SerialName("avatar_frame") val avatarFrame: String = "هالة بنفسجية",
    @SerialName("cover_theme") val coverTheme: String = "قلعة الليل",
    @SerialName("player_title") val playerTitle: String = "رحّالة جديد"
)

@Serializable
private data class CreateRoomParams(
    @SerialName("p_name") val name: String,
    @SerialName("p_max_players") val maxPlayers: Int,
    @SerialName("p_discussion_seconds") val discussionSeconds: Int,
    @SerialName("p_voting_seconds") val votingSeconds: Int,
    @SerialName("p_night_seconds") val nightSeconds: Int,
    @SerialName("p_tie_rule") val tieRule: String,
    @SerialName("p_password") val password: String? = null
)

@Serializable
private data class JoinRoomParams(
    @SerialName("p_room_id") val roomId: String,
    @SerialName("p_password") val password: String? = null
)

@Serializable
data class RoomInviteRow(
    val id: String,
    @SerialName("room_id") val roomId: String,
    @SerialName("sender_id") val senderId: String,
    @SerialName("expires_at") val expiresAt: String
)

@Serializable
private data class SendRoomInviteParams(
    @SerialName("p_room_id") val roomId: String,
    @SerialName("p_receiver_id") val receiverId: String
)

@Serializable
private data class AcceptRoomInviteParams(
    @SerialName("p_invite_id") val inviteId: String
)

@Serializable
private data class RoomIdParams(@SerialName("p_room_id") val roomId: String)

@Serializable
private data class RoomSetupIdParams(@SerialName("p_room") val roomId: String)

@Serializable
private data class RoomHostRow(@SerialName("host_id") val hostId: String)

@Serializable
data class RoomMemberRow(
    @SerialName("user_id") val userId: String,
    @SerialName("seat_no") val seatNo: Int? = null,
    @SerialName("is_ready") val isReady: Boolean = false
)

@Serializable
private data class RoomSetupParams(
    @SerialName("p_room") val roomId: String,
    @SerialName("p_random") val randomMode: Boolean,
    @SerialName("p_counts") val counts: JsonObject
)

@Serializable
private data class RoomSetupCheckParams(
    @SerialName("p_room") val roomId: String,
    @SerialName("p_for_start") val forStart: Boolean = false
)

@Serializable
private data class RoomReadyParams(
    @SerialName("p_room_id") val roomId: String,
    @SerialName("p_ready") val ready: Boolean
)

@Serializable
data class GameSessionState(
    val id: String,
    val phase: String,
    @SerialName("round_no") val roundNo: Int = 1,
    @SerialName("phase_ends_at") val phaseEndsAt: String? = null
)

@Serializable
data class SessionPlayerRow(
    @SerialName("user_id") val userId: String,
    @SerialName("seat_no") val seatNo: Int,
    val alive: Boolean
)

@Serializable
data class GameEventRow(
    val id: Long,
    @SerialName("session_id") val sessionId: String,
    @SerialName("round_no") val roundNo: Int,
    val kind: String,
    val message: String,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class GameResultPlayer(
    @SerialName("user_id") val userId: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("seat_no") val seatNo: Int,
    val alive: Boolean,
    @SerialName("role_key") val roleKey: String
)

@Serializable
data class GameResults(
    val winner: String? = null,
    @SerialName("winner_users") val winnerUsers: List<String> = emptyList(),
    val players: List<GameResultPlayer> = emptyList()
)

@Serializable
private data class SeerInspectionParams(
    @SerialName("p_sid") val sessionId: String,
    @SerialName("p_target") val targetId: String
)

@Serializable
private data class GameVoteParams(
    @SerialName("p_sid") val sessionId: String,
    @SerialName("p_target") val targetId: String
)

@Serializable
private data class WitchActionParams(
    @SerialName("p_sid") val sessionId: String,
    @SerialName("p_potion") val potion: String,
    @SerialName("p_target") val targetId: String? = null
)

@Serializable
private data class RoleActionParams(
    @SerialName("p_sid") val sessionId: String,
    @SerialName("p_action") val action: String,
    @SerialName("p_target") val targetId: String? = null
)

@Serializable
private data class CupidLinkParams(
    @SerialName("p_sid") val sessionId: String,
    @SerialName("p_first") val firstId: String,
    @SerialName("p_second") val secondId: String
)

@Serializable
private data class MediumAskParams(
    @SerialName("p_sid") val sessionId: String,
    @SerialName("p_dead_player") val deadPlayerId: String,
    @SerialName("p_question") val question: String
)

@Serializable
private data class SessionIdParams(@SerialName("p_sid") val sessionId: String)

@Serializable
data class PendingRoleAction(
    @SerialName("id") val actionId: Long,
    val kind: String,
    val candidates: List<String>? = null,
    @SerialName("round") val roundNo: Int
)

@Serializable
private data class ResolvePendingActionParams(
    @SerialName("p_sid") val sessionId: String,
    @SerialName("p_action_id") val actionId: Long,
    @SerialName("p_target") val targetId: String
)

@Serializable
private data class ResolveLeaderTiebreakParams(
    @SerialName("p_sid") val sessionId: String,
    @SerialName("p_action_id") val actionId: Long,
    @SerialName("p_target") val targetId: String
)

@Serializable
private data class PlayerIdParams(@SerialName("p_player_id") val playerId: String)

@Serializable
private data class RespondFriendParams(
    @SerialName("p_request_id") val requestId: String,
    @SerialName("p_accept") val accept: Boolean
)

/**
 * Social and room operations use the database's validated RPC functions.
 * This avoids granting direct INSERT access to protected social/game tables.
 */
class WolfCastleSocialRepository {
    private val client get() = WolfCastleBackend.client

    private fun requireSignedIn(): String =
        client.auth.currentUserOrNull()?.id ?: error("سجّل الدخول أولاً للمتابعة.")

    fun currentUserId(): String = requireSignedIn()

    suspend fun listPublicRooms(): List<PublicRoom> {
        requireSignedIn()
        return client.postgrest.rpc("list_public_rooms_v2").decodeList<PublicRoom>()
    }

    suspend fun createRoom(
        name: String,
        maxPlayers: Int = 12,
        discussionSeconds: Int = 120,
        votingSeconds: Int = 30,
        nightSeconds: Int = 60,
        tieRule: String = "revote",
        password: String? = null
    ): String {
        requireSignedIn()
        require(name.trim().length in 2..40) { "اسم الغرفة يجب أن يتراوح بين حرفين و40 حرفاً." }
        require(maxPlayers in 2..20) { "عدد المقاعد يجب أن يكون بين 2 و20." }
        require(discussionSeconds in 30..900) { "مدة النقاش غير صالحة." }
        require(votingSeconds in 10..300) { "مدة التصويت غير صالحة." }
        require(nightSeconds in 15..300) { "مدة الليل غير صالحة." }
        require(tieRule in setOf("revote", "none")) { "قاعدة التعادل غير صالحة." }

        require(password == null || password.length in 4..64) { "كلمة مرور الغرفة يجب أن تكون بين 4 و64 حرفاً." }
        return client.postgrest.rpc(
            "create_room_with_options",
            CreateRoomParams(name.trim(), maxPlayers, discussionSeconds, votingSeconds, nightSeconds, tieRule, password?.takeIf { it.isNotBlank() })
        ).decodeAs<String>()
    }

    suspend fun joinRoom(roomId: String, password: String? = null) {
        requireSignedIn()
        client.postgrest.rpc("join_room_with_password", JoinRoomParams(roomId, password))
    }

    suspend fun leaveRoom(roomId: String) {
        requireSignedIn()
        client.postgrest.rpc("leave_room", RoomIdParams(roomId))
    }

    suspend fun leaveGame(sessionId: String) {
        requireSignedIn()
        client.postgrest.rpc("leave_game", SessionIdParams(sessionId))
    }

    suspend fun heartbeatGame(sessionId: String) {
        requireSignedIn()
        client.postgrest.rpc("game_heartbeat", SessionIdParams(sessionId))
    }

    suspend fun sendRoomInvite(roomId: String, friendId: String): String {
        requireSignedIn()
        return client.postgrest.rpc(
            "send_room_invite",
            SendRoomInviteParams(roomId, friendId)
        ).decodeAs<String>()
    }

    suspend fun loadIncomingRoomInvites(): List<RoomInviteRow> {
        val userId = requireSignedIn()
        return client.from("room_invites").select {
            filter { eq("receiver_id", userId) }
        }.decodeList<RoomInviteRow>().filter { invite ->
            runCatching {
                java.time.OffsetDateTime.parse(invite.expiresAt).isAfter(java.time.OffsetDateTime.now())
            }.getOrDefault(false)
        }
    }

    suspend fun acceptRoomInvite(inviteId: String): PublicRoom {
        requireSignedIn()
        return client.postgrest.rpc(
            "join_room_with_invitation",
            AcceptRoomInviteParams(inviteId)
        ).decodeList<PublicRoom>().single()
    }

    suspend fun setRoomReady(roomId: String, ready: Boolean) {
        requireSignedIn()
        client.postgrest.rpc("set_room_ready", RoomReadyParams(roomId, ready))
    }

    suspend fun loadRoomMembers(roomId: String): List<RoomMemberRow> {
        requireSignedIn()
        return client.from("room_members").select {
            filter { eq("room_id", roomId) }
        }.decodeList<RoomMemberRow>().sortedBy { it.seatNo ?: Int.MAX_VALUE }
    }

    /**
     * Read the authoritative room owner from rooms.host_id.
     * Seat numbers are presentation/order data and may change when the host leaves.
     */
    suspend fun isRoomHost(roomId: String): Boolean {
        val userId = requireSignedIn()
        val visibleRoom = client.from("rooms").select {
            filter { eq("id", roomId) }
        }.decodeList<RoomHostRow>().firstOrNull()
        return visibleRoom?.hostId == userId
    }

    suspend fun loadRoomSetup(roomId: String): JsonObject {
        requireSignedIn()
        return client.postgrest.rpc("get_room_setup", RoomSetupIdParams(roomId)).decodeAs<JsonObject>()
    }

    suspend fun saveRoomSetup(roomId: String, randomMode: Boolean, counts: JsonObject): JsonObject {
        requireSignedIn()
        return client.postgrest.rpc("save_room_setup", RoomSetupParams(roomId, randomMode, counts)).decodeAs<JsonObject>()
    }

    suspend fun checkRoomSetup(roomId: String, forStart: Boolean = false): JsonObject {
        requireSignedIn()
        return client.postgrest.rpc("check_room_setup", RoomSetupCheckParams(roomId, forStart)).decodeAs<JsonObject>()
    }

    suspend fun startGame(roomId: String): String {
        requireSignedIn()
        return client.postgrest.rpc("start_game", RoomIdParams(roomId)).decodeAs<String>()
    }

    /** Find the latest unfinished match for a room so every lobby member can enter it. */
    suspend fun loadActiveGameSessionForRoom(roomId: String): String? {
        requireSignedIn()
        return client.from("game_sessions").select {
            filter {
                eq("room_id", roomId)
                neq("phase", "finished")
            }
            order("created_at", io.github.jan.supabase.postgrest.query.Order.DESCENDING)
            limit(1)
        }.decodeList<GameSessionState>().firstOrNull()?.id
    }

    suspend fun advancePhase(sessionId: String) {
        requireSignedIn()
        client.postgrest.rpc("advance_phase", SessionIdParams(sessionId))
    }

    suspend fun loadMyPendingActions(sessionId: String): List<PendingRoleAction> {
        requireSignedIn()
        // Use the already-deployed, owner-scoped RPC. It returns only unresolved
        // actions belonging to auth.uid(); no direct SELECT on pending_actions.
        return client.postgrest.rpc("my_pending_actions", SessionIdParams(sessionId))
            .decodeList<PendingRoleAction>()
    }

    suspend fun resolvePendingAction(sessionId: String, actionId: Long, targetId: String) {
        requireSignedIn()
        client.postgrest.rpc(
            "resolve_pending_action",
            ResolvePendingActionParams(sessionId, actionId, targetId)
        )
    }

    suspend fun resolveLeaderTiebreak(sessionId: String, actionId: Long, targetId: String) {
        requireSignedIn()
        client.postgrest.rpc(
            "resolve_leader_tiebreak",
            ResolveLeaderTiebreakParams(sessionId, actionId, targetId)
        )
    }

    suspend fun loadGameSession(sessionId: String): GameSessionState {
        requireSignedIn()
        return client.from("game_sessions").select {
            filter { eq("id", sessionId) }
        }.decodeSingle<GameSessionState>()
    }

    suspend fun loadSessionPlayers(sessionId: String): List<SessionPlayerRow> {
        requireSignedIn()
        return client.from("session_players").select {
            filter { eq("session_id", sessionId) }
        }.decodeList<SessionPlayerRow>().sortedBy { it.seatNo }
    }

    suspend fun loadGameEvents(sessionId: String): List<GameEventRow> {
        requireSignedIn()
        return client.from("game_events").select {
            filter { eq("session_id", sessionId) }
        }.decodeList<GameEventRow>().sortedByDescending { it.createdAt }.take(30)
    }

    suspend fun loadMyRole(sessionId: String): JsonObject? {
        requireSignedIn()
        return client.postgrest.rpc("my_role", SessionIdParams(sessionId)).decodeAs<JsonObject>()
    }

    suspend fun loadSeerInspectedRole(sessionId: String, targetId: String): String {
        requireSignedIn()
        return client.postgrest.rpc(
            "seer_inspected_role",
            SeerInspectionParams(sessionId, targetId)
        ).decodeAs<String>()
    }

    suspend fun loadGameResults(sessionId: String): GameResults {
        requireSignedIn()
        return client.postgrest.rpc("game_results", SessionIdParams(sessionId))
            .decodeAs<GameResults>()
    }

    suspend fun castVote(sessionId: String, targetId: String) {
        requireSignedIn()
        client.postgrest.rpc("cast_vote", GameVoteParams(sessionId, targetId))
    }

    suspend fun submitNightAction(sessionId: String, targetId: String): JsonObject {
        requireSignedIn()
        return client.postgrest.rpc("submit_night_action", GameVoteParams(sessionId, targetId)).decodeAs<JsonObject>()
    }

    suspend fun useWitchPotion(sessionId: String, potion: String, targetId: String? = null): JsonObject {
        requireSignedIn()
        require(potion in setOf("sleep", "poison")) { "اختيار الجرعة غير صالح." }
        return client.postgrest.rpc("witch_action", WitchActionParams(sessionId, potion, targetId)).decodeAs<JsonObject>()
    }

    suspend fun useWhiteWolfAction(sessionId: String, action: String, targetId: String) {
        requireSignedIn()
        require(action in setOf("pack", "hunt")) { "نوع الهجوم غير صالح." }
        client.postgrest.rpc("white_wolf_action", RoleActionParams(sessionId, action, targetId))
    }

    suspend fun useArsonistAction(sessionId: String, action: String, targetId: String? = null) {
        requireSignedIn()
        require(action in setOf("fuel", "ignite")) { "اختيار الحارق غير صالح." }
        client.postgrest.rpc("arsonist_action", RoleActionParams(sessionId, action, targetId))
    }

    suspend fun linkCupidPlayers(sessionId: String, firstId: String, secondId: String) {
        requireSignedIn()
        require(firstId != secondId) { "اختر لاعبين مختلفين." }
        client.postgrest.rpc("cupid_link", CupidLinkParams(sessionId, firstId, secondId))
    }

    suspend fun useLittleGirlSpy(sessionId: String): JsonObject {
        requireSignedIn()
        return client.postgrest.rpc("little_girl_spy", SessionIdParams(sessionId)).decodeAs<JsonObject>()
    }

    suspend fun askMedium(sessionId: String, deadPlayerId: String, question: String): JsonObject {
        requireSignedIn()
        require(question in setOf("team", "is_wolf", "role")) { "نوع السؤال غير صالح." }
        return client.postgrest.rpc("medium_ask", MediumAskParams(sessionId, deadPlayerId, question)).decodeAs<JsonObject>()
    }

    suspend fun sendFriendRequest(playerId: String): String {
        requireSignedIn()
        require(playerId.trim().length in 3..24) { "معرّف اللاعب غير صالح." }
        return client.postgrest.rpc("send_friend_request", PlayerIdParams(playerId.trim())).decodeAs<String>()
    }

    suspend fun loadIncomingFriendRequests(): List<FriendRequestRow> {
        val userId = requireSignedIn()
        return client.from("friend_requests").select {
            filter {
                eq("receiver_id", userId)
                eq("status", "pending")
            }
        }.decodeList<FriendRequestRow>()
    }

    suspend fun respondToFriendRequest(requestId: String, accept: Boolean) {
        requireSignedIn()
        client.postgrest.rpc("respond_friend_request", RespondFriendParams(requestId, accept))
    }

    suspend fun loadFriends(): List<SocialPlayer> {
        val userId = requireSignedIn()
        val links = client.from("friendships").select {
            filter { eq("user_id", userId) }
        }.decodeList<FriendshipRow>()
        val friendIds = links.map { it.friendId }
        if (friendIds.isEmpty()) return emptyList()

        return client.from("profiles").select {
            filter { isIn("id", friendIds) }
        }.decodeList<SocialPlayer>()
    }

    suspend fun findPlayersByIds(ids: List<String>): List<SocialPlayer> {
        requireSignedIn()
        if (ids.isEmpty()) return emptyList()
        return client.from("profiles").select {
            filter { isIn("id", ids.distinct()) }
        }.decodeList<SocialPlayer>()
    }
}
