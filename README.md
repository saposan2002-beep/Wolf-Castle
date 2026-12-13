# Wolf Castle

مشروع لعبة اجتماعية بنظام المستذئبين. يحتوي المستودع حالياً على عميل Android تجريبي للمحادثة الصوتية باستخدام LiveKit وSupabase؛ ولا يمثل بعدُ تطبيق اللعبة الكامل.

## Android voice client

المشروع في `android-voice-client/`.

- اسم التطبيق: Wolf Castle
- Android application ID: `com.wolfcastle.app`
- يتطلب Java 17 وAndroid SDK 35.
- إعدادات Supabase العامة موجودة في `android-voice-client/gradle.properties`.
- لا تضع مفاتيح Supabase service-role أو أسرار LiveKit في المستودع أو داخل APK.

## Build APK

افتح تبويب **Actions** واختر **Build Wolf Castle APK**. بعد نجاح التشغيل، نزّل artifact باسم `wolf-castle-debug-apk`. هذه نسخة Debug للاختبار وليست نسخة Release موقّعة.

## Backend status

يتطلب تشغيل الصوت الحي نشر Supabase Edge Function باسم `livekit-token` وإعداد أسرار LiveKit وسياسات قاعدة البيانات. ملفات Android وحدها لا تتضمن كود الخادم أو مخطط قاعدة البيانات. يجب التحقق من هذه المكونات قبل اعتبار الدردشة الصوتية جاهزة.

## Repository layout

- `android-voice-client/`: عميل Android للصوت.
- `wolvesville-voice-integration-v0.1.2-github-actions.zip`: نسخة ZIP الأصلية محفوظة كنسخة احتياطية.
- `.github/workflows/build-apk.yml`: بناء APK عبر GitHub Actions.
