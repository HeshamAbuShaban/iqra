# متن · matn — دراسة جدوى وإعداد

**هل يمكن بناء محرّك يستمع إلى طالب العلم وهو يحفظ متن الحديث، فيعرف موضعه ويدلّه على موضع الخلل — كما يفعل «اقرأ» مع القرآن؟**

هذا المستودع **إعداد لا تشغيل**: دراسة تجيب عن السؤال قبل كتابة سطر برمجيّ، وتحدّد ما يجب قياسه، وما لا يُقاس اليوم، والتكلفة، والحدّ الذي لا يجوز تجاوزه شرعًا أو قانونًا.

> **الخلاصة:** الفكرة قابلة للتنفيذ، **لكن ليس بالمدى الذي يتبادر إلى الذهن.**
> المتون المختصرة (الأربعون، عمدة الأحكام، بلوغ المرام) ناجحة اليوم بجهد متوسط؛ والكتب الستة كاملةً
> بمعنى «تتبّع الحفظ مع التصحيح» تحتاج قياسًا قبل الوعد؛ وحفظ الأسانيد غير مجدٍ الآن.
> التفصيل: [docs/00-EXECUTIVE_SUMMARY.md](docs/00-EXECUTIVE_SUMMARY.md).

## لماذا هذه الفكرة مختلفة

| | اقرأ (القرآن) | وِرد (الأذكار) | الحديث |
|---|---|---|---|
| النصّ | ٦٢٣٦ آية معروفة | ٥–٣٠ ذكرًا مرتّبًا | مئات إلى آلاف المتون، غير مرتّبة في تسلسل واحد |
| السجع والإيقاع | قويّ منتظم | متوسط | ضعيف (نثر) |
| التشابه | متشابهات مدروسة | تشابه أوائل | **شديد**: روايات بالمعنى، متون متقاربة، أسانيد متكرّرة |
| ما يُقاس | دقّة التلاوة | **الموضع** فقط | الموضع + دقّة الحفظ + احتمال اختلاف الرواية |
| حساسية الخطأ | خطأ تلاوة | خطأ عدّ | **نسبة كلام إلى النبي ﷺ** — أخطر |

ولهذا الوعد الذي يجوز قطعه **أضيق** مما يبدو: المحرّك يقول «لم أفهم هذه الكلمة»، ولا يجوز أن يقول
«أخطأت في حديث النبي ﷺ» بغير دليل مسموع وقاعدة صريحة. انظر [docs/08-RISKS_AND_ETHICS.md](docs/08-RISKS_AND_ETHICS.md).

## المحتويات

| الملف | ماذا يجيب |
|---|---|
| [00-EXECUTIVE_SUMMARY](docs/00-EXECUTIVE_SUMMARY.md) | الحكم لكل نطاق: اذهب / مشروط / لا |
| [01-SCOPE_AND_USERS](docs/01-SCOPE_AND_USERS.md) | مَن الطالب، وسير عمله، وما يجعله يستخدم هذا |
| [02-CORPUS_AND_LICENSING](docs/02-CORPUS_AND_LICENSING.md) | المصادر الرقمية، الإسناد/المتن، التشكيل، الروايات، التراخيص |
| [03-RECOGNITION_CHALLENGES](docs/03-RECOGNITION_CHALLENGES.md) | لماذا الحديث أصعب صوتيًا، بالأرقام والأنماط |
| [04-ENGINE_AND_ARCHITECTURE](docs/04-ENGINE_AND_ARCHITECTURE.md) | ما يُعاد استخدامه من اقرأ/وِرد، وما يجب بناؤه (الاسترجاع أولًا) |
| [05-METRICS_AND_GATES](docs/05-METRICS_AND_GATES.md) | ما يُقاس، وبأي عتبة، وكيف لا نغشّ أنفسنا |
| [06-EXPERIMENTS](docs/06-EXPERIMENTS.md) | أربع تجارب رخيصة تحدّد المسار في ٣–٤ أسابيع |
| [07-ROADMAP_AND_COST](docs/07-ROADMAP_AND_COST.md) | المراحل، المخرجات، تقدير الجهد |
| [08-RISKS_AND_ETHICS](docs/08-RISKS_AND_ETHICS.md) | الخطر الشرعي، الحدود، وما يجب أن يُكتب في التطبيق |
| [09-SOURCES](docs/09-SOURCES.md) | المصادر والتراخيص كما وُجدت، ومن يجب أن يتحقق منها |

## الحالة

- **المرحلة:** دراسة جدوى (Phase 0). لا كود هنا.
- **المحرّك الأساسي موجود ويعمل:** [wird](https://github.com/HeshamAbuShaban/wird) — نواة مطابقة وقفل
  وتتبّع مع ٣٦ فحصًا آليًا، مشتقّة من انضباط [اقرأ](https://github.com/HeshamAbuShaban/iqra).
- **التالي:** التجربة الأولى في [06-EXPERIMENTS](docs/06-EXPERIMENTS.md) (يومان، بلا تدريب نماذج).

## English (short)

A feasibility study, not a product: can an on-device speech engine track a student memorising **hadith
matn** the way Iqra tracks Qur'an recitation? Verdict per scope, corpus and licensing problems, why
hadith is acoustically harder, what the existing alignment/lock kernel reuses (and the retrieval stage
it is missing), the metrics that decide go/no-go, and four cheap experiments to run before writing the
app. Start at [docs/00-EXECUTIVE_SUMMARY.md](docs/00-EXECUTIVE_SUMMARY.md).

Docs: CC BY 4.0. No hadith text is redistributed in this repository.
