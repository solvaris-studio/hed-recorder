"""Who speaks when.

A small network hears ten seconds at a time and tells up to three voices apart. A second one turns each voice into 256 numbers, and voices
with close numbers are the same person. Runs on the processor, so it does not take room from the model that writes the text.
"""
import os
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

# ONNX Runtime can report how it is used to Microsoft. This has to be set before it is loaded.
os.environ["ORT_DISABLE_TELEMETRY"] = "1"

RATE = 16_000
WINDOW = 10 * RATE
FRAME = 270  # samples between two answers of the first network
CLASSES = [(), (0,), (1,), (2,), (0, 1), (0, 2), (1, 2)]  # what each of its seven answers means
APART = 0.7045  # groups of voices further apart than this are different people. The value pyannote found on real meetings with the same two networks.
MOST = 1500  # pieces of voice to compare. A longer recording is heard in bigger steps.


def fbank(pcm):
    """The 80 numbers per 10 ms that the second network was trained on, as Kaldi makes them."""
    import numpy as np
    size, step, n = 400, 160, 512
    frames = np.lib.stride_tricks.sliding_window_view(pcm * 32768.0, size)[::step]
    frames = frames - frames.mean(axis=1, keepdims=True)
    frames = np.concatenate([frames[:, :1] * 0.03, frames[:, 1:] - 0.97 * frames[:, :-1]], axis=1)
    power = np.abs(np.fft.rfft(frames * np.hamming(size), n)) ** 2
    out = np.log(np.maximum(power[:, : n // 2] @ mel(n).T, 1.1920929e-07)).astype(np.float32)
    return out - out.mean(axis=0)


_mel = None


def mel(n):
    global _mel
    if _mel is None:
        import numpy as np
        scale = lambda f: 1127.0 * np.log(1.0 + f / 700.0)
        at = np.linspace(scale(20.0), scale(RATE / 2), 82)
        bins = scale(np.arange(n // 2) * RATE / n)
        up = (bins - at[:-2, None]) / (at[1:-1] - at[:-2])[:, None]
        down = (at[2:, None] - bins) / (at[2:] - at[1:-1])[:, None]
        _mel = np.maximum(0.0, np.minimum(up, down))
    return _mel


def join(x):
    """Puts the closest two groups together until the closest are too far apart. Takes unit vectors, returns the group of each.

    The distance is between the averages of the groups, which are shorter than one when a voice changes a lot. So a restless voice may be further from itself.
    """
    import numpy as np
    n = len(x)
    mean, size, group = x.copy(), np.ones(n), np.arange(n)
    length = np.ones(n)
    far = 2 - 2 * (x @ x.T)
    np.fill_diagonal(far, np.inf)
    live = np.ones(n, bool)
    nearest, how = far.argmin(axis=1), far.min(axis=1)
    while live.sum() > 1:
        a = int(how.argmin())
        if how[a] >= APART**2:
            break
        b = int(nearest[a])
        mean[a] = (mean[a] * size[a] + mean[b] * size[b]) / (size[a] + size[b])
        size[a] += size[b]
        length[a] = mean[a] @ mean[a]
        group[group == b] = a
        live[b] = False
        d = np.where(live, length + length[a] - 2 * (mean @ mean[a]), np.inf)
        d[a] = np.inf
        far[a], far[:, a] = d, d
        far[b], far[:, b] = np.inf, np.inf
        how[b] = np.inf
        for i in np.flatnonzero(live & ((nearest == a) | (nearest == b))).tolist() + [a]:
            nearest[i], how[i] = far[i].argmin(), far[i].min()
        better = live & (d < how)
        nearest[better], how[better] = a, d[better]
    return group


def quiet():
    """ONNX Runtime with its reports turned off. On Windows the variable above is not enough."""
    import onnxruntime
    onnxruntime.disable_telemetry_events()
    return onnxruntime


class Speakers:
    def __init__(self, folder: Path):
        self.folder = folder
        self.hear = self.know = None

    def here(self):
        """The files of the two networks, or None when one is missing."""
        found = [next(self.folder.glob(p), None) for p in ("wespeaker*.onnx", "*segmentation*/model.onnx")]
        return found if all(found) else None

    def load(self):
        if self.hear is None:
            onnxruntime = quiet()
            o = onnxruntime.SessionOptions()
            o.intra_op_num_threads = 2
            make = lambda p: onnxruntime.InferenceSession(str(p), o, providers=["CPUExecutionProvider"])
            know, hear = self.here()
            self.know, self.hear = make(know), make(hear)

    def window(self, part):
        """Ten seconds: who of three is heard in each frame, and the voice of each with its length."""
        import numpy as np
        x = np.zeros(WINDOW, np.float32)
        x[: len(part)] = part
        best = self.hear.run(None, {"x": x[None, None]})[0][0].argmax(axis=1)
        on = np.zeros((len(best), 3), bool)
        for c, who in enumerate(CLASSES):
            for w in who:
                on[best == c, w] = True
        on[(len(part) // FRAME):] = False
        alone = on & (on.sum(axis=1) == 1)[:, None]
        voices = []
        for w in range(3):
            clean = alone[:, w] if alone[:, w].sum() * FRAME >= 0.5 * RATE else on[:, w]
            if clean.sum() * FRAME < 0.4 * RATE:
                continue
            mask = np.repeat(clean, FRAME)[:WINDOW]
            sound = x[: len(mask)][mask][: 6 * RATE]
            voices.append((w, self.know.run(None, {"feats": fbank(sound)[None]})[0][0], len(sound) / RATE))
        return on, voices

    def tell(self, pcm, alive=lambda: None):
        """Returns turns [from ms, to ms, person] in order, and the voice of each person. Persons are numbered by who speaks first."""
        import numpy as np
        self.load()
        length = len(pcm)
        if length < RATE:
            return [], []
        step = max(2.5, length / RATE / (MOST / 1.6))
        starts = list(range(0, max(1, length - WINDOW + int(step * RATE)), int(step * RATE)))
        with ThreadPoolExecutor(6) as pool:
            windows, found = [], []
            for on, voices in pool.map(lambda s: alive() or self.window(pcm[s: s + WINDOW]), starts):
                found += [(len(windows), w, v, t) for w, v, t in voices]
                windows.append(on)
        if not found:
            return [], []
        voices = np.stack([v / np.linalg.norm(v) for _, _, v, _ in found])
        sizes = np.array([t for *_, t in found], np.float32)
        group = join(voices)
        # A cough or a word that sounds like nobody is not another person at the table.
        count = {g: int((group == g).sum()) for g in np.unique(group)}
        real = [g for g, n in count.items() if n >= min(5, max(1, round(0.1 * len(found))))]
        middle = {g: (voices[group == g] * sizes[group == g, None]).sum(axis=0) for g in real}
        middle = {g: v / np.linalg.norm(v) for g, v in middle.items()}
        group = np.array([g if g in middle else max(real, key=lambda r: float(middle[r] @ voices[i])) for i, g in enumerate(group)])
        # Every moment was heard in several windows, and they vote.
        frames = length // FRAME + 1
        votes = np.zeros((frames, len(real)), np.float32)
        heard = np.zeros(frames, np.float32)
        for k, s in enumerate(starts):
            a = s // FRAME
            n = min(len(windows[k]), frames - a)
            heard[a: a + n] += 1
        for i, (k, w, _, _) in enumerate(found):
            a = starts[k] // FRAME
            n = min(len(windows[k]), frames - a)
            votes[a: a + n, real.index(group[i])] += windows[k][:n, w]
        votes /= np.maximum(heard, 1)[:, None]
        who = np.where(votes.max(axis=1) >= 0.5, votes.argmax(axis=1), -1)
        ms = FRAME * 1000 / RATE
        turns = []
        edges = np.flatnonzero(np.diff(who)) + 1
        for a, b in zip([0, *edges], [*edges, frames]):
            if who[a] < 0:
                continue
            if turns and turns[-1][2] == who[a] and a * ms - turns[-1][1] < 500:
                turns[-1][1] = int(b * ms)
            else:
                turns.append([int(a * ms), int(b * ms), int(who[a])])
        order = list(dict.fromkeys(t[2] for t in turns))
        return [[a, b, order.index(w)] for a, b, w in turns], [[round(float(v), 4) for v in middle[real[w]]] for w in order]
