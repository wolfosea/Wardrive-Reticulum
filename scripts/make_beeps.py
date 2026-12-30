#!/usr/bin/env python3
"""Generates the app's two built-in beeps into app/src/main/res/raw.

Outgoing probe: 660 Hz, incoming reply: 990 Hz (a fifth higher), probe nobody answered: 330 Hz (an octave
below the outgoing one) and longer, 120 ms, so it stands out. The others are 45 ms. All fade in and out smoothly so
they do not click, and stay short enough not to be annoying on a long drive.
Pure standard library; re-run it after changing the numbers below.
"""
import math
import struct
import wave
from pathlib import Path

RATE = 22050
OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/raw"
BEEPS = {"beep_out": (660.0, 0.045), "beep_in": (990.0, 0.045), "beep_lost": (330.0, 0.120)}
AMPLITUDE = 0.6


def tone(freq: float, seconds: float) -> bytes:
    n = int(RATE * seconds)
    frames = bytearray()
    for i in range(n):
        envelope = math.sin(math.pi * i / (n - 1)) ** 2          # raised-cosine: 0 -> 1 -> 0
        sample = AMPLITUDE * envelope * math.sin(2 * math.pi * freq * i / RATE)
        frames += struct.pack("<h", int(sample * 32767))
    return bytes(frames)


OUT.mkdir(parents=True, exist_ok=True)
for name, (freq, seconds) in BEEPS.items():
    with wave.open(str(OUT / f"{name}.wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(tone(freq, seconds))
    print(f"{name}.wav  {freq:.0f} Hz  {seconds * 1000:.0f} ms")
