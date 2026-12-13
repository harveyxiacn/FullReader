"""An optional, original rain bed. No downloads or third-party recordings."""


class Rain:
    def __init__(self, rate):
        import numpy as np
        from scipy.signal import butter, sosfilt
        self.rate = rate
        rng = np.random.default_rng(8241)
        n = 27 * rate
        length = n + rate

        def band(low, high):
            sos = butter(2, [low, high], fs=rate, btype="bandpass", output="sos")
            y = sosfilt(sos, rng.standard_normal(length))
            return y / np.std(y)

        # Rain heard through a window. A softer rumble sits beneath the diffuse
        # hiss, with scattered, differently pitched drops landing on the sill.
        bed = 0.6 * band(90, 530) + 0.46 * band(650, 4300) + 0.15 * band(4200, 8600)
        t = np.arange(round(rate * 0.10)) / rate
        for _ in range(2200):
            j = rng.integers(0, length - len(t))
            freq = rng.uniform(680, 4100)
            ring = np.sin(2 * np.pi * freq * t * (1 + 0.35 * t))
            impact = rng.standard_normal(len(t)) * np.exp(-t * 240)
            drop = (ring * 0.22 + impact) * np.exp(-t / rng.uniform(0.004, 0.016))
            bed[j:j + len(t)] += rng.uniform(0.45, 2.0) ** 2 * drop
        for _ in range(107):
            j = rng.integers(0, length - len(t))
            freq = rng.uniform(320, 1070)
            impact = rng.standard_normal(len(t)) * np.exp(-t * 430)
            drop = (np.sin(2 * np.pi * freq * t) + impact) * np.exp(-t * 117)
            bed[j:j + len(t)] += rng.uniform(0.8, 3.6) * drop
        fade = np.linspace(0, np.pi / 2, rate)
        bed[:rate] = bed[:rate] * np.sin(fade) + bed[n:] * np.cos(fade)
        self.loop = (bed[:n] * (0.0049 / np.std(bed[:n]))).astype("float32")
        self.outro = None

    def add(self, samples, offset, number, count):
        import numpy as np
        p = offset + np.arange(len(samples))
        fade = np.minimum(p / (self.rate * 0.55), 1.0)
        if number >= count - 1:
            if self.outro is None:
                self.outro = offset
            fade *= np.maximum(0.17, 1.0 - (p - self.outro) / (self.rate * 8.0))
        if number == count:
            fade *= np.minimum((len(samples) - 1 - np.arange(len(samples))) / (self.rate * 1.0), 1.0)
        samples += self.loop[p % len(self.loop)] * fade
        np.clip(samples, -0.94, 0.94, out=samples)
