# Publishing this repository

GitHub access from the Arena sandbox can push to existing repositories but cannot create new ones
(the API answers `403 Resource not accessible by integration` for `createRepository`). So this
directory is a **finished study waiting for an address**.

## One command, where your `gh` is logged in

```bash
gh repo create HeshamAbuShaban/matn --public --source=. --remote=origin --push \
  --description "متن · دراسة جدوى: تتبع حفظ متن الحديث الصوتي — feasibility study for tracking hadith-matn memorisation with an on-device engine (Iqra/wird lineage)"
```

Without `gh`: create an empty repo named `matn` on github.com, then

```bash
git remote add origin https://github.com/HeshamAbuShaban/matn.git
git branch -M main
git push -u origin main
```

## Suggested topics

`hadith` `hifz` `memorisation` `speech-recognition` `feasibility-study` `on-device` `arabic-nlp`
`islamic-studies` `corpus-licensing`

## After publishing

- Docs licence: CC BY 4.0. No hadith text is included, and `corpus/` explains why.
- Start with `docs/06-EXPERIMENTS.md`; the first experiment costs two days and needs no model.
- Delete this file afterwards.
