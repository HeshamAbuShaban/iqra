# vendor/tinyasr-src — reference sources we read, not code we ship

The Rust sources of https://github.com/dkaraush/tinyasr at commit
`82df8aaa266baacd80f54f80459028dd24e55b31` (2027-01-01), Apache-2.0, copied here so that the format reader and the
feature extractor can be checked against their implementation without network
access — and so that a future session does not have to refetch them.

Only the files that matter for our questions are kept:

| file | why |
|---|---|
| `model.rs` | `Tensors::parse_cursor` is the definition of the `.tzf` format that `tools/inspect_tzf.py` ports; also the int4 layout (`Ints::code`: nibble − 8, low nibble first) |
| `fbank.rs` | Kaldi log-mel exactly as the model expects it: 25 ms povey window, 10 ms shift, 512-point FFT, 80 bins 20–7600 Hz, `snip_edges = false` |
| `session.rs` | the streaming/greedy pass and the pause compression |
| `file.rs` | the full-context second pass and end-of-turn detection |
| `text.rs` | how tokens become words, punctuation and timestamps |
| `onnx.rs` | a minimal ONNX reader, useful if we ever build an ONNX path |
| `lib.rs`, `compat.rs` | the public surface and the no-std shims |

They are **not** part of Wird's build and are not imported by anything. They are
here as a reference, under their own licence, with this note.
