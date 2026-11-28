import sys, os, subprocess, numpy as np, wave
out = sys.argv[1]
os.makedirs(out, exist_ok=True)
SR = 44100
rng = np.random.default_rng(7)

def env(n, attack, decay):
    t = np.arange(n) / SR
    a = np.clip(t / attack, 0, 1)
    return a * np.exp(-t / decay)

def lowpass(x, alpha):
    y = np.zeros_like(x)
    acc = 0.0
    for i in range(len(x)):
        acc += alpha * (x[i] - acc)
        y[i] = acc
    return y

def thump(freq, dur, decay):
    n = int(SR * dur); t = np.arange(n) / SR
    sweep = freq * (1 + 1.5 * np.exp(-t * 30))
    return np.sin(2 * np.pi * np.cumsum(sweep) / SR) * env(n, 0.002, decay)

def noise(dur, alpha, decay, attack=0.001):
    n = int(SR * dur)
    return lowpass(rng.standard_normal(n), alpha) * env(n, attack, decay)

def crackle(dur, count, decay):
    n = int(SR * dur); x = np.zeros(n)
    for _ in range(count):
        p = int(rng.random() * n * 0.6)
        l = int(SR * (0.002 + rng.random() * 0.006))
        x[p:p + l] += rng.standard_normal(min(l, n - p)) * (0.5 + rng.random())
    return lowpass(x, 0.6) * env(n, 0.0005, decay)

def squelch(dur):
    n = int(SR * dur); t = np.arange(n) / SR
    wob = np.sin(2 * np.pi * (180 + 120 * np.sin(2 * np.pi * 9 * t)) * t)
    return (lowpass(rng.standard_normal(n), 0.12) * 0.8 + wob * 0.25) * env(n, 0.004, dur / 3)

def mix(*parts):
    n = max(len(p) for p in parts)
    y = np.zeros(n)
    for p in parts:
        y[:len(p)] += p
    return y

def save(name, variants):
    for i, sig in enumerate(variants):
        sig = sig / (np.max(np.abs(sig)) + 1e-9) * 0.85
        wav = os.path.join(out, f'{name}_{i}.wav')
        with wave.open(wav, 'wb') as w:
            w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
            w.writeframes((sig * 32767).astype('<i2').tobytes())
        subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', wav, '-c:a', 'libvorbis', '-q:a', '4', os.path.join(out, f'{name}_{i}.ogg')], check=True)
        os.remove(wav)

save('flesh_hit', [mix(thump(70 + 15 * i, 0.25, 0.06), noise(0.2, 0.15, 0.04) * 0.6) for i in range(3)])
save('heavy_hit', [mix(thump(45 + 8 * i, 0.5, 0.14) * 1.2, noise(0.4, 0.08, 0.09), crackle(0.3, 3, 0.08) * 0.3) for i in range(2)])
save('sever', [mix(noise(0.35, 0.5, 0.05, 0.0005) * 0.7, squelch(0.45), crackle(0.3, 6 + i, 0.06) * 0.7, thump(90, 0.3, 0.05) * 0.4) for i in range(3)])
save('bone_break', [mix(crackle(0.25, 10 + 3 * i, 0.05), thump(120, 0.2, 0.03) * 0.3) for i in range(3)])
save('splatter', [mix(squelch(0.5 + 0.1 * i), noise(0.5, 0.2, 0.12) * 0.4) for i in range(2)])
save('part_land', [mix(thump(60 + 10 * i, 0.25, 0.05), squelch(0.2) * 0.4) for i in range(3)])
# 0.4.0: decapitation (heavy wet chop, crack of the spine, spurt), projectile through flesh, projectile lodging, dry bone knock
save('decapitation', [mix(thump(55 + 6 * i, 0.5, 0.12), crackle(0.35, 9 + i, 0.07) * 0.8, squelch(0.7) * 0.9, noise(0.7, 0.18, 0.2) * 0.4) for i in range(2)])
save('arrow_pierce', [mix(noise(0.3, 0.6, 0.04, 0.0005) * 0.6, squelch(0.25) * 0.6, thump(140 + 20 * i, 0.15, 0.02) * 0.4) for i in range(3)])
save('arrow_stuck', [mix(thump(180 + 25 * i, 0.18, 0.025), noise(0.12, 0.4, 0.015) * 0.5) for i in range(3)])
save('bone_hit', [mix(crackle(0.12, 4 + i, 0.03), thump(260 + 40 * i, 0.12, 0.015) * 0.6) for i in range(3)])
print('sounds ok')
