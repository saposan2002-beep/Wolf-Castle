package com.sapogames.wolfcastle

import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.postgrest.from
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class PlayerProfile(
    val id: String,
    @SerialName("player_id") val playerId: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("avatar_emoji") val avatarEmoji: String = "😀",
    val bio: String = "",
    @SerialName("avatar_frame") val avatarFrame: String = "إطار برونزي",
    @SerialName("cover_theme") val coverTheme: String = "قلعة الليل",
    @SerialName("player_title") val playerTitle: String = "رحّالة جديد"
)

class WolfCastleAuthRepository {
    private val client get() = WolfCastleBackend.client

    suspend fun signIn(email: String, password: String): PlayerProfile {
        check(WolfCastleBackend.isConfigured()) { "إعداد مفتاح Supabase غير مكتمل في إعدادات البناء." }
        client.auth.signInWith(Email) {
            this.email = email.trim()
            this.password = password
        }
        if (client.auth.currentUserOrNull() == null) {
            error("تم إرسال طلب الدخول لكن لم تُنشأ جلسة نشطة. تحقق من تأكيد البريد الإلكتروني ثم حاول تسجيل الدخول مجدداً.")
        }
        return loadMyProfile()
    }

    suspend fun signInWithGoogle() {
        check(WolfCastleBackend.isConfigured()) { "إعداد مفتاح Supabase غير مكتمل في إعدادات البناء." }
        client.auth.signInWith(Google)
    }

    suspend fun signUp(displayName: String, email: String, password: String): PlayerProfile? {
        check(WolfCastleBackend.isConfigured()) { "إعداد مفتاح Supabase غير مكتمل في إعدادات البناء." }
        client.auth.signUpWith(Email) {
            this.email = email.trim()
            this.password = password
            data = buildJsonObject { put("display_name", displayName.trim()) }
        }
        // Email confirmation is enabled by default on hosted Supabase projects.
        // A successful signup without a session is expected: ask the player to verify email.
        if (client.auth.currentUserOrNull() == null) return null
        return loadMyProfile()
    }

    suspend fun sendPasswordRecovery(email: String) {
        check(WolfCastleBackend.isConfigured()) { "إعداد مفتاح Supabase غير مكتمل في إعدادات البناء." }
        client.auth.resetPasswordForEmail(email = email.trim())
    }

    suspend fun loadMyProfile(): PlayerProfile {
        val userId = client.auth.currentUserOrNull()?.id
            ?: error("لا توجد جلسة دخول نشطة حالياً. سجّل الدخول بالبريد وكلمة المرور، وإذا كنت تسجل حساباً جديداً فأكّد بريدك أولاً.")
        val profile = client.from("profiles").select {
            filter { eq("id", userId) }
        }.decodeSingle<PlayerProfile>()

        // Google identities normally provide full_name/name rather than display_name.
        // The auth trigger creates the profile first; fill its display name from trusted
        // provider metadata if the trigger had to use the generic fallback.
        if (profile.displayName == "لاعب جديد") {
            val user = client.auth.currentUserOrNull()
            val metadata = user?.userMetadata
            val providerName = listOf("display_name", "full_name", "name")
                .firstNotNullOfOrNull { key ->
                    metadata?.get(key)?.jsonPrimitive?.contentOrNull
                        ?.trim()
                        ?.takeIf { it.length in 2..24 }
                }
            val emailName = user?.email?.substringBefore("@")
                ?.trim()
                ?.takeIf { it.length in 2..24 }
            val displayName = providerName ?: emailName
            if (displayName != null) {
                client.from("profiles").update({
                    set("display_name", displayName)
                }) {
                    filter { eq("id", userId) }
                }
                return profile.copy(displayName = displayName)
            }
        }
        return profile
    }

    suspend fun updateProfile(
        displayName: String,
        bio: String,
        avatarEmoji: String,
        avatarFrame: String,
        coverTheme: String,
        playerTitle: String
    ): PlayerProfile {
        val cleanName = displayName.trim()
        val cleanBio = bio.trim()
        require(cleanName.length in 2..24) { "يجب أن يتراوح اسم اللاعب بين حرفين و24 حرفاً." }
        require(cleanBio.length <= 90) { "النبذة يجب ألا تتجاوز 90 حرفاً." }
        require(avatarEmoji in setOf("😀", "🐺", "🌙", "🦊", "🛡")) { "الأفاتار المختار غير مدعوم." }
        require(avatarFrame in setOf("إطار برونزي", "إطار فضي")) { "الإطار المختار غير مدعوم." }
        require(coverTheme in setOf("قلعة الليل", "الغابة الضبابية")) { "الغلاف المختار غير مدعوم." }
        require(playerTitle in setOf("رحّالة جديد", "حارس القلعة", "صيّاد الظلال")) { "اللقب المختار غير مدعوم." }

        val userId = client.auth.currentUserOrNull()?.id
            ?: error("انتهت جلسة الدخول. سجّل الدخول مجدداً.")
        client.from("profiles").update({
            set("display_name", cleanName)
            set("bio", cleanBio)
            set("avatar_emoji", avatarEmoji)
            set("avatar_frame", avatarFrame)
            set("cover_theme", coverTheme)
            set("player_title", playerTitle)
        }) {
            filter { eq("id", userId) }
        }
        return loadMyProfile()
    }

    suspend fun signOut() {
        client.auth.signOut()
    }
}
