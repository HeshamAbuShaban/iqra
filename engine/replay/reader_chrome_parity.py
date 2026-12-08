#!/usr/bin/env python3
"""The reader's chrome belongs to the app on screen, not to a fixed palette.

Three complaints this pins, all measured on the device on 2026-12-05:

  1. the reader kept NightGarden's teal and gold while the app was on
     FancyLight or Ink and Silver, so its controls were another app's colours
     (Ink and Silver's gold is 1.5:1 on the cream page);
  2. the transparent system bars showed the window background, which stayed on
     the app theme, so a black reader sat under a pale status band and a cream
     reader on a dark theme under white icons;
  3. the "Move to" dialog was three unsearchable dropdowns, and the magnifier
     could not find a surah, an ayah reference, or a page at all.

Run: python3 engine/replay/reader_chrome_parity.py
"""

import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
MAIN = HERE.parent.parent / "android/app/src/main/java/com/iqra/quran/ui/MainActivity.kt"


def code(path: Path) -> str:
    """Source with comments removed, so a mention cannot satisfy a guard."""
    text = Path(path).read_text(encoding="utf-8")
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    return "\n".join(l for l in text.splitlines() if not l.strip().startswith("//"))


def main() -> int:
    ma = code(MAIN)
    failures = []

    # 1. The reader's accent and gold are the picked theme's, not constants.
    if "readableInk(themeCols.accent" not in ma:
        failures.append("the reader accent is not derived from the theme accent")
    if "readableInk(themeCols.gold" not in ma:
        failures.append("the reader gold is not derived from the theme gold")
    if "containerColor = readerAccent" not in ma:
        failures.append("the Recite control no longer uses the theme-derived accent")

    # 2. The reader reports its own paper up, and hands it back on exit.
    if not re.search(r"DisposableEffect\(night\)\s*\{[^}]*onBarMode\(night\)", ma, re.S):
        failures.append("the reader no longer reports its day/night paper")
    if "onBarMode(null)" not in ma:
        failures.append("the reader does not hand the bars back on exit")
    if "isAppearanceLightStatusBars = !barNight" not in ma:
        failures.append("status-bar icons do not flip with the reader's paper")
    if "isAppearanceLightNavigationBars = !barNight" not in ma:
        failures.append("navigation-bar icons do not flip with the reader's paper")

    # 3. The bar surfaces are the reader scheme's own surfaceVariant values.
    if not re.search(
        r"when \(readerNight\)\s*\{[^}]*true -> Color\(0xFF1A1A1C\)"
        r"[^}]*false -> Color\(0xFFEFE6CF\)", ma, re.S
    ):
        failures.append("the system bars do not paint the reader's day/night surface")
    if not re.search(r"surfaceVariant\s*=\s*if \(night\) Color\(0xFF1A1A1C\) else Color\(0xFFEFE6CF\)", ma):
        failures.append("the reader scheme's surfaceVariant no longer matches the bars")

    # 4. Find reads all four kinds of query, and replaces the old picker.
    for param in ("pageSurah", "pageOfAyah", "queryAyat", "onJumpPage", "onJumpAyah"):
        if param not in ma:
            failures.append("Find lost its %s input" % param)
    if "com.iqra.quran.data.AyahSearch.normalize" not in ma:
        failures.append("Find can no longer match an Arabic surah name")
    if "LocalLayoutDirection provides LayoutDirection.Ltr" not in ma:
        failures.append("Find is laid out right-to-left as English chrome")
    if re.search(r"private fun JumpPicker\(", ma):
        failures.append("the unsearchable Move-to picker is back")
    if '"Move to"' in ma:
        failures.append("the Move-to dialog is back")

    if failures:
        for f in failures:
            print("FAIL reader_chrome_parity - " + f)
        return 1
    print("PASS reader_chrome_parity PASS: the reader follows the picked theme, "
          "the system bars follow its paper, and Find reads page, surah, ayah "
          "and word")
    return 0


if __name__ == "__main__":
    sys.exit(main())
