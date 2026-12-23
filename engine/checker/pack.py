#!/usr/bin/env python3
"""Pack Tilawa's word checker so that sherpa-onnx, which the app already carries, can run it.

    pack.py tilawa-v5-word-microscope-int8-1.onnx android/app/src/main/assets

The model (Tilawa v5, by Yazin Sai, MIT) hears one word and gives, for every 20 ms, how
likely each of 38 sounds is. sherpa-onnx returns the text of tokens and no scores. So the
packed graph hands its scores over AS tokens: 38 for every moment, one for each sound, each
naming the sound's log-probability in steps of 0.25. `ml/WordChecker.kt` reads them back.
No weight is changed; the input is normalised inside the graph, as the model's own runtime
does it outside.

Needs `onnx` (1.24.0 wrote the shipped file) and `numpy`.
"""
import hashlib
import sys

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper

SOURCE = "https://github.com/yazinsai/tilawa/releases/download/models-v3/tilawa-v5-word-microscope-int8-1.onnx"
SHA256 = "419d9d508b8898e015043e64611961d63cbcee956f963f965b62f63827058013"
LEVELS, STEP, SOUNDS = 64, 0.25, 38

src, out = sys.argv[1:3]
data = open(src, "rb").read()
if hashlib.sha256(data).hexdigest() != SHA256:
    sys.exit(f"not the file this was written for; it is {SOURCE}")
model = onnx.load_from_string(data)
g = model.graph


def const(name, value, kind):
    g.initializer.append(numpy_helper.from_array(np.asarray(value, kind), name))


VOCAB = 1 + 2 * LEVELS
for name, value in dict(one=[1], all=[-1], first=[0], n0=0, n1=1, two=2, levels=LEVELS, vocab=VOCAB).items():
    const("pk_" + name, value, np.int64)
for name, value in dict(eps=1e-5, scale=-1 / STEP, zero=0, top=LEVELS - 1, hot=[0, 1]).items():
    const("pk_" + name, value, np.float32)

mean = dict(axes=[1]) if model.opset_import[0].version < 18 else {}
over = [] if mean else ["pk_one"]
node = helper.make_node
before = [
    node("ReduceMean", ["x", *over], ["pk_mean"], keepdims=1, **mean),
    node("Sub", ["x", "pk_mean"], ["pk_off"]),
    node("Mul", ["pk_off", "pk_off"], ["pk_sq"]),
    node("ReduceMean", ["pk_sq", *over], ["pk_var"], keepdims=1, **mean),
    node("Sqrt", ["pk_var"], ["pk_dev0"]),
    node("Add", ["pk_dev0", "pk_eps"], ["pk_dev"]),
    node("Div", ["pk_off", "pk_dev"], ["fbank"]),
]
after = [
    node("Mul", ["log_probs", "pk_scale"], ["pk_a"]),
    node("Clip", ["pk_a", "pk_zero", "pk_top"], ["pk_b"]),
    node("Round", ["pk_b"], ["pk_c"]),
    node("Cast", ["pk_c"], ["pk_d"], to=TensorProto.INT64),
    node("Reshape", ["pk_d", "pk_all"], ["pk_flat"]),
    node("Shape", ["pk_flat"], ["pk_len"]),
    node("Squeeze", ["pk_len", "pk_first"], ["pk_len0"]),
    # CTC drops a token that repeats the one before it. Every second one is written with
    # the other letter, so none does.
    node("Range", ["pk_n0", "pk_len0", "pk_n1"], ["pk_at"]),
    node("Mod", ["pk_at", "pk_two"], ["pk_odd"]),
    node("Mul", ["pk_odd", "pk_levels"], ["pk_shift"]),
    node("Add", ["pk_flat", "pk_shift"], ["pk_e"]),
    node("Add", ["pk_e", "pk_n1"], ["pk_token"]),
    node("OneHot", ["pk_token", "pk_vocab", "pk_hot"], ["pk_f"], axis=-1),
    node("Unsqueeze", ["pk_f", "pk_first"], ["scores"]),
    node("Identity", ["pk_len"], ["scores_len"]),
]
nodes = before + list(g.node) + after
del g.node[:]
g.node.extend(nodes)
lengths = next(i for i in g.input if i.name == "lengths")
del g.input[:]
g.input.extend([helper.make_tensor_value_info("x", TensorProto.FLOAT, ["N", "T", 80]), lengths])
del g.output[:]
g.output.extend([
    helper.make_tensor_value_info("scores", TensorProto.FLOAT, ["N", "F", VOCAB]),
    helper.make_tensor_value_info("scores_len", TensorProto.INT64, ["N"]),
])
del model.metadata_props[:]
for key, value in dict(model_type="zipformer2_ctc", version="1", model_author="k2-fsa",
                       comment="Tilawa v5 word checker, MIT, Yazin Sai; scores written as tokens").items():
    p = model.metadata_props.add()
    p.key, p.value = key, value
onnx.checker.check_model(model)
onnx.save(model, f"{out}/word_checker.onnx")
with open(f"{out}/word_checker.tokens.txt", "w") as f:
    f.write("<blk> 0\n")
    for k, letter in enumerate("ab"):
        for level in range(LEVELS):
            f.write(f"{letter}{level} {1 + k * LEVELS + level}\n")
for name in ("word_checker.onnx", "word_checker.tokens.txt"):
    b = open(f"{out}/{name}", "rb").read()
    print(name, len(b), hashlib.sha256(b).hexdigest())
