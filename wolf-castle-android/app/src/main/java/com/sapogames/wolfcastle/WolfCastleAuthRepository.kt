package com.sapogames.wolfcastle

import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.signInWith
import io.github.jan.supabase.auth.signUpWith
import io.github.jan.supabase.postgrest.from
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class PlayerProfile(
    val id: String,
    @SerialName("player_id") val playerId: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("avatar_emoji") val avatarEmoji: String = "😀"
)

class WolfCastleAuthRepository {
    private val client get() = WolfCastleBackend.client

    suspend fun signIn(email: String, password: String): PlayerProfile {
        check(WolfCastleBackend.isConfigured()) { "إعداد مفتاح Supabase غير مكتمل في إعدادات البناء." }
        client.auth.signInWith(Email) {
            this.email = email.trim()
            this.password = password
        }
        return loadMyProfile()
    }

    suspend fun signUp(displayName: String, email: String, password: String): PlayerProfile {
        check(WolfCastleBackend.isConfigured()) { "إعداد مفتاح Supabase غير مكتمل في إعدادات البناء." }
        client.auth.signUpWith(Email) {
            this.email = email.trim()
            this.password = password
            data = buildJsonObject { put("display_name", displayName.trim()) }
        }
        return loadMyProfile()
    }

    suspend fun sendPasswordRecovery(email: String) {
        check(WolfCastleBackend.isConfigured()) { "إعداد مفتاح Supabase غير مكتمل في إعدادات البناء." }
        client.auth.resetPasswordForEmail(email = email.trim())
    }

    suspend fun loadMyProfile(): PlayerProfile {
        val userId = client.auth.currentUserOrNull()?.id
            ?: error("لم يتم العثور على جلسة تسجيل دخول نشطة.")
        return client.from("profiles").select {
            filter { eq("id", userId) }
        }.decodeSingle<PlayerProfile>()
    }

    suspend fun updateDisplayName(displayName: String): PlayerProfile {
        require(displayName.trim().length in 2..24) { "يجب أن يتراوح اسم اللاعب بين حرفين و24 حرفاً." }
        val userId = client.auth.currentUserOrNull()?.id
            ?: error("انتهت جلسة الدخول. سجّل الدخول مجدداً.")
        client.from("profiles").update({
            set("display_name", displayName.trim())
        }) {
            filter { eq("id", userId) }
        }
        return loadMyProfile()
    }

    suspend fun signOut() {
        client.auth.signOut()
    }
}
