# If the history looks rolled back

Twice now the sandbox has handed back this checkout with the branch sitting on
`fa8e8ce` while the working files were intact — the work was all there, but every
commit was missing locally and present on the remote. Nothing was lost.

The recovery that works, without touching the working tree:

```bash
git fetch origin arena/2fe5c3c0-iqra
# if `git log --oneline -1` is not the newest commit you made:
git log -1 --format=%B > /tmp/msg.txt     # keep the message of your local commit
git reset --soft origin/arena/2fe5c3c0-iqra
git status --porcelain                    # only the *new* work should be staged
git commit -F /tmp/msg.txt && git push origin arena/2fe5c3c0-iqra
```

`--soft` moves the branch without touching the index, so files whose content
already matches the remote simply stop showing up. A plain `merge --ff-only`
fails when the untracked working files are the same paths the merge would
create; that is why this note exists.
