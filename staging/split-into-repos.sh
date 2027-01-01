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
  (cd "$dst" && git init -q -b main \
    && git add -A \
    && git -c user.name="HeshamAbuShaban" -c user.email="hesham@users.noreply.github.com" \
         commit -q -m "$(head -n 1 "$src/PUBLISH.md" >/dev/null 2>&1; echo "initial commit")" \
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
