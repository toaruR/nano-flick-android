import gzip
import shutil
import struct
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
