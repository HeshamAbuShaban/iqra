# وِرد · wird

**محرّك تتبّع لفظي للأذكار والأوراد: يعرف من أين تقرأ، ويتقدّم بك تلقائيًا، بلا زر «التالي» وبلا أن تحدّق في الشاشة.**

> الحالة: **نواة المحرّك تعمل ومُختبرة آليًا** — ٤٢ فحصًا تمرّ، و٤ فجوات معلنة.
> لا نموذج صوت ولا تسجيلات حقيقية بعد، وهذا مذكور صراحةً لا مخفيًا: [docs/LIMITS.md](docs/LIMITS.md).

---

## الفكرة

في [اقرأ](https://github.com/HeshamAbuShaban/iqra) كان المحرّك يعرف أين وصل القارئ في المصحف: يستمع،
يحوّل ما سمعه إلى وحدات صوتية، يقارنها بالنص المتوقّع، ويقفل عليه حين تتّضح الأدلّة ثم يتقدّم.
الأذكار تشبه ذلك في جوهرها، وتختلف في ثلاثة أمور تقرّر نجاح الفكرة أو فشلها.

**لماذا هي مناسبة**
- نصوص **قصيرة** (١٠–٤٠ وحدة صوتية للذكر)، لا صفحات.
- لها **ترتيب معروف** (الصباح، المساء، النوم)، فالموضع الحالي يكفي لتحديد المتوقّع.
- تُقال **بلا نظر** غالبًا — وهو بالضبط الطلب: «لا أضغط ولا أركّز».

**لماذا فيها خطر**
- **التكرار** جزء من العبادة (٣، ٧، ١٠٠). محرّك ساذج سيعدّ الذكر مرة، أو يعدّه من صدى نفسه.
- **التشابه**: «سبحان الله» تبدأ ثلاثة أذكار متتالية.
- **لا يوجد مَن يصلّح**: لا زر، فإن تقدّم المحرّك خطأً **أكل الذكر** ولم يشعر أحد.

القاعدة التي بُني عليها كل شيء: **التقدّم ادّعاء، والادّعاء يحتاج دليلًا متكرّرًا.**
التفصيل في [docs/LOCK_AND_ADVANCE.md](docs/LOCK_AND_ADVANCE.md).

## ما يعمل الآن

```bash
python3 engine/replay/run_checks.py    # البوابة: ٤٢ فحصًا + ٤ فجوات معلنة
python3 -m engine.replay.demo          # جلسة أذكار كاملة على بيانات اصطناعية
```

| الوحدة | الدور |
|---|---|
| `engine/aligner.py` | نواة المطابقة (منقولة من `UnitAligner` في اقرأ)، ومقطع متّصل مضغوط |
| `engine/lock.py` | قرار «انتهى الذكر»: عتبة + نوافذ متتالية + تهدئة |
| `engine/spoken.py` | نص الذكر ← وحدات صوتية، مع **وسم الأبجدية** |
| `engine/corpus.py` | قائمة مرتّبة، كل ذكر **بمرجعه**، ورفض النص بلا مصدر |
| `engine/tracker.py` | الموضع + العدّ + **علامة مائية** تمنع عدّ الصدى |
| `engine/retrieval.py` | بحث تقريبي بالوحدات (يُستعمل في مجموعات كبيرة، وفي «أي متن هذا؟») |
| `engine/replay/run_checks.py` | ما لا يُقاس لا يُدّعى |
| `data/morning_sample.json` | **عيّنة اختبار اصطناعية** لخمسة أذكار، ليست كتابًا منشورًا |

## اللقطات الثلاث التي أضفناها على نهج اقرأ

1. **علامة مائية (watermark)**: الدليل يُحتسب فقط إن انتهى بعد آخر دليل مقبول. الصدى لا يُعدّ مرة ثانية.
2. **حالة تكرار**: `COUNTED` مقابل `ADVANCED`، فالمئة مرة عدٌّ لا مئة قفزة.
3. **نافذة أمامية محدودة + القفز ادّعاء**: المحرّك ينظر ذكرين للأمام فقط، والقفز يحتاج قراءة كاملة
   متّصلة لعدّة نوافذ **وسكوتًا** على الذكر الحالي.

## ما لم يُنجز (بصراحة)

| الناقص | يهم لأنه | أين يُعالج |
|---|---|---|
| جدول أصوات معايَر | الحالي `demo-ipa-lite-v0` للعرض فقط | [docs/SPOKEN_TEXT.md](docs/SPOKEN_TEXT.md) |
| تسجيلات بشرية | لا دقّة بلا صوت حقيقي | [docs/LIMITS.md](docs/LIMITS.md) |
| ترخيص نصوص الأذكار | «حصن المسلم» ليست حرة التوزيع | [docs/CORPUS_AND_SOURCES.md](docs/CORPUS_AND_SOURCES.md) |
| تطبيق وواجهة | هذا مستودع محرّك | [docs/ROADMAP.md](docs/ROADMAP.md) |

---

## English

A hands-free tracking **kernel** for adhkar and awrad — plus a unit n-gram retrieval index for
collections too large for a forward band, extracted from the recognition discipline of
Iqra (MIT). No Next button, no tapping the dhikr: the engine follows where the person actually is and
advances on sustained evidence.

Iqra's two expensive lessons are code here, not comments:

1. **One alphabet.** Text and recogniser are exploded into the same unit inventory, and the inventory
   travels with the text. Mixing them raises, it does not degrade accuracy quietly.
2. **Contiguous evidence.** Coverage over a wide window is not proof of *that* passage — scattered
   units from neighbouring dhikr score 1.00. So the span must be compact.

On top of them, what adhkar need and the Qur'an did not: a **watermark** so a repeated dhikr is never
counted from its own echo, a **bounded forward band** so one lucky match cannot jump three adhkar, and
a **skip that is a claim** (full read, several windows, silence on the current dhikr) so nothing is
ever marked "missed".

Works: kernel, policy, tracker, gate. Does not exist: calibrated alphabet, real recordings, any
accuracy number — printed as debt, never as green.

```bash
python3 engine/replay/run_checks.py   # 42 checks pass, 4 gaps declared
python3 -m engine.replay.demo         # a five-dhikr session, synthetic input
```

MIT. Lineage in [NOTICE](NOTICE) and [docs/PORTING_FROM_IQRA.md](docs/PORTING_FROM_IQRA.md).
