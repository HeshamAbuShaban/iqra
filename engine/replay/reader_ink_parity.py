#!/usr/bin/env python3
"""A state colour must be readable on the page it is drawn on.

The reader's positional highlights used to paint the glyph itself in the
accent hue. That reads on the near-black night page and disappears on the
cream day page: gold #D9B36B on the day mat is 1.75:1, so the word the
reciter was on looked plain by day and coloured by night. The shipped rule
keeps the glyph in the page's own ink in both themes and puts the state in
the wash and, for the two "this is the word" marks, a 2dp outline.

This check pins the rule and measures the part that is arithmetic:

  1. the glyph of every positional state is `onSurface` (the page ink), not
     the state hue;
  2. the standing word and the recitation word carry `outline = true`, and
     the renderer strokes those boxes at 2dp rather than filling them;
  3. `onPaper` darkens a hue for the day page by one factor applied to all
     three channels;
  4. every state ink clears WCAG AA (4.5:1) on the day mat and on the
     default night mat, and the raw hue does not clear it on the day mat -
     which is why the darkening exists.

The day mat (#F6F1E3) is the surface `pageMat` paints behind the page image.
The page image's own paper is not in the repo, so this measures the mat, not
the image: the two are close, but no ratio for the image is claimed here.

Run: python3 engine/replay/reader_ink_parity.py
"""

import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
MAIN = HERE.parent.parent / "android/app/src/main/java/com/iqra/quran/ui/MainActivity.kt"
PREFS = HERE.parent.parent / "android/app/src/main/java/com/iqra/quran/ui/ReaderPrefs.kt"

AA = 4.5


def code(path: Path) -> str:
    """Source with comments removed, so a mention cannot satisfy a guard."""
    text = Path(path).read_text(encoding="utf-8")
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    return "\n".join(l for l in text.splitlines() if not l.strip().startswith("//"))


def hex_color(text: str, name: str):
    m = re.search(r"val %s\s*=\s*Color\(0x([0-9A-Fa-f]{8})\)" % re.escape(name), text)
    return m.group(1)[2:] if m else None


def luminance(h: str) -> float:
    def channel(c: int) -> float:
        c = c / 255.0
        return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4
    r, g, b = (int(h[i:i + 2], 16) for i in (0, 2, 4))
    return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)


def contrast(a: str, b: str) -> float:
    la, lb = sorted((luminance(a), luminance(b)), reverse=True)
    return (la + 0.05) / (lb + 0.05)


def darken(h: str, factor: float) -> str:
    return "".join("%02X" % round(int(h[i:i + 2], 16) * factor) for i in (0, 2, 4))


def main() -> int:
    ma = code(MAIN)
    prefs = code(PREFS)
    failures = []

    # 1. The visible palette is the last `return when (layer)`; the first is
    #    the hide-mode branch, whose positional arms are all masked.
    visible = ma.rsplit("return when (layer)", 1)[-1]
    for layer in ("AUDIO_WORD", "AUDIO", "RECITATION_WORD", "SELECTION"):
        if re.search(r"HighlightLayer\.%s\s*->\s*WordStyle\(onSurface" % layer, visible) is None:
            failures.append("the visible %s arm no longer keeps the glyph in onSurface" % layer)
    if len(re.findall(r"WordStyle\(onSurface", visible)) < 5:
        failures.append("a positional arm paints a hue on the glyph instead of the page ink")

    # 2. The two "this is the word" marks are outlined, and the renderer
    #    strokes them. A fill alone dims the bitmap glyphs it is drawn over.
    for layer in ("AUDIO_WORD", "RECITATION_WORD"):
        arm = re.search(r"HighlightLayer\.%s\s*->\s*WordStyle\([^\n]*" % layer, visible)
        if arm is None or "outline = true" not in arm.group(0):
            failures.append("the %s arm lost its outline" % layer)
    if "Stroke(width = 2.dp.toPx())" not in ma:
        failures.append("the renderer no longer strokes outlined boxes at 2dp")

    # 3. One darkening factor, all three channels.
    m = re.search(r"fun onPaper\(c: Color\).*?c\.red \* ([0-9.]+)f.*?"
                  r"c\.green \* ([0-9.]+)f.*?c\.blue \* ([0-9.]+)f", ma, re.S)
    if m is None:
        failures.append("onPaper no longer darkens a hue for the day page")
        factor = None
    elif not (m.group(1) == m.group(2) == m.group(3)):
        failures.append("onPaper applies different factors to r/g/b")
        factor = None
    else:
        factor = float(m.group(1))

    # 4. Contrast on both pages. Parse the colours rather than copy them, so a
    #    retuned constant is measured, not assumed.
    day = re.search(r"else Color\(0xFF([0-9A-Fa-f]{6})\)", ma)
    day = day.group(1) if day else None
    bg_default = re.search(r'getInt\("bgB",\s*(\d+)\)', prefs)
    night = "%02X" % int(bg_default.group(1)) * 3 if bg_default else "000000"
    if day is None:
        failures.append("the day page mat colour is gone")
    if factor is not None and day is not None:
        for name in ("accentColor", "wrongColor", "goldColor", "amberColor"):
            raw = hex_color(ma, name)
            if raw is None:
                failures.append("the %s constant is gone" % name)
                continue
            ink = darken(raw, factor)
            day_cr = contrast(ink, day)
            night_cr = contrast(raw, night)
            if day_cr < AA:
                failures.append("%s day ink #%s is %.2f:1 on #%s, under %.1f"
                                % (name, ink, day_cr, day, AA))
            if night_cr < AA:
                failures.append("%s night ink #%s is %.2f:1 on #%s, under %.1f"
                                % (name, raw, night_cr, night, AA))
            if contrast(raw, day) >= AA:
                failures.append("%s needs no day darkening (raw is already %.2f:1)"
                                % (name, contrast(raw, day)))

    if failures:
        for f in failures:
            print("FAIL reader_ink_parity - " + f)
        return 1
    print("PASS reader_ink_parity PASS: the glyph keeps the page ink, the two "
          "standing marks are outlined at 2dp, and every state ink clears "
          "%.1f:1 on the day and night pages" % AA)
    return 0


if __name__ == "__main__":
    sys.exit(main())
