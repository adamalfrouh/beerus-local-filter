# مصفاة بيروس المحلية — Beerus Local Filter

![icon](assets/icon.png)

[![Get it on Orion Store](https://raw.githubusercontent.com/RookieEnough/Orion-Store/refs/heads/main/assets/orion-badge.png)](https://rookieenough.github.io/Orion-Data/redirect.html?id=beerus-local-filter)

## العربية

مصفاة بيروس المحلية تطبيق أندرويد عربي يحجب نطاقات الإعلانات والتتبع بتصفية DNS محلياً على الهاتف نفسه، من دون شهادة CA ومن دون فك تشفير HTTPS أو قراءة محتوى الاتصالات. يوجّه VPN محلي طلبات DNS وحدها إلى المصفاة، ويحجب النطاقات المعروفة بقوائم قابلة للتحديث من StevenBlack وAdGuard DNS وOISD وHaGeZi، مع قوائم Firebog اختيارية. فيه ثلاثة أوضاع: العادي، والتعلم، والصارم الذي يمنع كل نطاق غير مسموح افتراضياً، وسجل تشخيص محلي مجمّع بعدّاد تكرار مع بحث وحجب واستثناء وسماح من كل سطر، وخيار ربطه بسيرفر محلي مثل Pi-hole على Raspberry Pi. واجهة عربية عصرية داكنة بكل قسم في نافذة مستقلة وإعدادات مظهر كاملة. بصراحة: تصفية DNS لا تحجب إعلانات يوتيوب أو الإعلانات القادمة من نطاق التطبيق نفسه، وبعض التطبيقات تستعمل DNS مشفراً خاصاً بها فتتجاوزها.

### الميزات
- تصفية DNS محلية على الجهاز عبر VPN محلي يوجّه طلبات DNS وحدها، من دون شهادة CA أو فك HTTPS أو قراءة محتوى الاتصالات.
- قوائم حجب قابلة للتحديث: StevenBlack (قائمة Pi-hole الافتراضية)، AdGuard DNS، OISD Big، HaGeZi Multi PRO، وقوائم Firebog الاختيارية.
- ثلاثة أوضاع: العادي، التعلم، والصارم (منع افتراضي حتى تسمح بالنطاق).
- سجل تشخيص محلي مجمّع بعدّاد تكرار، مع بحث وحجب واستثناء وسماح في الصارم من كل سطر.
- خادم DNS علوي قابل للاختيار، ودعم سيرفر Pi-hole محلي على Raspberry Pi.
- واجهة عربية عصرية RTL، كل قسم في نافذة مستقلة، مع إعدادات مظهر كاملة.

### الحدود بصراحة
تصفية DNS لا تحجب إعلانات يوتيوب ولا الإعلانات القادمة من نطاق التطبيق نفسه، وبعض التطبيقات تستعمل DNS مشفراً خاصاً بها فتتجاوزها. الشريط الإعلاني الفارغ في بعض التطبيقات مساحة يحجزها التطبيق نفسه.

### التنزيل
أحدث إصدار في صفحة Releases. ملف الإصدار v5: `beerus-local-filter-v5.apk`
SHA-256: `49b19fecf355039e324fb6f3d4877a029c83bc92833dbee32f83ae00b7ea7b97`

### البناء من المصدر
يحتاج JDK 17 وAndroid SDK. عيّن `ANDROID_HOME` ثم شغّل `./build.sh`.
من دون مفتاح توقيع ينتج APK غير موقعة؛ عيّن `KEYSTORE` و`KEYSTORE_PASS` و`KEY_PASS` للتوقيع بمفتاحك.
ملاحظة: APK الإصدار الرسمية موقعة بمفتاح بيروس؛ إعادة البناء من المصدر ستكون بتوقيع مختلف ولن تثبّت فوق الرسمية.

## English

Beerus Local Filter is an Arabic Android app that blocks ad and tracking domains with on-device DNS filtering, without a CA certificate, HTTPS interception, or reading your traffic. A local VPN routes only DNS queries to the filter and blocks known domains using updatable StevenBlack, AdGuard DNS, OISD and HaGeZi lists, with optional Firebog lists. It offers Normal, Learning and Strict modes; Strict denies every domain by default until you allow it. A grouped local diagnostic log with repeat counters, search, block, exception and strict-allow actions helps you see exactly what was blocked. It can also use a local Pi-hole server on a Raspberry Pi. The modern dark Arabic interface keeps every section in its own screen with full appearance settings. Honest limits: DNS filtering cannot block YouTube ads or ads served from an app's own domain, and apps using their own encrypted DNS can bypass it.

### Features
- On-device DNS filtering through a local VPN that routes only DNS queries; no CA certificate, no HTTPS interception, no traffic reading.
- Updatable blocklists: StevenBlack (the Pi-hole default), AdGuard DNS, OISD Big, HaGeZi Multi PRO, and optional Firebog lists.
- Three modes: Normal, Learning, and Strict (default-deny until you allow a domain).
- Grouped local diagnostic log with repeat counters, search, block, exception and strict-allow actions.
- Selectable upstream DNS and support for a local Pi-hole server on a Raspberry Pi.
- Modern Arabic RTL interface, every section in its own screen, with full appearance settings.

### Honest limits
DNS filtering cannot block YouTube ads or ads served from an app's own domain, and apps using their own encrypted DNS can bypass it. An empty ad strip in some apps is space reserved by the app itself.

### Download
Latest release on the Releases page. v5 asset: `beerus-local-filter-v5.apk`
SHA-256: `49b19fecf355039e324fb6f3d4877a029c83bc92833dbee32f83ae00b7ea7b97`

### Build from source
Requires JDK 17 and the Android SDK. Set `ANDROID_HOME`, then run `./build.sh`.
Without a signing key it produces an unsigned APK; set `KEYSTORE`, `KEYSTORE_PASS` and `KEY_PASS` to sign with your own key.
Note: the official release APK is signed with the Beerus key; a rebuild from source will have a different signature and will not install over the official one.

## Screenshots
![Home](assets/screenshots/1.png)
![Log](assets/screenshots/2.png)
![Settings](assets/screenshots/3.png)

## License
MIT — see [LICENSE](LICENSE).
