#!/usr/bin/env python3
"""The real recogniser, speech detector and audio files for the simulator.

`fakes/Sherpa.kt` starts this and talks to it over a pipe, so the app's engine runs
here with the model it has on the phone, through the same calls. Needs `sherpa-onnx`,
`numpy`, `soundfile`, and ffmpeg (or `imageio-ffmpeg`) for anything but wav.

One letter per call, integers and floats big-endian, as Java writes them.
"""
import shutil
import struct
import subprocess
import sys

import numpy as np
import sherpa_onnx

inp, out = sys.stdin.buffer, sys.stdout.buffer
RATE = 16000


def integer():
    return struct.unpack(">i", inp.read(4))[0]


def text():
    return inp.read(integer()).decode()


def samples():
    return np.frombuffer(inp.read(4 * integer()), ">f4").astype(np.float32)


def reply(fmt, *values):
    out.write(struct.pack(">" + fmt, *values))


def audio(path):
    if path.endswith(".wav"):
        import soundfile
        data, rate = soundfile.read(path, dtype="float32", always_2d=True)
        if rate == RATE:
            return data.mean(axis=1)
    tool = shutil.which("ffmpeg")
    if not tool:
        import imageio_ffmpeg
        tool = imageio_ffmpeg.get_ffmpeg_exe()
    raw = subprocess.run([tool, "-v", "error", "-i", path, "-ac", "1", "-ar", str(RATE), "-f", "f32le", "-"],
                         check=True, stdout=subprocess.PIPE).stdout
    return np.frombuffer(raw, "<f4")


ear = detector = checker = None
streams = {}
while op := inp.read(1):
    if op == b"M":
        model, tokens = text(), text()
        ear = sherpa_onnx.OnlineRecognizer.from_zipformer2_ctc(
            tokens=tokens, model=model, num_threads=1, decoding_method="greedy_search")
        reply("b", 1)
    elif op == b"S":
        streams[len(streams)] = ear.create_stream()
        reply("i", len(streams) - 1)
    elif op == b"A":
        s = integer()
        streams[s].accept_waveform(RATE, samples())
        continue
    elif op == b"R":
        reply("b", ear.is_ready(streams[integer()]))
    elif op == b"D":
        ear.decode_stream(streams[integer()])
        continue
    elif op == b"G":
        s = streams[integer()]
        tokens, times = ear.tokens(s), ear.timestamps(s)
        reply("i", len(tokens))
        for t in tokens:
            b = t.encode()
            reply("i", len(b))
            out.write(b)
        out.write(np.array(times, ">f4").tobytes())
    elif op == b"Z":
        ear.reset(streams[integer()])
        continue
    elif op == b"X":
        streams[integer()] = None
        continue
    elif op == b"V":
        path, threshold, silence, speech = text(), *struct.unpack(">3f", inp.read(12))
        c = sherpa_onnx.VadModelConfig()
        c.silero_vad.model, c.silero_vad.threshold = path, threshold
        c.silero_vad.min_silence_duration, c.silero_vad.min_speech_duration = silence, speech
        c.sample_rate = RATE
        detector = sherpa_onnx.VoiceActivityDetector(c, buffer_size_in_seconds=60)
        reply("b", 1)
    elif op == b"v":
        detector.accept_waveform(samples())
        while not detector.empty():
            detector.pop()
        reply("b", detector.is_speech_detected())
    elif op == b"C":
        model, tokens = text(), text()
        checker = sherpa_onnx.OfflineRecognizer.from_zipformer_ctc(model=model, tokens=tokens, num_threads=1)
        reply("b", 1)
    elif op == b"c":
        s = checker.create_stream()
        s.accept_waveform(RATE, samples())
        checker.decode_stream(s)
        said = " ".join(s.result.tokens).encode()
        reply("i", len(said))
        out.write(said)
    elif op == b"F":
        a = audio(text())
        reply("i", len(a))
        out.write(a.astype(">f4").tobytes())
    out.flush()
