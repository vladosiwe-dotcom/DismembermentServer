"""Synthesised guard sounds (0.6.0): metal clang of a block, bright ring of a parry, crunch of a broken guard.

usage: python3 tools/gen_guard_sounds.py src/main/resources/assets/realisticdismemberment/sounds
"""
import os
import subprocess
import sys
import wave

import numpy as np

out = sys.argv[1]
SR = 44100
rng = np.random.default_rng(606)


def t(dur):
    return np.arange(int(SR * dur)) / SR


def clang(base, dur, decay, partials=(1.0, 2.76, 5.4, 8.93), bright=1.0):
    x = t(dur)
    sig = np.zeros_like(x)
    for k, ratio in enumerate(partials):
        amp = bright ** k / (k + 1)
        sig += amp * np.sin(2 * np.pi * base * ratio * x * (1 + 0.002 * rng.standard_normal())) * np.exp(-x / (decay / (1 + 0.6 * k)))
    click = rng.standard_normal(len(x)) * np.exp(-x / 0.004)
    return sig + 0.6 * click


def noise(dur, decay):
    x = t(dur)
    return rng.standard_normal(len(x)) * np.exp(-x / decay)


def save(name, variants):
    for i, sig in enumerate(variants):
        sig = sig / (np.max(np.abs(sig)) + 1e-9) * 0.85
        wav = os.path.join(out, f'{name}_{i}.wav')
        with wave.open(wav, 'wb') as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(SR)
            w.writeframes((sig * 32767).astype('<i2').tobytes())
        subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', wav, '-c:a', 'libvorbis', '-q:a', '4',
                        os.path.join(out, f'{name}_{i}.ogg')], check=True)
        os.remove(wav)


save('block', [clang(420 + 60 * i, 0.45, 0.09) + 0.3 * noise(0.45, 0.03) for i in range(3)])
save('parry', [clang(780 + 90 * i, 0.9, 0.35, bright=1.3) + 0.2 * noise(0.9, 0.02) for i in range(2)])
save('guard_break', [clang(260 + 30 * i, 0.6, 0.12, partials=(1.0, 1.9, 3.7)) + 0.8 * noise(0.6, 0.08) for i in range(2)])
print('ok')
