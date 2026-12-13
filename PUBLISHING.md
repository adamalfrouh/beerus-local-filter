# خطوات نشر مصفاة بيروس على GitHub ثم Orion

الموضع الوحيد الذي يحتاج استبدالاً هو `GITHUB_USERNAME` (اسم مستخدمك على GitHub) في ملفي `orion/obtainium-export.json` و`orion/orion-submission.json` والروابط أدناه. اسم المستودع المقترح: `beerus-local-filter` والفرع `main`.

## 1) إنشاء المستودع على GitHub
1. سجّل الدخول بحسابك على github.com واضغط **New repository**.
2. الاسم: `beerus-local-filter`، واختر **Public**.
3. لا تضف README ولا .gitignore ولا License من GitHub (موجودة في المجلد)، ثم **Create repository**.

## 2) دفع المجلد
من حاسوب فيه git، داخل مجلد المستودع:
```
git remote add origin https://github.com/GITHUB_USERNAME/beerus-local-filter.git
git branch -M main
git push -u origin main
```
سيطلب GitHub تسجيل الدخول/توكن عند الدفع؛ أدخله بنفسك ولا تشاركه مع أحد.
بديل من دون git: في صفحة المستودع الفارغ اختر **uploading an existing file** واسحب ملفات المجلد (من دون مجلد `.git`) ثم Commit.

## 3) إنشاء Release v5.0
1. في المستودع: **Releases ← Draft a new release**.
2. Tag: `v5.0`، العنوان: `Beerus Local Filter v5.0`.
3. أرفق ملف `release/beerus-local-filter-v5.apk` (واختيارياً `release/SHA256SUMS.txt`).
4. انشر **Publish release**. يجب أن يحتوي اسم APK على الكلمة المفتاحية `beerus-local-filter`.

## 4) روابط الأيقونة واللقطات (بعد الدفع)
- الأيقونة: `https://raw.githubusercontent.com/GITHUB_USERNAME/beerus-local-filter/main/assets/icon.png`
- لقطة 1: `https://raw.githubusercontent.com/GITHUB_USERNAME/beerus-local-filter/main/assets/screenshots/1.png`
- لقطة 2: `https://raw.githubusercontent.com/GITHUB_USERNAME/beerus-local-filter/main/assets/screenshots/2.png`
- لقطة 3: `https://raw.githubusercontent.com/GITHUB_USERNAME/beerus-local-filter/main/assets/screenshots/3.png`

## 5) الإرسال إلى Orion
1. استبدل `GITHUB_USERNAME` باسمك في ملفي `orion/`.
2. في Orion افتح إرسال تطبيق والصق محتوى `orion/obtainium-export.json` في حقل Obtainium JSON (أو الأفضل: أضف المستودع أولاً إلى Obtainium من رابطه وصدّر إعداداته الحقيقية والصقها).
3. الصق رابط الأيقونة أعلاه، والكلمة المفتاحية `beerus-local-filter`، والوصف الإنجليزي من README.
4. الصق روابط اللقطات الثلاث في قسم لقطات الشاشة وتحقق من المعاينة 3/3.
5. اضغط **إنشاء GitHub Issue**، سجّل الدخول بحسابك، راجع البيانات المعبأة من دون تعديل JSON يدوياً، ثم أنشئ Issue.
6. بعد القبول وظهور التطبيق في Orion، انسخ شارة README من صفحة التطبيق إلى README المستودع.
