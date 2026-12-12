# Liquid Glass Xposed (Code Assist Ready)

إضافة LSPosed + Root لتطبيق نمط الزجاج المائي (iOS Liquid Glass) على واجهة أندرويد (الإشعارات، لوحة التحكم السريع، شريط Dock، أزرار شاشة القفل، لوحة الصوت، والنوافذ المنبثقة).

## خطوات البناء من الهاتف عبر تطبيق Code Assist
1. فك الضغط عن مجلد `LiquidGlassXposed` في ذاكرة الهاتف الداخلية (مثل `Download/LiquidGlassXposed`).
2. افتح تطبيق **Code Assist** على هاتفك واختر **Open Project** ثم حدد مجلد `LiquidGlassXposed`.
3. انتظر انتهاء Gradle Sync (يتطلب اتصال بالإنترنت في أول مرة لتحميل `de.robv.android.xposed:api:82` ومكتبات AndroidX).
4. اضغط زر **Build / Run** لبناء ملف `app-debug.apk` وتثبيته مباشرة على الهاتف.

## التفعيل في LSPosed
1. افتح تطبيق **LSPosed Manager** -> **Modules** -> فعّل **Liquid Glass**.
2. تأكد من تحديد النطاقات التالية:
   - `System UI` (`com.android.systemui`)
   - `System Framework` (`android`)
   - اللانشر الخاص بك (Pixel Launcher / Launcher3 / MIUI Home / OneUI Home)
3. افتح تطبيق **Liquid Glass** واضغط **تفعيل ضبابية النظام عبر Root** ثم **إعادة تشغيل واجهة النظام**.
