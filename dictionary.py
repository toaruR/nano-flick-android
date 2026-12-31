import gzip
import shutil
import struct
import unicodedata
from pathlib import Path

ios = Path('../src-ios')
out = Path('build/dictionary')
out.mkdir(parents=True, exist_ok=True)
words = {}


def rows(name):
    with gzip.open(ios / 'Dictionaries' / (name + '.tsv.gz'), 'rt', encoding='utf8') as f:
        for line in f:
            yield line.rstrip('\n').split('\t')


def add(key, value):
    words.setdefault(key, {})[value] = None


SMALL_KANA = str.maketrans('ぁぃぅぇぉっゃゅょ', 'あいうえおつやゆよ')


def base_reading(reading):
    return unicodedata.normalize('NFD', reading).replace('\u3099', '').replace(
        '\u309a', '').translate(SMALL_KANA)


def mozc_entries():
    # The model's lexicon stores the Mozc entries first for each reading.
    data = (out.parent / 'model/lexicon.dict').read_bytes()
    if data[:8] != b'MTSMDICT':
        raise ValueError('Unknown model lexicon format')
    readings, surfaces, entries, size = struct.unpack_from('<4I', data, 20)
    at = 64
    tables = []
    for count in (readings + 1, readings + 1, readings):
        tables.append(struct.unpack_from(f'<{count}I', data, at))
        at += 4 * count
    pairs, at = at, at + 8 * entries
    offsets = struct.unpack_from(f'<{surfaces + 1}I', data, at)
    blob = at + 4 * (surfaces + 1)
    names = blob + (size + 3) // 4 * 4
    reading_offsets, firsts, lasts = tables
    for i, (first, last) in enumerate(zip(firsts, lasts)):
        if first == last:
            continue
        reading = data[blob + reading_offsets[i]:blob + reading_offsets[i + 1]].decode()
        for surface, cost in struct.iter_unpack('<Ii', data[pairs + 8 * first:pairs + 8 * last]):
            if cost <= 6500:
                yield reading, data[names + offsets[surface]:names + offsets[surface + 1]].decode(), cost


def add_reading_index():
    groups = {}

    def collect(reading, text, cost):
        if len(reading) < 2 or not all('ぁ' <= c <= 'ゔ' or c == 'ー' for c in reading):
            return
        base = base_reading(reading)
        if base != reading and text != reading and not any(c in text for c in '\t\r\n\x1f'):
            groups.setdefault(base, []).append((cost, reading, text))

    for reading, values in words.items():
        for text in values:
            collect(reading, text, 6501)
    for reading, text, cost in mozc_entries():
        collect(reading, text, cost)
    for base, entries in groups.items():
        for _, reading, text in sorted(entries):
            add('#base.' + base, '\x1f'.join((reading, text)))


for pair in 'きょう今日 あした明日 きのう昨日 いま今 かいしゃ会社 かんじ漢字 へんかん変換 とうきょう東京 にほんご日本語 てんき天気 いい良い こんにちはこんにちは ありがとうありがとう はし橋 ひと人 みず水 ねこ猫 いぬ犬 ですです ますます'.split():
    index = next((i for i, c in enumerate(pair) if c > 'ゖ'), len(pair)//2)
    add(pair[:index], pair[index:])
for name in ['words/jmdict', 'words/extra', 'words/it', 'words/laws', 'lookup/emoji', 'lookup/kaomoji']:
    for key, value, *_ in rows(name):
        for item in value.split(';'):
            if item:
                add(key, item)
for _, key, values in rows('lookup/translations'):
    if key in words:
        for item in values.split(';'):
            if item:
                add(key, item)
for group, _, emoji in rows('lookup/emoji-groups'):
    add('#emoji', emoji)
    add('#emoji.' + group, emoji)
for reading, faces in rows('lookup/kaomoji'):
    for face in faces.split(';'):
        add('#faces', face)
        if face:
            add('#face.' + reading, face)
for typed, reading, text, flag in rows('lookup/corrections'):
    add('#reading.' + typed, '\x1f'.join((reading, text, flag)))
add_reading_index()

# Big-endian offsets followed by UTF-8 records sorted by reading.
(out / 'words.dict').unlink(missing_ok=True)
with (out / 'words.mmap').open('wb') as f:
    offsets = []
    f.seek(4 * (len(words) + 2))
    for key in sorted(words):
        offsets.append(f.tell())
        f.write('\t'.join([key, *words[key]]).encode())
    offsets.append(f.tell())
    f.seek(0)
    for number in [len(words), *offsets]:
        f.write(struct.pack('>I', number))
for name in ['dictionaries', 'unicode', 'emojibase', 'mozc', 'apache-2.0', 'ggml', 'rust-crates', 'sudachidict', 'mozc-dictionary', 'mozc-single-kanji']:
    shutil.copy(ios / 'App/Licenses' / (name + '.txt'), out)
shutil.copy(ios / 'LICENSE', out)
