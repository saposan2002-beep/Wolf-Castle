# Wolf Castle

مشروع لعبة Werewolf جماعية مع غرف لعب ومحادثة صوتية.

## بنية المستودع

- `android-voice-client/`: تطبيق Android تجريبي لاتصال LiveKit عبر Supabase.
- `.github/workflows/build-apk.yml`: بناء APK تلقائياً على GitHub Actions.
- `wolvesville-voice-integration-v0.1.2-github-actions.zip`: أرشيف المصدر الأصلي المحفوظ كنسخة مرجعية.

## بناء APK للاختبار

1. افتح تبويب **Actions**.
2. اختر **Build Wolf Castle APK**.
3. اضغط **Run workflow** أو افتح آخر تشغيل ناجح.
4. نزّل artifact باسم `wolf-castle-debug-apk`.
5. استخرج الملف `app-debug.apk` وثبّته على جهاز Android.

المتطلبات المستخدمة في البناء: Java 17 وAndroid SDK 35 وGradle 8.9.

## خدمات Supabase

يرتبط المشروع بمشروع Supabase باسم `wolf-castle-online`. يحتوي الخادم على جداول ملفات اللاعبين والغرف وأعضاء الغرف والمباريات والأدوار، إضافة إلى Edge Function باسم `livekit-token`.

تفاصيل عميل الصوت وحدود الاختبار موجودة في [android-voice-client/README.md](android-voice-client/README.md).

## حالة التنفيذ

- [x] نقل مجلد Android إلى جذر المستودع.
- [x] إعداد بناء APK من ملفات المصدر الموجودة في المستودع.
- [x] نجاح بناء Debug APK على GitHub Actions.
- [x] إعداد AndroidX وإعدادات عميل Supabase.
- [ ] اختبار تسجيل الدخول والصوت بين لاعبين على جهازين.
- [ ] ربط تطبيق Android بواجهات الغرف واللعب والأدوار بشكل كامل.
- [ ] تجهيز Release موقّع بمفتاح نشر محفوظ في GitHub Secrets.

**تنبيه:** نجاح بناء APK لا يعني أن الاتصال الصوتي أو جميع وظائف اللعبة اختُبرت فعلياً. النسخة الحالية هي عميل صوتي تجريبي، وليست بعد تطبيق اللعبة الكامل.
