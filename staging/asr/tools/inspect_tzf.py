#!/usr/bin/env python3
"""Read a TinyASR `.tzf` model pack and say what is inside it.

Why this exists: Telegram's TinyASR is the first on-device Arabic ASR that is
small enough and licensed well enough (Apache-2.0) to consider for Wird's
recogniser. Before planning anything on top of it, we need to know what the
Arabic pack actually contains — architecture, layer shapes, tokeniser size,
quantisation — from the file itself rather than from a blog post.

The format is defined by `src/model.rs` in https://github.com/dkaraush/tinyasr
(`Tensors::parse_cursor`). Everything here is a straight port of that reader,
so a failure to parse is a real disagreement with the implementation, not a
guess of ours.

    python3 tools/inspect_tzf.py /home/user/data/ar.tzf.gz --out docs/TINYASR-AR-PACK.md

The pack is not committed: weights are 30 MB per language and this repository is
about the engine, not about redistributing models. `fetch_pack.py` downloads one
and checks its sha256.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import struct
import sys
from collections import Counter
from pathlib import Path

MAGICS = {b"TZF1": 1, b"TZF2": 2, b"TZF3": 3, b"TZF4": 4, b"TZF5": 5, b"TZF6": 6, b"TZF7": 7}


class Reader:
    """Cursor over bytes with the same primitives as the Rust one."""

    def __init__(self, data: bytes) -> None:
        self.b = data
        self.p = 0

    def take(self, n: int) -> bytes:
        end = self.p + n
        if end > len(self.b):
            raise ValueError(f"truncated at {self.p}, wanted {n} bytes")
        out = self.b[self.p : end]
        self.p = end
        return out

    def skip(self, n: int) -> int:
        start = self.p
        self.take(n)
        return start

    def u8(self) -> int:
        return self.take(1)[0]

    def u16(self) -> int:
        return struct.unpack("<H", self.take(2))[0]

    def u32(self) -> int:
        return struct.unpack("<I", self.take(4))[0]

    def i32(self) -> int:
        return struct.unpack("<i", self.take(4))[0]

    def string(self) -> str:
        return self.take(self.u16()).decode("utf-8")

    def align4(self) -> None:
        pad = (4 - (self.p % 4)) % 4
        if pad:
            self.skip(pad)


def parse(path: Path) -> dict:
    raw = path.read_bytes()
    data = gzip.decompress(raw) if raw[:2] == b"\x1f\x8b" else raw
    r = Reader(data)
    magic = r.take(4)
    if magic not in MAGICS:
        raise ValueError(f"not a tinyasr pack: magic {magic!r}")
    version = MAGICS[magic]
    integer = version >= 2

    cfg = {r.string(): r.i32() for _ in range(r.u32())}
    text = {r.string(): r.string() for _ in range(r.u32())} if integer else {}

    tensors: dict[str, dict] = {}
    for _ in range(r.u32()):
        name = r.string()
        is_int = integer and r.u8() == 1
        dims = [r.u32() for _ in range(r.u8())]
        count = 1
        for d in dims:
            count *= d
        if not is_int:
            r.align4()
            offset = r.skip(count * 4)
            tensors[name] = {"dims": dims, "count": count, "kind": "f32", "offset": offset}
            continue
        bits, group, scale_type = r.u8(), r.u32(), r.u8()
        r.align4()
        rows = dims[0] if dims else 0
        row = -(-(count // rows) // group) * group
        total = rows * row
        raw_len = total if bits == 8 else -(-total // 2)
        offset = r.skip(raw_len)
        r.align4()
        scales = total // group
        scale_len = scales * (2 if scale_type == 1 else 4)
        scale_off = r.skip(scale_len)
        tensors[name] = {
            "dims": dims,
            "count": count,
            "kind": f"int{bits}",
            "group": group,
            "scale": "f16" if scale_type == 1 else "f32",
            "offset": offset,
            "raw_len": raw_len,
        }

    pieces = [r.string() for _ in range(r.u32())]
    return {
        "file": str(path),
        "bytes_on_disk": len(raw),
        "bytes_uncompressed": len(data),
        "sha256": hashlib.sha256(raw).hexdigest(),
        "magic": magic.decode(),
        "version": version,
        "consumed": r.p,
        "trailing_bytes": len(data) - r.p,
        "config": cfg,
        "text": text,
        "tensors": tensors,
        "pieces": pieces,
        "params": sum(t["count"] for t in tensors.values()),
    }


def dequantize(path: Path, info: dict, name: str) -> list[float]:
    """Expand one integer tensor to floats, to prove the reader is right.

    The scale layout is the one `Tensors::take` implements: one scale per
    `group` weights along a row, rows padded to a multiple of `group`.
    """
    raw = path.read_bytes()
    data = gzip.decompress(raw) if raw[:2] == b"\x1f\x8b" else raw
    t = info["tensors"][name]
    rows, count = t["dims"][0], t["count"]
    row = -(-(count // rows) // t["group"]) * t["group"]
    packed = data[t["offset"] : t["offset"] + t["raw_len"]]
    codes: list[int] = []
    if t["kind"] == "int8":
        codes = [b - 256 if b > 127 else b for b in packed]
    else:
        # int4 is offset by 8: the code is the nibble minus 8, low nibble first.
        for byte in packed:
            codes.append((byte & 0x0F) - 8)
            codes.append((byte >> 4) - 8)
    sc_off = t["offset"] + t["raw_len"]
    sc_off += (4 - (sc_off % 4)) % 4
    n_scales = rows * row // t["group"]
    if t["scale"] == "f16":
        scales = list(struct.unpack(f"<{n_scales}e", data[sc_off : sc_off + 2 * n_scales]))
    else:
        scales = list(struct.unpack(f"<{n_scales}f", data[sc_off : sc_off + 4 * n_scales]))
    out: list[float] = []
    for i, code in enumerate(codes[: rows * row]):
        out.append(code * scales[(i // t["group"])])
    per_row = row
    flat: list[float] = []
    for r in range(rows):
        flat.extend(out[r * per_row : r * per_row + (count // rows)])
    return flat


def summarise(info: dict, sample: str | None) -> str:
    cfg = info["config"]
    tensors = info["tensors"]
    kinds = Counter(t["kind"] for t in tensors.values())
    lines = [
        f"# TinyASR `{Path(info['file']).name}` — what is inside the pack",
        "",
        "Generated by `tools/inspect_tzf.py`, a straight port of the reader in",
        "`src/model.rs` of https://github.com/dkaraush/tinyasr (Apache-2.0).",
        "",
        "| | |",
        "|---|---|",
        f"| magic | `{info['magic']}` (format version {info['version']}) |",
        f"| on disk | {info['bytes_on_disk']:,} bytes (gzipped) |",
        f"| uncompressed | {info['bytes_uncompressed']:,} bytes |",
        f"| sha256 (compressed) | `{info['sha256']}` |",
        f"| tensors | {len(tensors):,} |",
        f"| parameters | {info['params']:,} |",
        f"| tokeniser pieces | {len(info['pieces']):,} |",
        f"| storage | {', '.join(f'{k}×{v}' for k, v in sorted(kinds.items()))} |",
        f"| parse consumed | {info['consumed']:,} of {info['bytes_uncompressed']:,} bytes "
        f"({info['trailing_bytes']} trailing) |",
        "",
        "## Settings the file declares",
        "",
        "| key | value |",
        "|---|---|",
    ]
    for key in sorted(cfg):
        lines.append(f"| `{key}` | {cfg[key]} |")
    lines += ["", "## Text rules", "", "| key | value |", "|---|---|"]
    for key in sorted(info["text"]):
        value = info["text"][key].replace("|", "\\|")
        if len(value) > 80:
            value = value[:77] + "…"
        lines.append(f"| `{key}` | `{value}` |")

    lines += ["", "## Largest tensors", "", "| tensor | shape | kind | values |", "|---|---|---|---|"]
    biggest = sorted(tensors.items(), key=lambda kv: kv[1]["count"], reverse=True)[:24]
    for name, t in biggest:
        lines.append(f"| `{name}` | {'×'.join(map(str, t['dims']))} | {t['kind']} | {t['count']:,} |")

    if sample:
        values = dequantize(Path(info["file"]), info, sample)
        lines += [
            "",
            "## Dequantisation spot check",
            "",
            f"`{sample}` expanded to {len(values):,} floats: "
            f"min {min(values):+.4f}, max {max(values):+.4f}, "
            f"mean {sum(values) / len(values):+.5f}. "
            "Plausible weight magnitudes are the cheap proof that the scale layout in the reader is right.",
            "",
        ]
    return "\n".join(lines)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("pack", type=Path)
    ap.add_argument("--out", type=Path, help="write a markdown summary here")
    ap.add_argument("--json", type=Path, help="write the full inventory here")
    ap.add_argument("--sample", default=None, help="tensor to dequantise as a spot check")
    args = ap.parse_args()

    info = parse(args.pack)
    report = summarise(info, args.sample)
    print(report)
    if args.out:
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(report + "\n", encoding="utf-8")
    if args.json:
        args.json.parent.mkdir(parents=True, exist_ok=True)
        args.json.write_text(json.dumps(info, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
