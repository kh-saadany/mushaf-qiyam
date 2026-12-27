# الدليل التقني والمعماري الشامل — مشروع مصحف القيام (Mushaf Qiyam)
## وثيقة المعمارية الهندسية: الجيل الحالي (`Tilawa v3` عبر `ONNX Runtime Android`)

> **وثيقة معمارية مرجعية** توثّق تطور المشروع، والقرارات الهندسية المعتمدة، وبنية خط المعالجة الصوتي وخوارزميات التتبع القرآني والتظليل البصري وإدارة الموارد على أجهزة أندرويد (`minSdk 24` – `targetSdk 35`, `arm64-v8a`).

---

## 1. فكرة المشروع والهدف الأساسي
الهدف من تطبيق **مصحف القيام** هو تمكين الإمام أو المصلي المنفرد في صلوات القيام والتهجد والتراويح من قراءة القرآن الكريم من شاشة هاتف أو جهاز لوحي، مع **متابعة التلاوة وتقليب الصفحات أو تمريرها آلياً** بالاعتماد على الصوت لحظياً، **محلياً بالكامل (Offline)** دون خوادم أو اشتراكات، مع استهداف أوسع شريحة ممكنة من الأجهزة الاقتصادية والمتوسطة والحديثة.

---

## 2. التطور التاريخي للمعمارية (Architecture Evolution)

مرّ المشروع بخمس محطات معمارية متسلسلة محفوظة كاملةً في سجل Git على الفرع الرئيسي `main`:

1. **المرحلة الأولى (`React Native` + `Whisper`):**
   - تشغيل نماذج Whisper محلياً.
   - **الخلاصة:** زمن استجابة مرتفع (`> 1.5s`) واستهلاك عالٍ للبطارية والحرارة، مع هلوسات النماذج اللغوية العامة خارج النص القرآني.
2. **المرحلة الثانية (`Kotlin Native` + `Sherpa-ONNX` الأولى):**
   - الانتقال إلى Android Native (`Kotlin` + `Jetpack Compose`) باستخدام نماذج كلمات أولية.
3. **المرحلة الثالثة (`Pure ONNX Runtime` + `FastConformer Transducer`):**
   - تشغيل `onnxruntime-android` مباشرة على مستوى الكلمات مع استخراج ميزات Fbank بلغة Kotlin (`V0.5.x`).
4. **المرحلة الرابعة (`Sherpa-ONNX 1.13.4` + `Zipformer2-CTC v3.1` — `v0.7.x`):**
   - الانتقال للتعرف التدفقي على الفونيمات التجويدية (LM-Free) مع خوارزمية `Compact Character-LCS` و`Two-Stage 4-gram Discovery` والبحث القرآني النصي والصوتي والوضع الليلي (`v0.7.8.0`).
   - **القيود المرصودة ميدانياً:** حجم مكتبة `sherpa-onnx` (`49 MB`) + النموذج (`72.7 MB`)، واستهلاك `Native RAM` وصل إلى `~236 MB`، ونسبة خطأ كلمات على الميكروفون الهاتفي `Phone WER ≈ 9.87%`.
5. **المرحلة الخامسة — الجيل الحالي (`Direct ONNX Runtime 1.24.3` + `Tilawa v3` — `v0.8.x`):**
   - الاستغناء الكامل عن `sherpa-onnx` لصالح تشغيل نماذج **`Tilawa v3`** (`yazinsai/tilawa`, رخصة MIT) مباشرة عبر `com.microsoft.onnxruntime:onnxruntime-android:1.24.3` (المتوافق مع `16KB page alignment`).
   - تقليص حجم الحزمة الكاملة بنحو `~50 MB` (`117.4 MB` مقابل `168.1 MB`)، وخفض استهلاك `Native RAM` إلى `~96–127 MB` على `lite` (`23.7 MB`، Phone WER `3.67%`) و`~196–197 MB` على `full` الاختياري (`65 MB`، Phone WER `2.30%`)، مع زمن خطوة `~65–75 ms` (`lite`) و`~97–105 ms` (`full`) لكل شريحة `320 ms` (`dropped = 0`).

---

## 3. الأركان المعمارية للجيل الحالي (`Tilawa v3`)

### الركن الأول: خط الالتقاط الصوتي والاستدلال التدفقي (`AudioRecognizer` + `asr/`)
- **الالتقاط الصوتي (`AudioRecognizer.kt`):**
  - التقاط `16kHz Mono PCM-16` عبر `MediaRecorder.AudioSource.VOICE_RECOGNITION` (لتجاوز معالجات AGC/NS المدمّرة لدى بعض المصنّعين) مع رجوع تلقائي إلى `MIC`.
  - معمارية منتج/مستهلك معزولة (`TilawaAudioCaptureThread` بأولوية `THREAD_PRIORITY_AUDIO` + طابور `ArrayDeque` محدود بـ `100` شريحة لتفادي تراكم الذاكرة + `TilawaInferenceThread`).
  - بوابة سكون حراري بعد `3.5s` صمت مستمر لتفريغ الطابور وتصفير حالة المحرك أثناء الركوع والسجود، وتشخيص دوري `AudioDiag` / `MemoryDiag`.
- **استخراج الخصائص الصوتية ([KaldiFbankExtractor.kt](app/src/main/java/com/mushafqiyam/asr/KaldiFbankExtractor.kt)):**
  - نقل مطابق عددياً (`< 1e-5` فرق مطلق) لـ `tilawa-core/src/runtime/fbank.ts` (80 قناة Mel، نافذة 400 عينة / 25ms، خطوة 160 عينة / 10ms، مع `pre-emphasis` و`POV` window).
- **محرك الاستدلال التدفقي ([TilawaV3Engine.kt](app/src/main/java/com/mushafqiyam/asr/TilawaV3Engine.kt)):**
  - تنفيذ واجهة [StreamingAsrEngine.kt](app/src/main/java/com/mushafqiyam/asr/StreamingAsrEngine.kt) بحيث يقرأ مواصفات `cache tensors` ديناميكياً من `OrtSession.inputInfo` / `outputInfo`؛ فيشغّل كلاً من **`tilawa-v3-lite`** (`74` حالة كاش) و**`tilawa-v3-full`** (`98` حالة كاش) بنفس الكود تماماً.
  - يطلب فقط مخرجات `log_probs` و`speech_state` و`new_*` مع تحرير حتمي للـ `OnnxTensor` بعد كل خطوة (`320 ms` / 32 إطاراً).
- **فك التشفير والتصفية (`speech_state`) ([TilawaV3CtcDecoder.kt](app/src/main/java/com/mushafqiyam/asr/TilawaV3CtcDecoder.kt)):**
  - فك تشفير Greedy CTC عبر حدود النوافذ (`prevTokenId`)، مع كبت هلوسات الضوضاء عبر احتمال `mean(softmax(non_speech)) >= 0.65f`.
  - سعة متدحرجة مقيدة بحد `MAX_RAW_UTTERANCE_CHARS = 120` (`TRIM_KEEP_CHARS = 80`) عند حدود الكلمات `|`، وتصفير مرن بعد 6 شرائح فارغة (`1.92s`) دون إتلاف كاش المشفّر.

---

### الركن الثاني: إسقاط الرموز الصوتية (`TilawaV3PhonemeProjector.kt`)
- يحوّل قاموس الـ 38 رمزاً (`tilawa-atomic-v3`) إلى النص العربي المعياري الذي يستهلكه [QuranVocabularyFilter.kt](app/src/main/java/com/mushafqiyam/QuranVocabularyFilter.kt):
  - تسوية لفظ الجلالة قبل إزالة الحركات (`لiلAهi` -> `لله`، `ءaلAهu`/`لAهi` -> `الله` مع الحفاظ على `ءiلAهa` -> `الاه`).
  - تطبيق الإدغام عبر حدود الكلمات فقط عند انتهاء الكلمة السابقة بنون ساكنة مجردة من الحركة (حمايةً لـ `الرحمن الرحيم` وأشباهها).

---

### الركن الثالث: المحاذاة الحرفية المدمجة (`Compact Character-LCS`)
في [QuranVocabularyFilter.kt](app/src/main/java/com/mushafqiyam/QuranVocabularyFilter.kt):
- **برمجة ديناميكية بصفر تخصيصات (`alignStreamToRefCompact`):**
  - مصفوفات أحادية البعد مسبقة التخصيص (`dpPrevScore`, `dpCurrScore`, `dpPrevStart`, `dpCurrStart`, `dpPrevGap`, `dpCurrGap`).
  - سقف فجوة أفقية للمطابقات الضعيفة (`maxWeakGap = 3`) وللمطابقات الراسخة (`maxStrongGap = 5`).
  - اختيار نهاية المحاذاة بتعظيم **صافي الدرجة** (`netScore = 2 * s - span`) بحيث يعطي `+1` للحرف المطابق و`-1` للحرف المرجعي المتجاوَز، مما يمنع زحف `bestEndJ` نحو الآيات التالية بمطابقات متفرقة.
- **حماية التلاوة المتصلة:**
  - تقييد ذيل المحاذاة بـ `56` حرفاً مع اختبار ذيول قصيرة (`32` و`18` حرفاً) عند هبوط النسبة.
  - تمرير آخر `8` كلمات فقط لمسار الكلمات الاحتياطي (`trackWithinSequentialWindow`)، ومنع القفز لأكثر من آية دفعة واحدة إلا بوجود 3 كلمات متتالية مطابقة أو داخل سورة الفاتحة، ومنع الحروف القصيرة المفردة (`SHORT_PARTICLES`) من تصفير `consecutiveMismatches`.
  - حصر نافذة التتبع داخل سورة الفاتحة (`vEnd = 6`)، وإزالة `المغضوب` من شرط اكتمال `1:7`.

---

### الركن الرابع: الاكتشاف التلقائي والبحث القرآني (`QuranSearchEngine` + `Discovery`)
- **الاكتشاف على مرحلتين:** فهرس معكوس لـ `4-grams` يغطي 6,236 آية لترشيح أسرع المرشحين ثم تدقيق بالمحاذاة المدمجة مع أولوية استمرارية `lastNonFatihahVerseIndex`.
- **البحث النصي والصوتي ([QuranSearchEngine.kt](app/src/main/java/com/mushafqiyam/search/QuranSearchEngine.kt)):** يعتمد النص الإملائي الرسمي (`quran-imlaei.tsv`) مع استعادة الألفات الخنجرية في `verseCanonicalChars`، ومتغيرات البحث الصوتي للتاء المربوطة (`ت`/`اه` -> `ه`) واللام الشمسية، وسجل آخر 5 عمليات بحث ([SearchHistoryManager.kt](app/src/main/java/com/mushafqiyam/search/SearchHistoryManager.kt)).

---

### الركن الخامس: التظليل البصري على مستوى الآية وآلة تقليب الصفحات
- **تظليل الآية الكاملة بدرجتي لون ([MushafPageViewer.kt](app/src/main/java/com/mushafqiyam/MushafPageViewer.kt) + [MushafPageRepository.kt](app/src/main/java/com/mushafqiyam/MushafPageRepository.kt)):**
  - استخدام `13,766` صندوق إحداثيات (`AyahBoundingBox`) بدقة بداية ونهاية كل آية داخل السطر.
  - تظليل بقية أسطر الآية النشطة بدرجة فاتحة (`alpha * 0.45f`) والجزء الموجود في السطر الحالي (أو الآية كاملة في سطر واحد) بالدرجة الأساسية القوية، مع إلغاء تظليل السطر التالي للآيات المجاورة.
  - صعود رتيب غير مرتد (`Monotonic Ratchets`) وصمود التظليل أثناء الوقف (`HOLD on Pause`) وقلب استباقي للصفحة التالية عند نهاية الصفحة.

---

### الركن السادس: الترقية الاختيارية إلى `tilawa-v3-full` وفحص الجهاز
- **[DeviceCapabilityAdvisor.kt](app/src/main/java/com/mushafqiyam/asr/DeviceCapabilityAdvisor.kt):** يفحص `totalMem`، و`isLowRamDevice`، والمساحة الفارغة (`StatFs >= 150 MB`)، وعدد الأنوية، ومتوسط زمن الخطوة المقاس فعلياً على `lite` (`avgStepMs > 160 ms` يخفض التوصية) ليصدر توصية موضوعية (`موصى به` / `مقبول` / `غير موصى به`).
- **[TilawaModelManager.kt](app/src/main/java/com/mushafqiyam/asr/TilawaModelManager.kt):** يحمّل `tilawa-v3-full-c16-l256-int8-1.onnx` (`68,114,094` بايت) إلى ملف `.tmp` مع شريط تقدم وإلغاء تلقائي عند إغلاق الإعدادات (`DisposableEffect`) والتحقق المتدفق من `SHA-256` قبل الاستبدال الذري.
- **التبديل الآمن (`AudioRecognizer.switchModelTier`):** يوقف الاستماع ويحرر جلسة `OrtSession` الحالية بالكامل (`engine.release()`) قبل تحميل البديلة (لا يُحمّل نموذجان في الذاكرة بالتوازي أبداً)، ويعود تلقائياً إلى `lite` عند أي خطأ أو `OutOfMemoryError`.

---

## 4. هيكل المشروع التقني المحدّث (Repository Structure)

```text
├── app/src/main/java/com/mushafqiyam/
│   ├── MainActivity.kt               # نقطة الدخول، التنقل، وضع التلاوة والصلاة، ومشاركة السجل عبر FileProvider
│   ├── AudioRecognizer.kt            # التقاط الصوت، طابور PCM، التبديل الذري بين lite/full، والتشخيص
│   ├── QuranVocabularyFilter.kt      # المحاذاة الحرفية (LCS)، الاكتشاف الثنائي، عزل الذكر، والبحث الصوتي
│   ├── MushafPageViewer.kt           # عرض صفحات المصحف (Jetpack Compose)، تظليل الآية بدرجتي لون، والتمرير
│   ├── MushafPageRepository.kt       # 604 صفحة، 6,236 آية، 13,766 صندوق تظليل، وإدارة صور الصفحات
│   ├── PrayerSessionManager.kt       # إدارة جلسة صلاة القيام (2×2)، الفاتحة، والانتقال بين الركعات
│   ├── PrayerSetupDialog.kt          # شاشة الإعدادات، المظهر، خطة الركعتين، وبطاقة ترقية المحرك
│   ├── FuzzyMatcher.kt               # التطبيع العربي، توسيع الحروف المقطعة، ومسافة Levenshtein
│   ├── AppLogger.kt                  # مسجل تشخيصي بمخزن مزدوج (150 للعرض، 1500 للنسخ والمشاركة)
│   ├── CrashHandler.kt               # التقاط الأعطال وتصدير التقارير
│   ├── asr/
│   │   ├── StreamingAsrEngine.kt     # واجهة محرك التعرف الصوتي المجردة
│   │   ├── TilawaV3Engine.kt         # مشغّل ONNX Runtime المباشر لـ Tilawa v3 (74 و98 حالة كاش)
│   │   ├── KaldiFbankExtractor.kt    # استخراج 80-Mel Fbank مطابق لـ tilawa-core
│   │   ├── TilawaV3CtcDecoder.kt     # فك تشفير CTC + بوابة speech_state + سعة متدحرجة 120 حرفاً
│   │   ├── TilawaV3PhonemeProjector.kt # إسقاط 38 رمزاً (tilawa-atomic-v3) إلى النص العربي المعياري
│   │   ├── TilawaModelManager.kt     # إدارة التفضيل وتحميل/تحقق SHA-256 وحذف النموذج الأقوى
│   │   └── DeviceCapabilityAdvisor.kt # تقييم RAM والمساحة والأداء لإصدار التوصية
│   ├── search/
│   │   ├── QuranSearchEngine.kt      # البحث النصي الإملائي والعثماني السريع
│   │   └── SearchHistoryManager.kt   # حفظ آخر 5 عمليات بحث
│   ├── update/
│   │   └── AppUpdateChecker.kt       # فاحص التحديثات رباعي البوابات (GitHub Releases API)
│   ├── data/
│   │   ├── BookmarkRepository.kt     # إدارة العلامات المرجعية وموضع التوقف
│   │   └── BookmarksDatabaseHelper.kt # قاعدة SQLite للعلامات المرجعية
│   └── ui/
│       ├── WelcomeScreen.kt          # الشاشة الرئيسية (بدء التلاوة، بدء الصلاة، البحث، العلامات، المظهر)
│       ├── SearchScreen.kt           # واجهة البحث النصي والصوتي
│       ├── BookmarksScreen.kt        # واجهة العلامات المرجعية
│       ├── UpdateCheckerDialog.kt    # نافذة التحقق من التحديثات وتحميلها
│       └── theme/                    # Color.kt, Theme.kt, ThemePreferences.kt (LIGHT/SEPIA/DARK), Type.kt, Shape.kt
├── app/src/main/res/xml/
│   └── file_paths.xml                # مسار FileProvider لمشاركة ملف السجل النصي
├── app/src/test/java/com/mushafqiyam/ # 40 اختبار وحدة JVM (Fbank, CTC, Projector, Tracking, Search, Update, Advisor, Logger)
├── scripts/
│   ├── cleanup_releases.py           # إدارة وإخفاء الإصدارات السابقة على GitHub Releases
│   └── generate_argon_snapshot.py    # تجميع لقطة الكود النصية
└── .github/workflows/
    └── android-build.yml             # خط CI/CD للتحقق، تنزيل tilawa-v3-lite مع SHA-256، المحاذاة 16KB، والتوقيع
```

---

## 5. نسبة الفضل لأهله (Credits & Attributions)
* **[yazinsai/tilawa](https://github.com/yazinsai/tilawa) (MIT):** نماذج `Tilawa v3` (`models-v3`) ومواصفات `Kaldi Fbank` وقاموس `tilawa-atomic-v3`.
* **[Microsoft ONNX Runtime](https://github.com/microsoft/onnxruntime):** محرك الاستدلال `onnxruntime-android:1.24.3`.
* **مجمع الملك فهد لطباعة المصحف الشريف**، **[Quran.com](https://github.com/quran)**، و**[Quran Android](https://github.com/quran/quran_android)** (`quran-imlaei.tsv`).
* **تقدير تاريخي لمراحل التطوير السابقة:** **[Sherpa-ONNX](https://github.com/k2-fsa/sherpa-onnx)** (`k2-fsa / Next-gen Kaldi`) ونماذج **Zipformer2-CTC** من **Muno459** و**Quran-Lab**.

---

## 6. إرشادات البناء والتطوير

1. **متطلبات البيئة:**
   - Java Development Kit (`JDK 17`)، وAndroid SDK (`compileSdk = 35`, `minSdk = 24`, `arm64-v8a`).
   - تشغيل الاختبارات محلياً: `./gradlew compileDebugKotlin testDebugUnitTest --no-daemon` (على ويندوز عبر مسار إنجليزي عند وجود أحرف عربية في مسار المشروع).
2. **أنواع البناء (`Build Flavors` عبر رسالة الـ Commit):**
   - **`[lite]` (~`41.7 MB`):** يبني APK خفيفاً بدون حزم صفحات المصحف أو ملف `.onnx` (للترقية فوق نسخة `Tilawa v3` مثبّتة مسبقاً).
   - **`[full]` (~`117.4 MB`):** يدمج صور صفحات المصحف الـ `604` ويحمّل `tilawa-v3-lite-c16-l256-int8-1.onnx` مع التحقق من `SHA-256` في CI؛ ولا يُدمج `tilawa-v3-full` (`65 MB`) في الـ APK أبداً.
3. **ضوابط الجودة:**
   - الحفاظ على صفر تخصيصات في حلقات المحاذاة والصوت، وعدم تحميل نموذجين في الذاكرة بالتوازي.
   - اجتياز جميع اختبارات الوحدة (`40/40`) والمراجعة المزدوجة (`mushaf_code_reviewer` + `consistency_auditor`) قبل أي إصدار.
