# E1 — corpus feasibility, measured

Date: 2027-01-01 · tool: `tools/e1_corpus.py` · dataset: `https://github.com/AhmedBaset/hadith-json.git @ 70b83d6d2199`

Every number below was produced by running the tool on that dataset. The text is **not**
redistributed here; the repository ships the tool and the numbers (see
[02-CORPUS_AND_LICENSING](../02-CORPUS_AND_LICENSING.md)).

## Separation of matn from sanad

| collection | records | quoted | marker | unsplit | usable units |
|---|---|---|---|---|---|
| nawawi40 | 42 | 97.6% | 0.0% | 2.4% | 97.6% |
| bulugh_almaram | 1767 | 87.2% | 6.1% | 6.7% | 93.0% |
| riyad_assalihin | 1896 | 78.5% | 19.3% | 2.2% | 97.8% |
| bukhari | 7277 | 64.6% | 29.4% | 6.0% | 94.0% |

## Shape of the matn

| collection | chars (median / p90 / max) | words | units | chapters |
|---|---|---|---|---|
| nawawi40 | 206 / 728 / 1463 | 22 / 84 / 164 | 99 / 337 / 681 | 1 |
| bulugh_almaram | 92 / 204 / 2427 | 10 / 24 / 284 | 41 / 92 / 1104 | 16 |
| riyad_assalihin | 69 / 189 / 2774 | 13 / 34 / 519 | 51 / 140 / 2023 | 20 |
| bukhari | 116 / 338 / 4960 | 14 / 39 / 595 | 53 / 156 / 2273 | 97 |

## Quality against our own gates

| collection | diacritic coverage | matn with narrator residue | exact duplicate groups (records) | near-duplicate pairs (>=0.8) |
|---|---|---|---|---|
| nawawi40 | 77.7% | 0.0% | 0 (0) | 0 |
| bulugh_almaram | 79.3% | 0.6% | 8 (17) | 11 |
| riyad_assalihin | 1.2% | 1.2% | 71 (146) | 104 |
| bukhari | 78.2% | 1.7% | 478 (1182) | 1192 |

## Findings

1. **The split is mostly a quoting problem, not a linguistics problem.** Bulugh al-Marām and
   Riyāḍ al-Ṣāliḥīn mark the matn with quotes, so separation is exact for them; Bukhārī has no
   quotes and relies on the messenger-marker path. The unsplit residue is the real work item.
2. **Diacritic coverage, not length, is what threatens the engine.** A unit table built from
   unvowelled text differs from one built from a printed edition; every downstream score moves.
3. **No record in these datasets satisfies our citation gate.** They give collection, chapter
   and number; they do not give an edition or a named verifier, so by
   [05-METRICS_AND_GATES](../05-METRICS_AND_GATES.md) the completeness gate is 0% until a human
   attaches those two fields. That is a finding about the data, not about the tool.
4. **Duplication is structural, not accidental.** Identical matn across chains and near-duplicate
   pairs are exactly the ambiguity that makes accusation dangerous and retrieval necessary
   (E2).

## Samples for human inspection

Agent-reviewed, **not** scholar-reviewed. Each line is the extracted matn only.

- **nawawi40 #1** — إنَّمَا الْأَعْمَالُ بِالنِّيَّاتِ، وَإِنَّمَا لِكُلِّ امْرِئٍ مَا نَوَى، فَمَنْ كَانَتْ هِجْرَتُهُ إلَى اللَّهِ وَرَسُولِهِ فَهِجْرَتُهُ إلَى اللَّهِ وَرَسُولِهِ، وَمَنْ كَانَتْ هِجْرَتُهُ لِدُنْيَا يُصِيبُهَا أَوْ امْر
- **nawawi40 #2** — بَيْنَمَا نَحْنُ جُلُوسٌ عِنْدَ رَسُولِ اللَّهِ ذَاتَ يَوْمٍ، إذْ طَلَعَ عَلَيْنَا رَجُلٌ شَدِيدُ بَيَاضِ الثِّيَابِ، شَدِيدُ سَوَادِ الشَّعْرِ، لَا يُرَى عَلَيْهِ أَثَرُ السَّفَرِ، وَلَا يَعْرِفُهُ مِنَّا أَحَدٌ. حَتَّى
- **bulugh_almaram #1** — هُوَ اَلطُّهُورُ مَاؤُهُ, اَلْحِلُّ مَيْتَتُهُ
- **bulugh_almaram #2** — إِنَّ اَلْمَاءَ طَهُورٌ لَا يُنَجِّسُهُ شَيْءٌ
- **riyad_assalihin #1** — دعه فإن الحياء من الإيمان
- **riyad_assalihin #2** — الحياء لا يأتى إلا بخير
- **bukhari #1** — إِنَّمَا الْأَعْمَالُ بِالنِّيَّاتِ، وَإِنَّمَا لِكُلِّ امْرِئٍ مَا نَوَى، فَمَنْ كَانَتْ هِجْرَتُهُ إِلَى دُنْيَا يُصِيبُهَا أَوْ إِلَى امْرَأَةٍ يَنْكِحُهَا، فَهِجْرَتُهُ إِلَى مَا هَاجَرَ إِلَيْهِ
- **bukhari #2** — ‏ أَحْيَانًا يَأْتِينِي مِثْلَ صَلْصَلَةِ الْجَرَسِ ـ وَهُوَ أَشَدُّهُ عَلَىَّ ـ فَيُفْصَمُ عَنِّي وَقَدْ وَعَيْتُ عَنْهُ مَا قَالَ، وَأَحْيَانًا يَتَمَثَّلُ لِيَ الْمَلَكُ رَجُلاً فَيُكَلِّمُنِي فَأَعِي مَا يَقُولُ ‏

## What E1 changes in the plan

- The corpus is usable for a prototype **today**, with two blockers named: unsplit records and
  missing verification fields.
- E1's own kill criterion (<=5% unmatched to a printed reference with a named verifier) **cannot
  be evaluated from a dataset alone**; it needs the reviewer. The tool makes the review cheap: it
  prints the matn, the sanad and the failing cases.
- Bulk verifier work is unavoidable before any app ships hadith text, and it is human work.
