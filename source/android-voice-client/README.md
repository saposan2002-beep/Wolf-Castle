# Wolvesville Voice Android starter

تطبيق Android مستقل لتجربة الصوت باستخدام LiveKit وSupabase. هذا المشروع لا ي patch ملف XAPK الأصلي ولا يغيّر قاعدة البيانات.

## الإعداد
- يتطلب JDK 17+ وAndroid SDK وGradle.
- تم ضبط `SUPABASE_URL` و`SUPABASE_PUBLISHABLE_KEY` في `gradle.properties` بقيم العميل العامة. لا تضع أي service-role أو LiveKit API secret داخل التطبيق.
- يستخدم التطبيق Edge Function الموجودة مسبقاً: `/functions/v1/livekit-token`؛ لا يحتاج إلى Node gateway منفصل.
- سجّل الدخول بحساب Supabase ثم اختر غرفة الانتظار وأدخل Room UUID، أو اختر مباراة جارية وأدخل Session UUID.
- في المباراة، يقرأ التطبيق مرحلة `game_sessions.phase` كل 2.5 ثانية ويستدعي `action=sync` عند تغيرها لإعادة تطبيق صلاحيات النشر الصوتي.

## حدود التحقق
لم يتم بناء APK أو إجراء اتصال LiveKit حي في بيئة البناء الحالية لعدم توفر Android SDK/Gradle wrapper. يلزم اختبار فعلي على جهاز Android والتحقق من صلاحيات الميكروفون وإعدادات أسرار LiveKit داخل Supabase.

## Cloud build with GitHub Actions

The repository includes `.github/workflows/android-apk.yml`. Push the project to a GitHub repository, then open **Actions → Build Android APK → Run workflow**. The workflow installs Java 17, Gradle 8.9, and Android SDK 35, builds `app-debug.apk`, and uploads it as the `wolvesville-voice-debug-apk` artifact. Download the artifact from the completed workflow run.

The Supabase publishable key in `gradle.properties` is intended for client use. Never add a Supabase service-role key or LiveKit API secret to this repository or APK.
