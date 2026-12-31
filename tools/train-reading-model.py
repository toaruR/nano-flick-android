"""Train a quantized kana trigram model and create disjoint evaluation data."""
from pathlib import Path
import hashlib
import importlib.util
import random
import shutil
import struct

import numpy as np


spec = importlib.util.spec_from_file_location("dictionary", Path("dictionary.py"))
dictionary = importlib.util.module_from_spec(spec)
spec.loader.exec_module(dictionary)

OUT = Path("build/reading-bench")
ALPHABET = "".join(chr(i) for i in range(ord("ぁ"), ord("ゔ") + 1)) + "ー"
IDS = {c: i + 1 for i, c in enumerate(ALPHABET)}
V = len(IDS) + 1
SMOKE = {"つくって", "がっこう", "ちゅっぱちゃっぷす"}
SMOKE_BASE = {dictionary.base_reading(word) for word in SMOKE}


def group(reading):
    base = dictionary.base_reading(reading)
    if base in SMOKE_BASE:
        return None
    return int.from_bytes(hashlib.sha256(base.encode()).digest()[:4], "big") % 10


def corpus():
    words = {}
    for reading, text, cost in dictionary.mozc_entries():
        if not 2 <= len(reading) <= 18 or any(c not in IDS for c in reading):
            continue
        if reading not in words or (cost, text) < words[reading]:
            words[reading] = (cost, text)
    for reading, (cost, text) in list(words.items()):
        if reading.endswith("っ") and text.endswith("っ"):
            for suffix in "てた":
                words.setdefault(reading + suffix, (cost, text + suffix))
    return words


def train(words):
    trigram = np.zeros((V, V, V), dtype=np.float64)
    for reading, (cost, _) in words.items():
        split = group(reading)
        if split is None or split >= 8:
            continue
        weight = 1 + (6500 - max(0, cost)) / 1300
        first = second = 0
        for third in [*(IDS[c] for c in reading), 0]:
            trigram[first, second, third] += weight
            first, second = second, third
    bigram = trigram.sum(axis=0)
    unigram = bigram.sum(axis=0) + 1
    unigram /= unigram.sum()
    bigram = (bigram + 20 * unigram) / (bigram.sum(axis=-1, keepdims=True) + 20)
    probabilities = (trigram + 12 * bigram) / (trigram.sum(axis=-1, keepdims=True) + 12)
    return np.rint(256 * np.log(probabilities)).astype(">i2")


def evaluation(words, split, count, seed):
    rng = random.Random(seed)
    trained_texts = {text for reading, (_, text) in words.items()
                     if group(reading) in range(8)}
    candidates = []
    for reading, (cost, text) in sorted(words.items()):
        if (not 3 <= len(reading) <= 12 or cost > 5200 or group(reading) != split
                or text == reading or text in trained_texts):
            continue
        positions = [i for i, c in enumerate(reading) if c != dictionary.base_reading(c)]
        if positions and not reading.endswith("っ"):
            candidates.append((reading, text, positions))
    rng.shuffle(candidates)
    used = set()
    rows = []
    for reading, text, positions in candidates:
        base = dictionary.base_reading(reading)
        if base in used:
            continue
        used.add(base)
        omissions = rng.sample(positions, 1 if len(positions) == 1 or rng.random() < .5 else len(positions))
        typed = "".join(dictionary.base_reading(c) if i in omissions else c for i, c in enumerate(reading))
        if typed in words and words[typed][0] <= 5200:
            continue
        rows.append(("typo", typed, reading, text))
        if len(rows) == count:
            break
    clean = [(r, t) for r, (cost, t) in sorted(words.items())
             if 3 <= len(r) <= 12 and cost <= 5200 and group(r) == split and not r.endswith("っ")]
    rows.extend(("clean", r, r, t) for r, t in rng.sample(clean, count))
    return rows


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    words = corpus()
    table = train(words)
    with (OUT / "kana-trigram.bin").open("wb") as file:
        file.write(struct.pack(">H", V))
        file.write(ALPHABET.encode("utf-16be"))
        file.write(table.tobytes())
    for name, split, count in (("validation", 8, 300), ("test", 9, 240)):
        rows = evaluation(words, split, count, 90210 + split)
        (OUT / f"{name}.tsv").write_text(
            "".join("\t".join(row) + "\n" for row in rows), encoding="utf-8")
    common = OUT / "common"
    model = OUT / "model"
    common.mkdir(exist_ok=True)
    model.mkdir(exist_ok=True)
    shutil.copy(OUT / "test.tsv", common / "reading-bench-test.tsv")
    shutil.copy(OUT / "kana-trigram.bin", model)
    for path in dictionary.out.glob("*"):
        if path.is_file() and path.name != "words.mmap":
            shutil.copy(path, model)
    without_corrections(dictionary.out / "words.mmap", model / "words.mmap")
    print(f"Readings: {len(words):,}, model bytes: {(OUT / 'kana-trigram.bin').stat().st_size:,}")


def without_corrections(source, destination):
    shutil.copy(source, destination)


if __name__ == "__main__":
    main()
