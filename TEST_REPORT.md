# تقرير الاختبارات — Test report

تاريخ التنفيذ: 2026-11-26

## 1. ما تم اختباره فعلياً في بيئة البناء هذه

### وحدة `core` (المعادلات والخوارزميات والذكاء الاصطناعي) — **56 ناجح / 0 فاشل**
(التحديث الثاني أضاف 11 اختباراً للذكاء الاصطناعي: توزيع χ²، المصنف الاحتمالي والامتناع والتحقق، ماهالانوبيس، مونت كارلو مقابل القيمة التحليلية، دمج القياسات، مرشح كالمان، اكتشاف العسل والبطاقة، التطبيع العربي، إجابات المساعد من بيانات العينة ومن قاعدة المعرفة والامتناع عن الأسئلة الخارجة عن المجال.)

النتائج أدناه من الجولة الأولى (45 اختباراً):
تم تجميع الوحدة بمترجم Kotlin 2.0.21 وتشغيل الاختبارات. بسبب عدم توفر الإنترنت لم يُستخدم Gradle؛
شُغّلت نفس ملفات الاختبار (`core/src/test`) بمشغّل JUnit بسيط محلي. أوامر Gradle المعتادة ستشغلها بـ JUnit 4 الحقيقي.

اختباران فشلا في الجولة الأولى وكشفا أخطاء حقيقية تم إصلاحها:
- **قارئ تدريج الرفراكتومتر:** كان يختار بداية هضبة التدرج بدل منتصفها (خطأ 2 بكسل). أُصلح باستخدام مركز الهضبة.
- **كشف الطبقات (التخمر):** كانت العتبة تُحسب من الحافة نفسها فلا تُكتشف أي طبقة. أُصلح باستخدام مستوى ضجيج متين (MAD).

```
PASS PhysicsTest.bubbleRiseNeedsCalibration
PASS PhysicsTest.densityComputation
PASS PhysicsTest.densityRejectsInvalid
PASS PhysicsTest.fallingBallRecoversKnownViscosity
PASS PhysicsTest.fallingBallValidity
PASS PhysicsTest.inclineRelative
PASS PhysicsTest.moistureModelGovernance
PASS PhysicsTest.refractometryWedmore
PASS PhysicsTest.unitConversions
PASS PhysicsTest.waterDensityTanaka
PASS ColorAndStatsTest.colorAnalyzerUniformPatch
PASS ColorAndStatsTest.colorCalibrationRecoversDistortion
PASS ColorAndStatsTest.deltaE2000SharmaPairs
PASS ColorAndStatsTest.hsv
PASS ColorAndStatsTest.linearAndPolynomialFits
PASS ColorAndStatsTest.pfundRequiresCurveAndCalibration
PASS ColorAndStatsTest.srgbToLab
PASS ColorAndStatsTest.statistics
PASS ImageAnalysisTest.connectedComponents
PASS ImageAnalysisTest.connectedComponentsUShape
PASS ImageAnalysisTest.crystallizationHalfTextured
PASS ImageAnalysisTest.crystallizationUniformIsZero
PASS ImageAnalysisTest.fermentationBubbles
PASS ImageAnalysisTest.guidanceDetectsProblems
PASS ImageAnalysisTest.impuritiesFoundAndLocated
PASS ImageAnalysisTest.inclination
PASS ImageAnalysisTest.layersDetected
PASS ImageAnalysisTest.microscopyScaleAndCounting
PASS ImageAnalysisTest.otsuBimodal
PASS ImageAnalysisTest.refractometerScaleReader
PASS ImageAnalysisTest.spectralPipeline
PASS ImageAnalysisTest.trackerMeasuresVelocity
PASS ImageAnalysisTest.transparency
PASS EngineTest.anomalyAgainstDocumentedSamples
PASS EngineTest.contradictionDetected
PASS EngineTest.disabledRuleIsIgnored
PASS EngineTest.estimatedValuesNeverTriggerThresholdRules
PASS EngineTest.localTrainingUsesOnlyApprovedSamples
PASS EngineTest.missingTestsAndNextSuggestion
PASS EngineTest.modelRegistryRequiresTestAndSupportsRollback
PASS EngineTest.moistureAboveLimitAlerts
PASS EngineTest.mostSpecificLimit
PASS EngineTest.qualityDoesNotTreatMissingAsPass
PASS EngineTest.sessionPauseResumeContinuesFromSavedStage
PASS EngineTest.suspicionClasses
TOTAL pass=45 fail=0
```

ما تغطيه الاختبارات:
| المجال | ما تم التحقق منه |
|---|---|
| تحويل الوحدات | Pa·s↔mPa·s، °م↔°ف↔كلفن، غ/مل↔كغ/م³ |
| كثافة الماء | Tanaka 2001 عند 4 و20 و25 °م (±2×10⁻⁶) |
| الكثافة | الحساب، عدم اليقين، رفض المدخلات غير الصالحة |
| الرطوبة | Wedmore: RI 1.5044 ← 13.0%، الاتجاه، تصحيح الحرارة، رفض قيم الماء |
| ستوكس | استعادة لزوجة معروفة بدقة 10⁻⁹ مع تصحيح Faxén؛ رفض d/D كبير، كرة أخف، Re مرتفع، سرعة غير نهائية |
| الفقاعة / السطح المائل | رفض بدون معايرة/مرجع، تناسب صحيح، رفض اختلاف الأنبوب/الزاوية |
| نموذج الرطوبة | رفض < 10 عينات، LOOCV، تقدير معلّم ESTIMATED، رفض الاستقراء |
| CIEDE2000 | أزواج Sharma, Wu & Dalal (2005) بدقة 10⁻⁴ |
| sRGB → CIELAB، HSV | الأبيض، الأسود، الأحمر |
| معايرة الألوان | استعادة تشوه قنوات (ΔE₀₀ < 0.5)، رفض < 6 رقع |
| Pfund | رفض بدون منحنى أو معايرة، فئات USDA |
| الإحصاء | المتوسط، الانحراف، فترة الثقة t، الارتباط، القيم الشاذة MAD، الانحدار الخطي ومتعدد الحدود |
| معالجة الصور | المكونات المتصلة (بما فيها شكل U)، Otsu، الشوائب وموقعها، التبلور (صفر للمتجانس، ~50% لنصف محبب)، الفقاعات، الطبقات، الشفافية |
| التتبع | سرعة كرة صناعية 15.0 ملم/ث، نسبة السرعة النهائية |
| الميل | 0° و30° من متجه الجاذبية، الثبات |
| الطيف | معايرة الطول الموجي، النفاذية، الارتباط، الزاوية الطيفية، كشف الشذوذ، القمم |
| المجهر | مقياس الصورة، العد، الحجم (42 ميكرومتر) |
| الكاميرا الموجهة | الإضاءة الضعيفة، عدم التركيز، العينة غير محددة، حركة الهاتف |
| محرك الاستنتاج | الحد الأكثر تحديداً، تجاوز الرطوبة، تجاهل القيم المقدرة في قواعد العتبة، تعطيل القواعد، التناقضات، الشذوذ (≥ 5 مراجع فقط)، الفحوصات الناقصة، الفحص التالي |
| الجودة والاشتباه | عدم احتساب الناقص كناجح، الفئات الخمس، إثبات الأصالة فقط بنتيجة مخبرية |
| جلسة الفحص | الإيقاف عند الخلل، رفض الاستكمال قبل التصحيح، الاستئناف من نفس المرحلة، إعادة القياس، التعديل اليدوي مع السبب، الاعتماد |
| التدريب المحلي | استخدام الأمثلة المعتمدة فقط (تجاهل 20 مثالاً غير معتمد)، LOOCV، سجل النماذج: الاعتماد بعد الاختبار فقط، الرجوع لإصدار سابق، فشل الاختبار |

### دوال التطبيق الخالية من أندرويد — **10 ناجح / 0 فاشل**
قراءة الأرقام العربية/الفارسية والفاصلة العشرية، وتحليل نص تقرير مخبري (الرطوبة، HMF، الدياستاز، السكروز، pH، التوصيل).
شُغّلت من نسخة مطابقة للكود؛ وهي موجودة كاختبار JUnit في `app/src/test/.../ParsingTest.kt`.

### النصوص (العربية والإنجليزية)
فحص آلي: كل اسم نص مستخدم في الكود (601) وكل النصوص الديناميكية (رسائل الأخطاء، المؤشرات، المراحل… = 819 إجمالاً) موجودة في اللغتين، بلا قيم فارغة، وبنفس متغيرات التنسيق (%1$s). ملفات XML سليمة البنية.

## 2. ما لم يتم اختباره هنا (يجب تنفيذه على جهاز البناء)

بيئة العمل لا تحتوي على Android SDK ولا اتصال بالإنترنت لتنزيل مكتبات Gradle، لذلك:
- **لم يتم بناء وحدة `app` ولا إنشاء ملف APK.** تم تجميع ملفات التطبيق بمترجم Kotlin بدون مكتبات أندرويد للتحقق من عدم وجود أخطاء صياغة (لا توجد)، لكن الأخطاء المتعلقة بواجهات Compose/CameraX/Room لا يمكن كشفها إلا بالبناء الكامل. إن ظهرت أخطاء تجميع عند أول بناء فهي متوقعة في هذا النوع من التسليم ويجب إصلاحها.
- اختبارات تعتمد على الجهاز: صلاحيات الكاميرا، الكاميرا المباشرة، الحساسات الفعلية، استهلاك البطارية، OCR، PDF، النسخ والاستعادة، التوافق مع Redmi 15.

قائمة اختبار يدوي مقترحة على الهاتف:
1. أول تشغيل بلغة الهاتف العربية ← تظهر العربية محددة؛ اختر English ← تتحول الواجهة؛ بدّل من الإعدادات.
2. وضع الطيران (بدون إنترنت) ← كل الوظائف تعمل.
3. رفض إذن الكاميرا ← تظهر رسالة وزر منح الإذن.
4. الكاميرا الذكية في إضاءة ضعيفة ← رسالة "الإضاءة ضعيفة" ويتعطل الالتقاط وتتحول الجلسة إلى "متوقف — يوجد خلل"؛ أضف ضوءاً ← استكمال.
5. هاتف بلا جيروسكوب ← صفحة المستشعرات تُظهر "غير متوفر" ولا تتم محاكاته.
6. إدخال رطوبة 21% لعسل أزهار ← تنبيه تجاوز الحد.
7. إيقاف الفحص الشامل وإغلاق التطبيق ← إعادة الفتح ← "استكمال فحص محفوظ".
8. إنشاء تقرير PDF بالعربية والإنجليزية والتأكد من الاتجاه.
9. نسخة احتياطية ← حذف عينة ← استعادة.

## 3. الفصل بين التحقق البرمجي والتحقق العلمي

الاختبارات أعلاه تتحقق من **صحة البرمجة والمعادلات** بقيم معروفة وصور صناعية. أما **التحقق العلمي** (دقة القياس على عسل حقيقي)
فيتطلب عينات موثقة بنتائج مخبرية، ومعايرة الأدوات المصنعة، وحساب الدقة والتكرارية لكل طريقة باستخدام شاشة "تكرار القياس" في مركز المعايرة.
