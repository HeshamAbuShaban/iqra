# Publishing this repository

GitHub access from the Arena sandbox can push to existing repositories but cannot create new ones
(the API answers `403 Resource not accessible by integration` for `createRepository`). So this
directory is a **finished repository waiting for an address**.

## One command, from a machine where your `gh` is logged in

```bash
cd wird   # this directory, wherever you copied it
gh repo create HeshamAbuShaban/wird --public --source=. --remote=origin --push \
  --description "وِرد · محرك تتبع الأذكار والأوراد: يعرف موضعك ويتقدم تلقائيًا بلا زر التالي — hands-free adhkar/awrad tracking kernel: one alphabet, contiguous evidence, sustained-lock advance, watermark against echo-counting"
```

Without `gh`: create an empty repo on github.com named `wird` (no README), then

```bash
git remote add origin https://github.com/HeshamAbuShaban/wird.git
git branch -M main
git push -u origin main
```

## Suggested topics

`adhkar` `awrad` `dhikr` `speech-recognition` `offline-first` `android` `on-device` `arabic-nlp`
`kotlin` `python` `islamic-apps`

## After publishing

- The gate must be green on the first CI run: `.github/workflows/gate.yml` runs
  `python3 engine/replay/run_checks.py` (36 checks, 4 declared gaps) and the synthetic replay.
- Then delete this file and the `_staging` copy. Nothing here belongs in Iqra.

## What is intentionally absent

No model, no audio, no `data/` beyond a labelled synthetic sample, no licence to publish an adhkar
book. Read `docs/LIMITS.md` before writing a release note.
