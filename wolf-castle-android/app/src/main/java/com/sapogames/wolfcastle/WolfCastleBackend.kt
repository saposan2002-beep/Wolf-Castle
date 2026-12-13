package com.sapogames.wolfcastle

import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.postgrest.Postgrest

/**
 * Public mobile client only. The publishable key is supplied by the build environment;
 * never place a service-role or secret key in this Android application.
 */
object WolfCastleBackend {
    val client by lazy {
        createSupabaseClient(
            supabaseUrl = BuildConfig.SUPABASE_URL,
            supabaseKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY
        ) {
            install(Auth)
            install(Postgrest)
        }
    }

    fun isConfigured(): Boolean = BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()
}
