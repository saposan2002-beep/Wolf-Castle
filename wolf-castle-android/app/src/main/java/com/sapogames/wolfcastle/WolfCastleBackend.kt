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
import kotlin.time.Duration.Companion.seconds

/**
 * Public mobile client only. The publishable key is supplied by the build environment;
 * never place a service-role or secret key in this Android application.
 */
object WolfCastleBackend {
    val authSuccessEvents = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)

    val client by lazy {
        createSupabaseClient(
            supabaseUrl = BuildConfig.SUPABASE_URL,
            supabaseKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        ) {
            install(Auth) {
                scheme = "com.sapogames.wolfcastle"
                host = "login"
                flowType = FlowType.PKCE
            }
            requestTimeout = 30.seconds
            install(Postgrest)
            install(Functions)
            install(Realtime)
        }
    }

    fun handleAuthIntent(intent: Intent) {
        client.handleDeeplinks(
            intent = intent,
            onSessionSuccess = { authSuccessEvents.tryEmit(Unit) }
        )
    }

    fun isConfigured(): Boolean =
        BuildConfig.SUPABASE_URL.startsWith("https://") &&
            BuildConfig.SUPABASE_PUBLISHABLE_KEY.startsWith("sb_publishable_")
}
