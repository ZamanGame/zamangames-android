# بناء تطبيق أندرويد (خطوات مختصرة)

الملف ده هو الطريقة الوحيدة المعتمدة لبناء نسخة. مفيش بناء على CI، ومفيش ملفات سرية في الريبو.

## 1. تجهيز البيئة (مرة واحدة، أو بعد أي جهاز جديد)

    git clone https://github.com/ZamanGame/zamangames-android.git
    cd zamangames-android
    scripts/setup-toolchain.sh

السكربت بينزّل ويظبّط النسخ المثبتة دي بالظبط:

| المكوّن | الإصدار |
|---|---|
| JDK | 17 (آخر إصدار GA من 17، Adoptium) |
| Gradle | 8.7 |
| Android SDK | platform-tools، platforms;android-35، build-tools;35.0.0 |
| cmdline-tools | 11076708 |
| NDK | 26.1.10909125 |
| CMake | 3.22.1 |

كلها بتتحط في `~/android-env` (أو `$ZG_ANDROID_ENV`)، وبيكتب ملف `~/android-env/env.sh`.

## 2. مكتبات النواة (مش في الريبو)

    scripts/fetch-cores.sh

بينزّل الـ `lib*_libretro_android.so` في `app/src/main/jniLibs/arm64-v8a/`. البناء بيرفض يكمل لو ناقصة.

## 3. البناء

    . ~/android-env/env.sh
    echo "sdk.dir=$ANDROID_HOME" > local.properties
    ./gradlew --no-daemon testFullReleaseUnitTest assembleFullRelease

الناتج: `app/build/outputs/apk/full/release/app-full-release.apk` (غير موقّع لو المتغيرات تحت مش موجودة).

## 4. التوقيع (اختياري، وللنشر لازم)

مفتاح التوقيع **مش في الريبو ولا على GitHub**. موجود كأرشيف مشفّر على درايف في فولدر «مفاتيح التوقيع» (`zg-signing-key-backup.7z`)، وباسورده محفوظ عند صاحب المشروع.

الطريقة: فك الأرشيف في `~/android-env/keys/` بحيث يبقى فيه `zg-release.jks` و`env.sh` و`pass.txt`، وبعدها:

    . ~/android-env/env.sh
    . ~/android-env/keys/env.sh
    ./gradlew --no-daemon assembleFullRelease

لازم `ZG_KEYSTORE` و`ZG_KEYSTORE_PASSWORD` و`ZG_KEY_ALIAS` و`ZG_KEY_PASSWORD` يكونوا متظبطين، وإلا الـ APK بيطلع غير موقّع.

**قبل أي نشر:** تأكد إن بصمة الموقّع هي `d230f8277492a189bede4e3dc2f9539b6b4d20b3`:

    apksigner verify --print-certs app/build/outputs/apk/full/release/app-full-release.apk

لو البصمة مختلفة، مت publishش: أندرويد بيرفض تحديث بتوقيع مختلف، وده بيقفل مسار التحديث لكل المستخدمين الحاليين.

## 5. نسخة المصدر الاحتياطية

أرشيف يومي على درايف (مجلد «النسخ الاحتياطية» في مشروع «ألعاب زمان»)، اسمه `android-source-YYYY-MM-DD.zip`. الأرشيف بيستثني مخرجات البناء والمفاتيح.

## CI (GitHub Actions)

كل push على `main` بيشغّل `.github/workflows/android-release.yml`، وهو اللي بينشر — مفيش نشر بالإيد:

1. بيجيب الـcores المثبتة من asset `cores-android/cores-android-arm64-v8a.zip` في `zamangames-releases`.
2. يبني `assembleFullRelease` بالـNDK 26.1.10909125 و CMake 3.22.1.
3. يتأكد إن بصمة الموقّع `d230f8277492a189bede4e3dc2f9539b6b4d20b3` وإلا يوقف.
4. يرفع الـAPK على VirusTotal ويستنى النتيجة، ويفشل لو أي محرك رصد حاجة (`scripts/ci-virustotal.sh`).
5. يرفع APK كـartifact، يعمل release `android-<versionName>`، ويحدّث `android-latest/manifest.json` (`scripts/ci-publish.sh`).

الأسرار في إعدادات الريبو بس: `ZG_KEYSTORE_BASE64`, `ZG_KEYSTORE_PASSWORD`, `ZG_KEY_ALIAS`, `ZG_KEY_PASSWORD`, `RELEASES_TOKEN`, `VT_API_KEY`, `FCM_SERVICE_ACCOUNT`. المفتاح بيتفك في مجلد مؤقت وبيتمسح آخر الـjob.

النشر بيحصل مرة واحدة لكل رقم نسخة: لو عملت push من غير ما ترفع `versionCode`/`versionName`، الـworkflow بيبني ويطلع artifact وبس، ومش بيستبدل الملف المنشور.

## الإشعار الفوري (FCM)

الشكل المدعوم واللي بيشحن هو رسالة **notification + data** على توبك `zg_updates`:

- `notification.title` و `notification.body`: أندرويد بيرسمها بنفسه، فبتظهر والتطبيق مقفول حتى لو عملية التطبيق مش شغالة.
- `data`: `zg_open=update` و `code` و `name`: التطبيق بيقراها لما المستخدم يدوس على الإشعار.
- `android.notification.channel_id = zg_updates` (قناة importance عالية)، `icon = ic_launcher_mono`، و `android.priority = high`.

الشكل القديم (data-only) لسه موجود بـ `ZG_PUSH_MODE=data` للمقارنة بس، ومش هو اللي بيشحن: في اختبار 2026-12-08 كود التطبيق نفّذ `notify` وسجّل إن الإشعار ظهر، ومفيش حاجة ظهرت في شريط النظام (message id `6346444494332395836`)، بينما نفس المحتوى بالشكل notification ظهر (`3939087064434250796`).

إشعارات الريلز بيبعتها `.github/workflows/android-release.yml` لوحده مرة واحدة لكل نسخة منشورة. الإرسال اليدوي من `.github/workflows/notify-push.yml` (inputs: `name`, `code`, `test`, `mode`)، و `test=1` معناها إن التطبيق يرسم البانر حتى لو النسخة دي اتعلنت قبل كده.
