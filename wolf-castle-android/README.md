# Wolf Castle Android

## Supabase configuration

The app uses the public Supabase project URL and publishable key in `app/build.gradle.kts`. Never put a Supabase secret/service-role key or LiveKit API secret in this Android client.

## Sign in with Google

The Android client uses Supabase Auth's Google OAuth flow with PKCE and the app deep link:

`com.sapogames.wolfcastle://login`

Complete the provider setup before testing Google sign-in:

1. In Google Cloud Console, create an OAuth Client ID of type **Web application**.
2. Add the Supabase callback URL as an Authorized redirect URI:
   `https://tgyhaphgvyugwqaumggm.supabase.co/auth/v1/callback`
3. In Supabase Dashboard → Authentication → Sign In / Providers → Google, enable Google and enter the Web Client ID and Client Secret.
4. In Supabase Dashboard → Authentication → URL Configuration → Redirect URLs, add:
   `com.sapogames.wolfcastle://login`
5. Save the provider settings and rebuild/install the Android app.

The Google Client Secret belongs only in Supabase's provider settings. Do not put it in Gradle properties, GitHub source, or the APK.

The sign-in callback is handled by the app's manifest intent filter and Supabase Kotlin Auth's PKCE deep-link handler.

## Build

GitHub Actions workflow: **Build Wolf Castle UI APK**.

It builds the actual source under `wolf-castle-android/`, not the archived ZIP. The workflow uses JDK 17, Android SDK 35 and Gradle 8.9. Maven Central dependencies are resolved through a Google-hosted mirror first to reduce rate-limit failures; duplicate branch builds are serialized by GitHub Actions concurrency.
