package com.sapogames.wolfcastle

import io.github.jan.supabase.createSupabaseClient
import android.content.Intent
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.auth.handleDeeplinks
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.realtime.Realtime
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * Public mobile client only. The publishable key is supplied by the build environment;
 * never place a service-role or secret key in this Android application.
 */
object WolfCastleBackend {
    val authSuccessEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val authErrorEvents = MutableSharedFlow<String>(extraBufferCapacity = 1)

    val client by lazy {
        createSupabaseClient(
            supabaseUrl = BuildConfig.SUPABASE_URL,
            supabaseKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        ) {
            install(Auth) {
                scheme = "wolfcastle"
                host = "login"
                flowType = FlowType.PKCE
            }
            install(Postgrest)
            install(Functions)
            install(Realtime)
        }
    }

    fun handleAuthIntent(intent: Intent) {
        client.handleDeeplinks(
            intent = intent,
            onSessionSuccess = { authSuccessEvents.tryEmit(Unit) },
            onError = { error ->
                authErrorEvents.tryEmit(error.message ?: "تعذر إكمال تسجيل الدخول بواسطة Google.")
            }
        )
    }

    fun isConfigured(): Boolean =
        BuildConfig.SUPABASE_URL.startsWith("https://") &&
            BuildConfig.SUPABASE_PUBLISHABLE_KEY.startsWith("sb_publishable_")
}
