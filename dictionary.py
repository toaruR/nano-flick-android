import gzip
import shutil
import struct
import unicodedata
import zlib
from pathlib import Path

ios = Path('../src-ios')
out = Path('build/dictionary')
words = {}
BLOCK_SIZE = 16384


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
    # Kept for tools/train-reading-model.py; Android builds its reading index on device.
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


def compress_block(raw):
    compressor = zlib.compressobj(9, zlib.DEFLATED, -15)
    return compressor.compress(raw) + compressor.flush()


def write_blocks(path):
    blocks = []
    first_keys = []
    buf = bytearray()
    max_raw = 0
    for key in sorted(words, key=lambda item: item.encode('utf-16-be')):
        record = ('\t'.join([key, *words[key]]) + '\n').encode()
        if buf and len(buf) + len(record) > BLOCK_SIZE:
            max_raw = max(max_raw, len(buf))
            blocks.append(compress_block(bytes(buf)))
            buf.clear()
        if not buf:
            first_keys.append(key.encode())
        buf.extend(record)
    if buf:
        max_raw = max(max_raw, len(buf))
        blocks.append(compress_block(bytes(buf)))

    first_keys_blob = b'\x00'.join(first_keys)
    header_size = 16 + 4 * (len(blocks) + 1) + len(first_keys_blob)
    offsets = []
    cursor = header_size
    for block in blocks:
        offsets.append(cursor)
        cursor += len(block)
    offsets.append(cursor)

    with path.open('wb') as f:
        f.write(b'NFW2')
        f.write(struct.pack('>III', len(blocks), len(first_keys_blob), max_raw))
        for offset in offsets:
            f.write(struct.pack('>I', offset))
        f.write(first_keys_blob)
        for block in blocks:
            f.write(block)


def build():
    out.mkdir(parents=True, exist_ok=True)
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

    # 16 KB raw-deflate blocks with an uncompressed first-key index for pread lookup.
    (out / 'words.dict').unlink(missing_ok=True)
    write_blocks(out / 'words.mmap')
    for name in ['dictionaries', 'unicode', 'emojibase', 'mozc', 'apache-2.0', 'ggml', 'rust-crates', 'sudachidict', 'mozc-dictionary', 'mozc-single-kanji']:
        shutil.copy(ios / 'App/Licenses' / (name + '.txt'), out)
    for name in ['cc-by-sa-4.0.txt', 'edrdg-licence.html', 'edrdg-jmdict.html']:
        shutil.copy(ios / 'App/Licenses' / name, out)
    shutil.copy(ios / 'LICENSE', out)


if __name__ == "__main__":
    build()
