#!/usr/bin/env python3
"""Put the word boundaries of `word_aligned_phonemes.json` where the mushaf has them.

    python3 engine/words/repair_table.py          # say what is wrong
    python3 engine/words/repair_table.py --write  # and correct it

The table gives each word of the mushaf the units the recogniser was taught to write for
it. It was sliced by counting units. Where the source had one alef too many or too few,
every later word of the ayah got a sound of its neighbour, and a slip in one word was
shown on another. 31 more ayat had another number of words than the mushaf, and those the
app did not judge at all.

Only the boundaries move. The units of an ayah, read in order, are the same before and
after: what is recognised, and what the lock follows, cannot change.
"""
import json
import sys

from words import TABLE, forms, plain, spell

LONG = "AIU"


def letters(sounds):
    """The sounds without their short vowels: what a word cannot lose and stay itself."""
    return [c for c in sounds if c not in "aiu"]


def deal(units, words):
    """Give every unit of an ayah, in order, to one of [words] (plain sounds)."""
    have = [(plain(u)[0], u) for u in units]
    want = [(c, i) for i, w in enumerate(words) for c in letters(w)]
    n, m = len(have), len(want)
    cost = [[2 * (i + j) if not i or not j else 0 for j in range(m + 1)] for i in range(n + 1)]
    for i in range(1, n + 1):
        for j in range(1, m + 1):
            pair = cost[i - 1][j - 1] + (0 if have[i - 1][0] == want[j - 1][0] else 3)
            cost[i][j] = min(pair, cost[i - 1][j] + 2, cost[i][j - 1] + 2)
    owner = [None] * n
    i, j = n, m
    while i and j:
        if cost[i][j] == cost[i - 1][j - 1] + (0 if have[i - 1][0] == want[j - 1][0] else 3):
            i, j = i - 1, j - 1
            owner[i] = want[j][1]
        elif cost[i][j] == cost[i - 1][j] + 2:
            i -= 1
        else:
            j -= 1
    # A unit of its own accord belongs with the sound before it: a vowel's length.
    for i in range(n):
        if owner[i] is None:
            owner[i] = owner[i - 1] if i else 0
    return [[u for u, o in zip(units, owner) if o == w] for w in range(len(words))]


def main() -> int:
    table = json.load(open(TABLE, encoding="utf-8"))
    recounted = moved = 0
    for key, words in forms().items():
        usual = [w[0] for w in words]
        have = table[key]
        slipped = len(have) != len(usual) or any(letters(spell(h)) != letters(u) for h, u in zip(have, usual))
        if not slipped:
            continue
        new = deal([u for w in have for u in w], usual)
        assert [u for w in new for u in w] == [u for w in have for u in w] and all(new), key
        if new == have:
            continue
        if len(have) != len(new):
            recounted += 1
            print(f"{key}: {len(have)} words in the table, {len(new)} in the mushaf")
        else:
            moved += 1
            i = next(i for i in range(len(new)) if have[i] != new[i])
            print(f"{key}: {sum(a != b for a, b in zip(have, new))} of {len(new)} words; "
                  f"word {i + 1}: {' '.join(have[i])}  ->  {' '.join(new[i])}")
        table[key] = new
    print(f"\n{recounted} ayat had another number of words than the mushaf; in {moved} more a sound "
          f"had slipped into a neighbouring word")
    if recounted + moved and "--write" in sys.argv:
        TABLE.write_text(json.dumps(table, ensure_ascii=False), encoding="utf-8")
        print(f"written: {TABLE.name}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
