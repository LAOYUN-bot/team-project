# -*- coding: utf-8 -*-
"""生成 32 秒、44.1kHz 立体声的柔和和弦垫底音，供 ffmpeg 循环铺设。

纯标准库（math/wave/array），无第三方依赖。
"""
import math
import os
import wave
from array import array

SR = 44100
BAR = 8.0  # 每小节 8 秒
CHORDS = [
    ('C', [261.63, 329.63, 392.00, 493.88]),
    ('Am', [220.00, 261.63, 329.63, 392.00]),
    ('F', [174.61, 220.00, 261.63, 329.63]),
    ('G', [196.00, 246.94, 293.66, 392.00]),
]


def envelope(t, dur):
    attack, release = 1.4, 1.8
    if t < attack:
        return t / attack
    if t > dur - release:
        return max(0.0, (dur - t) / release)
    return 1.0


def main():
    total = BAR * len(CHORDS)
    n = int(total * SR)
    left = array('h', [0]) * n
    right = array('h', [0]) * n
    for ci, (_, freqs) in enumerate(CHORDS):
        start = int(ci * BAR * SR)
        end = min(n, int((ci + 1) * BAR * SR))
        for i in range(start, end):
            t = (i - start) / SR
            env = envelope(t, BAR)
            trem = 0.92 + 0.08 * math.sin(2 * math.pi * 0.13 * t)
            s = 0.0
            for k, f in enumerate(freqs):
                amp = 0.055 / (k + 1.4)
                s += amp * math.sin(2 * math.pi * f * t)
                s += amp * 0.25 * math.sin(2 * math.pi * f * 2.0 * t + 0.5)
            s *= env * trem
            s += 0.006 * math.sin(2 * math.pi * 55.0 * t) * env
            # 轻微左右失谐，制造宽度
            lv = s + 0.004 * math.sin(2 * math.pi * (freqs[0] * 1.002) * t) * env
            rv = s + 0.004 * math.sin(2 * math.pi * (freqs[1] * 0.998) * t) * env
            left[i] = max(-32767, min(32767, int(lv * 32767)))
            right[i] = max(-32767, min(32767, int(rv * 32767)))
    out = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                       'docs', 'assets', 'video', 'render', 'bgm_loop.wav')
    with wave.open(out, 'wb') as w:
        w.setnchannels(2)
        w.setsampwidth(2)
        w.setframerate(SR)
        frames = array('h', [0]) * (n * 2)
        frames[0::2] = left
        frames[1::2] = right
        w.writeframes(frames.tobytes())
    print('wrote', out, total, 'seconds')


if __name__ == '__main__':
    main()
