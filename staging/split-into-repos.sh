#!/usr/bin/env bash
# Separate the two staged projects into their own git repositories and push them.
#
#   ./staging/split-into-repos.sh            # build locally, do not push
#   ./staging/split-into-repos.sh --push     # also `gh repo create` + push
#
# Why this exists: they were written inside the Iqra checkout only because the
# sandbox that produced them could not create new GitHub repositories. Their
# content is independent; this script gives each a clean history rooted at its
# own first commit, so nothing of Iqra's history travels with them.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT="${OUT:-$(dirname "$HERE")/../adhkar-and-hadith-repos}"
PUSH=0
[[ "${1:-}" == "--push" ]] && PUSH=1

mkdir -p "$OUT"

split_one() {
  local name="$1" desc="$2"
  local src="$HERE/$name" dst="$OUT/$name"
  rm -rf "$dst"
  mkdir -p "$dst"
  (cd "$src" && tar --exclude=.git --exclude=__pycache__ -cf - .) | (cd "$dst" && tar -xf -)
  local msg="initial commit: $name"
  if [[ "$name" == "wird" ]]; then
    msg="wird: hands-free tracking kernel for adhkar and awrad

Aligned DP kernel, compact contiguous-span scoring, sustained-evidence lock,
watermark against echo-counting, repetition state, bounded forward band with
jump-as-a-claim, a unit n-gram retrieval index, a cited corpus loader, and a
42-check gate that declares its own gaps.

Ported discipline from Iqra (MIT); no Iqra file was modified."
  else
    msg="matn: feasibility study and prototype for hadith-matn memorisation

Verdict per scope, corpus/licensing findings, the retrieval stage a forward
band cannot replace, four experiments actually run on 10,982 real records
(E1 corpus, E2 retrieval over 8,984 matn, E3 a full session, E3b a rejected
hypothesis), the metrics that decide go/no-go, and the ethical limits.

Documentation and tooling only: no hadith text is redistributed."
  fi
  (cd "$dst" && git init -q -b main \
    && git add -A \
    && git -c user.name="HeshamAbuShaban" -c user.email="hesham@users.noreply.github.com" \
         commit -q -m "$msg" \
    && git log --oneline -1)
  if [[ $PUSH -eq 1 ]]; then
    (cd "$dst" && gh repo create "HeshamAbuShaban/$name" --public --source=. --remote=origin --push --description "$desc")
  fi
  echo "  -> $dst"
}

echo "building clean repositories in $OUT"
split_one wird "وِرد · hands-free adhkar/awrad tracking kernel: one alphabet, contiguous evidence, sustained-lock advance, watermark against echo-counting"
split_one matn "متن · feasibility study and prototype for tracking hadith-matn memorisation on device (Iqra/wird lineage)"

echo
echo "done. Each directory is a standalone repository with one root commit."
[[ $PUSH -eq 0 ]] && echo "re-run with --push to create them on GitHub (needs a token allowed to create repositories)."
