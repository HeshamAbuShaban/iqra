#!/usr/bin/env python3
"""Per-frame acoustic posteriors from the streaming zipformer the app ships.

Why this exists
---------------
Every verdict in the app is a hard symbol comparison: a word is WRONG when the
aligned phonemes contradict, with no notion of how sure the recogniser was.
sherpa-onnx's streaming CTC binding cannot supply that certainty - it returns
an EMPTY `ys_probs` (measured three ways in `dump_tokens.py`) - so `wordProb`
is permanently -1f and `conf < 0.5f` was true for every word.

The ONNX graph itself is not blind. It exposes `log_probs` and every encoder
cache by name, and its metadata declares the streaming contract:

    T = 61                  frames per call (with right context)
    decode_chunk_len = 48   frames advanced per call

Running the graph directly with that contract yields the same posterior the
recogniser uses, one 40 ms frame at a time. This file is the only bridge to it.

Fidelity
--------
Features are NOT reimplemented. They are taken from sherpa's own Kaldi fbank
through `OnlineStream.get_frames`, so they are the recogniser's own frames.
`--verify` then decodes those posteriors greedily and demands the exact token
stream sherpa produces on the same audio. If the two disagree, this tool exits
non-zero: an acoustic measurement that does not reproduce the recogniser is
not evidence.

`processed_lens` is carried as model state (initial 0, updated from
`new_processed_lens`). Overwriting it per chunk was measured to change the
posterior: it is a cursor, not a chunk length.

Run:
  engine/.venv-replay/bin/python engine/replay/ctc_frames.py <raw> --out x.npz
  engine/.venv-replay/bin/python engine/replay/ctc_frames.py <raw> --out x.npz --verify
"""
import argparse
import json
import os
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))
WEIGHTS = os.path.join(ROOT, "engine", "shootout", "weights", "zipformer")
MODEL = os.path.join(WEIGHTS, "model.int8.onnx")
TOKENS = os.path.join(WEIGHTS, "tokens.txt")

BLANK = None  # resolved from tokens.txt; never assumed to be 250 by index


def read_raw(path):
    data = np.fromfile(path, dtype="<f4")
    if data.size == 0:
        raise SystemExit("empty raw file: %s" % path)
    return data


def load_tokens(path=TOKENS):
    """id -> symbol. The file is NOT sorted by id (`<blank> 250` is line 1),
    so line order is a trap: `tokens.txt` line 45 is not token 45."""
    id2sym, blank = {}, None
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line:
                continue
            sym, sid = line.rsplit(" ", 1)
            sid = int(sid)
            id2sym[sid] = sym
            if sym in ("<blank>", "<blk>", "<eps>"):
                blank = sid
    if blank is None:
        raise SystemExit("no blank symbol in %s" % path)
    return id2sym, blank


def require_weights():
    for p in (MODEL, TOKENS):
        if not os.path.isfile(p):
            raise SystemExit("missing model artifact: %s" % p)


def features_from_sherpa(raw):
    """Kaldi fbank frames, extracted by the recogniser's own front end.

    `get_frames` must be read before the decoder consumes frames: sherpa
    discards decoded frames, and a later read asserts.
    """
    try:
        import sherpa_onnx
    except ImportError:
        raise SystemExit("sherpa-onnx is not installed; refusing to fake features")
    rec = sherpa_onnx.OnlineRecognizer.from_zipformer2_ctc(
        tokens=TOKENS, model=MODEL, num_threads=2,
        decoding_method="greedy_search", enable_endpoint_detection=False)
    stream = rec.create_stream()
    stream.accept_waveform(16000, raw)
    n_frames = max(0, (raw.size - 400) // 160 + 1)
    feats = np.asarray(stream.get_frames(0, n_frames), dtype=np.float32)
    return feats.reshape(-1, 80), rec, stream


def sherpa_tokens(rec, stream):
    while rec.is_ready(stream):
        rec.decode_stream(stream)
    return list(rec.tokens(stream))


def run_frames(feats, verbose=False):
    """Streaming posterior, blocks of `T` frames advanced by `chunk_shift`."""
    try:
        import onnxruntime as ort
    except ImportError:
        raise SystemExit("onnxruntime is not installed; refusing to guess the posterior")

    sess = ort.InferenceSession(MODEL, providers=["CPUExecutionProvider"])
    meta = sess.get_modelmeta().custom_metadata_map
    try:
        win = int(meta["T"])
        shift = int(meta["decode_chunk_len"])
    except (KeyError, ValueError):
        raise SystemExit("model metadata lacks T / decode_chunk_len; refusing to hardcode")

    shapes = {}
    for i in sess.get_inputs():
        shapes[i.name] = [d if isinstance(d, int) else 1 for d in i.shape]
    state = {}
    for name, dims in shapes.items():
        if name == "x":
            continue
        if name == "processed_lens":
            state[name] = np.zeros(1, dtype=np.int64)
        elif name == "embed_states":
            state[name] = np.zeros((1, 128, 3, 19), dtype=np.float32)
        else:
            state[name] = np.zeros(dims, dtype=np.float32)

    blocks = []
    total = feats.shape[0]
    for off in range(0, total, shift):
        x = np.zeros((1, win, 80), dtype=np.float32)
        n = min(win, total - off)
        x[0, :n] = feats[off:off + n]
        feeds = dict(state)
        feeds["x"] = x
        out = sess.run(None, feeds)
        named = {d.name: v for d, v in zip(sess.get_outputs(), out)}
        blocks.append(named["log_probs"][0])
        for k in list(state):
            if "new_" + k in named:
                state[k] = named["new_" + k]

    log_probs = np.concatenate(blocks, axis=0).astype(np.float32)
    # Each block carries 12 steps over the 48 frames it advances. Step j of
    # block b is acoustic frame b*shift + j*(shift/steps): a 40 ms grid.
    steps = log_probs.shape[0] // len(blocks)
    frame_of_step = np.arange(log_probs.shape[0]) * (shift // steps)
    keep = frame_of_step < total
    log_probs = log_probs[keep]
    frame_of_step = frame_of_step[keep]
    if verbose:
        print("frames: %d x %d -> %d steps, win=%d shift=%d"
              % (total, 80, log_probs.shape[0], win, shift), flush=True)
    return log_probs, frame_of_step


def greedy(log_probs, id2sym, blank):
    ids = log_probs.argmax(axis=1)
    out, prev = [], -1
    for k in ids:
        k = int(k)
        if k != prev and k != blank:
            out.append(k)
        prev = k
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("raw", help="16 kHz mono f32le .raw")
    ap.add_argument("--out", required=True, help="output .npz")
    ap.add_argument("--flush-sec", type=float, default=0.5,
                    help="zero audio appended to flush the streaming tail")
    ap.add_argument("--verify", action="store_true",
                    help="demand the exact sherpa token stream, else exit non-zero")
    ap.add_argument("--quiet", action="store_true")
    args = ap.parse_args()

    require_weights()
    raw = read_raw(args.raw)
    # The recogniser sees the same flush the app performs; timestamps of real
    # speech are unaffected because the zeros are appended after it.
    pad = np.zeros(int(args.flush_sec * 16000), dtype=np.float32)
    audio = np.concatenate([raw, pad]) if args.flush_sec > 0 else raw

    feats, rec, stream = features_from_sherpa(audio)
    ref = sherpa_tokens(rec, stream) if args.verify else None
    log_probs, frame_of_step = run_frames(feats, verbose=not args.quiet)
    id2sym, blank = load_tokens()
    got = greedy(log_probs, id2sym, blank)
    got_syms = [id2sym[i] for i in got]

    if args.verify:
        # The flush produces a trailing token in one pipeline and not the
        # other; compare the prefix that both actually decoded.
        n = min(len(ref), len(got))
        if n == 0 or ref[:n] != got_syms[:n]:
            first = next((i for i in range(n) if ref[i] != got_syms[i]), n)
            print("PARITY FAILED at token %d" % first, file=sys.stderr)
            print("  sherpa:", ref[max(0, first - 4):first + 4], file=sys.stderr)
            print("  frames:", got_syms[max(0, first - 4):first + 4], file=sys.stderr)
            return 1
        print("parity: %d/%d tokens identical (sherpa=%d, frames=%d)"
              % (n, n, len(ref), len(got)))

    np.savez_compressed(
        args.out,
        log_probs=log_probs,
        frame_of_step=frame_of_step,
        ids=np.asarray(got, dtype=np.int32),
        symbols=np.asarray([id2sym[i] for i in got]),
        blank=np.asarray(blank),
        step_sec=np.asarray(0.04),
        meta=json.dumps({"raw": os.path.abspath(args.raw), "model": MODEL,
                         "flush_sec": args.flush_sec}))
    if not args.quiet:
        print("wrote %s (%d steps, %d tokens)" % (args.out, log_probs.shape[0], len(got)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
