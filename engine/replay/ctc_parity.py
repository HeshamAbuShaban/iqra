#!/usr/bin/env python3
"""The posterior bridge must decode exactly what sherpa decodes.

`sherpa-onnx`'s streaming CTC binding returns an empty `ys_probs`, so the app's
`wordProb` is permanently -1. `ctc_frames.py` is the only bridge to the
recogniser's real confidence: it runs the shipped ONNX graph directly. A bridge
that silently diverges is worse than no bridge, so this check demands the exact
token stream on a real clip and pins the two things that broke it before:

  * `tokens.txt` is NOT sorted by id (`<blank> 250` is line 1). Indexing by line
    number produced a plausible but wrong stream; the map is built from the
    second column, and the direct lookup is asserted here.
  * `processed_lens` is a model cursor, not a chunk length. It is carried from
    `new_processed_lens`; the parity run is what proves the streaming contract.

Run:  engine/.venv-replay/bin/python engine/replay/ctc_parity.py
"""
import os
import re
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
WEIGHTS = os.path.join(ROOT, "engine", "shootout", "weights", "zipformer")
MODEL = os.path.join(WEIGHTS, "model.int8.onnx")
RAW = os.path.join(ROOT, "engine", "corpus", "raw", "112.raw")
PARITY = re.compile(
    r"parity: (\d+)/(\d+) tokens identical \(sherpa=(\d+), frames=(\d+)\)")


def main() -> int:
    sys.path.insert(0, HERE)
    import ctc_frames as cf

    bad = []
    id2sym, blank = cf.load_tokens()
    if id2sym.get(blank) not in ("<blank>", "<blk>", "<eps>"):
        bad.append("the blank id %r does not hold a blank symbol" % blank)
    if id2sym.get(250) != "<blank>":
        bad.append("token 250 is %r, not `<blank>`; the id map is probably "
                   "built by line order (tokens.txt is not sorted by id)"
                   % id2sym.get(250))
    if len(id2sym) < 100:
        bad.append("only %d token ids loaded; the map is truncated" % len(id2sym))

    import onnxruntime as ort
    meta = ort.InferenceSession(MODEL, providers=["CPUExecutionProvider"]
                                ).get_modelmeta().custom_metadata_map
    if meta.get("T") != "61" or meta.get("decode_chunk_len") != "48":
        bad.append("the model's streaming contract is T=%r shift=%r, not "
                   "T=61 shift=48; the frame grid cannot be assumed"
                   % (meta.get("T"), meta.get("decode_chunk_len")))

    with tempfile.TemporaryDirectory() as td:
        out = os.path.join(td, "parity.npz")
        p = subprocess.run(
            [sys.executable, os.path.join(HERE, "ctc_frames.py"), RAW,
             "--out", out, "--verify", "--quiet"],
            capture_output=True, text=True)
    if p.returncode != 0:
        tail = (p.stderr.strip().splitlines() or
                ["exit %d" % p.returncode])[-1]
        bad.append("the parity run failed: %s" % tail)
    m = PARITY.search(p.stdout + "\n" + p.stderr)
    if not m:
        bad.append("no parity ratio was reported; the run decoded nothing "
                   "it could compare")
    else:
        n, same, sherpa_n, frames_n = (int(x) for x in m.groups())
        if n == 0:
            bad.append("parity compared 0 tokens; a PASS over an empty stream "
                       "proves nothing")
        if n != same or n != sherpa_n:
            bad.append("only %d of %d tokens were compared (sherpa=%d, "
                       "frames=%d)" % (same, sherpa_n, sherpa_n, frames_n))
        # The flush can add one trailing token to one pipeline only; anything
        # larger is a real divergence, not the documented tail effect.
        if abs(sherpa_n - frames_n) > 1:
            bad.append("the two pipelines produced %d and %d tokens"
                       % (sherpa_n, frames_n))

    if bad:
        for b in bad:
            print("FAIL: %s" % b)
        return 1
    print("PASS: %d/%d tokens identical on 112.raw; token 250 is `<blank>`; "
          "T=61 shift=48" % (n, n))
    return 0


if __name__ == "__main__":
    sys.exit(main())
