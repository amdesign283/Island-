الجزيرة الديناميكية - النسخة 2

أولاً: بناء الـ APK (من غير Android Studio)
1) حساب مجاني على github.com ثم Repository جديد باسم island (Public)
2) Add file > Upload files، ارفع كل اللي جوه فولدر island (بما فيها فولدر .github وملف app/island.keystore)
   - لو .github ماظهرش: Add file > Create new file، اكتب الاسم  .github/workflows/build.yml  والصق محتوى الملف
3) تبويب Actions > Build APK > Run workflow
4) بعد 3-5 دقايق نزّل island-apk من Artifacts، فك الضغط، وثبّت app-debug.apk
   (النسخ الجاية بتتثبّت فوق القديمة بدون مسح لأن التوقيع ثابت)

ثانياً: التفعيل على الموبايل
1) افتح التطبيق: فعّل "الوصول للإشعارات" ثم "خدمة الجزيرة (إمكانية الوصول)"
   - لو رمادي: الإعدادات > التطبيقات > الجزيرة > ⋮ > السماح بالإعدادات المقيّدة
2) خيارات المطور > USB debugging (وDisable permission monitoring لو موجود)

ثالثاً: أمر ADB من الكمبيوتر (مرة واحدة)
   adb shell pm grant com.ahmed.island android.permission.WRITE_SECURE_SETTINGS
   بعده افتح التطبيق: هيفعّل الخدمات لوحده، وفعّل مفتاح "قفل فقاعات إشعارات النظام"

رابعاً: عشان ColorOS ميقفلش التطبيق
   البطارية: بدون قيود - التشغيل التلقائي: شغّال - اقفل بطاقة التطبيق في Recents
