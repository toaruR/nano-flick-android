package jp.tenari.flick;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * 16 KB ブロック圧縮された辞書 (words.mmap / NFW2) を pread (FileChannel.read) で参照する。
 * mmap を使わないため、検索を重ねてもプロセスの PSS が増えない。
 */
final class BlockDictionary implements Closeable {
    private static final int MAGIC = 0x4E465732; // "NFW2"
    private static final int CACHE_BLOCKS = 8;
    private static final int MAX_CACHED_BLOCK_BYTES = 32768;

    interface NormalRecordVisitor {
        void visit(int blockId, int byteOffset, String reading, boolean hasNonSelfText);
    }

    private final FileChannel channel;
    private final Closeable owner;
    private final long baseOffset;
    private final long length;
    private final long fingerprint;
    private final int[] blockOffsets;
    private final String[] firstKeys;
    private final Inflater inflater = new Inflater(true);
    private byte[] compressedBuf = new byte[8192];
    private byte[] scratchBuf;
    private boolean closed;

    private final LinkedHashMap<Integer, byte[]> cache = new LinkedHashMap<Integer, byte[]>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, byte[]> eldest) {
            return size() > CACHE_BLOCKS;
        }
    };

    static BlockDictionary open(Path path) throws IOException {
        FileChannel ch = FileChannel.open(path, StandardOpenOption.READ);
        try {
            return new BlockDictionary(ch, 0L, ch.size(), ch);
        } catch (IOException | RuntimeException e) {
            try { ch.close(); } catch (IOException ignored) {}
            throw e;
        }
    }

    static BlockDictionary open(FileChannel channel, long baseOffset, long length, Closeable owner) throws IOException {
        return new BlockDictionary(channel, baseOffset, length, owner);
    }

    private BlockDictionary(FileChannel channel, long baseOffset, long length, Closeable owner) throws IOException {
        this.channel = channel;
        this.baseOffset = baseOffset;
        this.length = length;
        this.owner = owner;

        ByteBuffer header = ByteBuffer.allocate(16);
        readFully(channel, baseOffset, header);
        header.flip();
        if (header.getInt() != MAGIC) throw new IOException("Unsupported dictionary format");
        int blockCount = header.getInt();
        int firstKeysLen = header.getInt();
        int maxRaw = header.getInt();
        if (blockCount < 0 || firstKeysLen < 0 || maxRaw < 0) throw new IOException("Corrupt dictionary header");

        int offsetsBytes = 4 * (blockCount + 1);
        ByteBuffer table = ByteBuffer.allocate(offsetsBytes + firstKeysLen);
        readFully(channel, baseOffset + 16L, table);
        table.flip();

        this.blockOffsets = new int[blockCount + 1];
        for (int i = 0; i <= blockCount; i++) this.blockOffsets[i] = table.getInt();

        byte[] keysBlob = new byte[firstKeysLen];
        table.get(keysBlob);
        this.firstKeys = new String[blockCount];
        int keyIndex = 0, start = 0;
        for (int i = 0; i <= keysBlob.length && keyIndex < blockCount; i++) {
            if (i == keysBlob.length || keysBlob[i] == 0) {
                this.firstKeys[keyIndex++] = new String(keysBlob, start, i - start, StandardCharsets.UTF_8);
                start = i + 1;
            }
        }
        if (keyIndex != blockCount) throw new IOException("Corrupt first-key table");

        this.scratchBuf = new byte[Math.max(16384, maxRaw)];
        long fp = length * 0x9E3779B97F4A7C15L;
        fp ^= ((long) blockCount << 32) | (firstKeysLen & 0xFFFFFFFFL);
        fp ^= (long) Arrays.hashCode(keysBlob) * 0x517CC1B727220A95L;
        this.fingerprint = fp;
    }

    long fingerprint() { return fingerprint; }
    int blockCount() { return firstKeys.length; }

    List<String> lookup(String key) {
        if (key == null || key.isEmpty() || firstKeys.length == 0) return Collections.emptyList();
        int idx = Arrays.binarySearch(firstKeys, key);
        int blockId = idx >= 0 ? idx : (-idx - 2);
        if (blockId < 0) return Collections.emptyList();
        byte[] block;
        try {
            block = loadBlock(blockId);
        } catch (IOException e) {
            return Collections.emptyList();
        }
        byte[] target = key.getBytes(StandardCharsets.UTF_8);
        int pos = 0, len = block.length;
        while (pos < len) {
            int nl = indexOf(block, (byte) '\n', pos, len);
            int tab = indexOf(block, (byte) '\t', pos, nl);
            if (tab > pos) {
                int keyLen = tab - pos;
                if (keyLen == target.length && regionEquals(block, pos, target)) {
                    String values = new String(block, tab + 1, nl - tab - 1, StandardCharsets.UTF_8);
                    return Arrays.asList(values.split("\t"));
                }
                if (compareUnsigned(block, pos, keyLen, target) > 0) break;
            }
            pos = nl + 1;
        }
        return Collections.emptyList();
    }

    /** (blockId, byteOffset) が指す 1 レコード [reading, value1, value2, ...] を O(1) で読む。 */
    String[] readRecordAt(int blockId, int byteOffset) throws IOException {
        if (blockId < 0 || blockId >= firstKeys.length || byteOffset < 0) return null;
        byte[] block = loadBlock(blockId);
        if (byteOffset >= block.length) return null;
        int nl = indexOf(block, (byte) '\n', byteOffset, block.length);
        if (nl <= byteOffset) return null;
        return new String(block, byteOffset, nl - byteOffset, StandardCharsets.UTF_8).split("\t");
    }

    /** 通常語（# 以外）の全レコードをキャッシュを汚さずに 1 回走査する。初回索引生成用。 */
    void forEachNormalRecord(NormalRecordVisitor visitor) throws IOException {
        byte[] raw = new byte[Math.max(16384, scratchBuf.length)];
        byte[] comp = new byte[8192];
        Inflater local = new Inflater(true);
        try {
            for (int blockId = 0; blockId < firstKeys.length; blockId++) {
                int start = blockOffsets[blockId], end = blockOffsets[blockId + 1];
                int compLen = end - start;
                if (compLen > comp.length) comp = new byte[compLen];
                readFully(channel, baseOffset + start, ByteBuffer.wrap(comp, 0, compLen));
                int rawLen = inflateBlock(local, comp, compLen, raw);
                if (rawLen < 0) {
                    raw = new byte[raw.length * 2];
                    rawLen = inflateBlock(local, comp, compLen, raw);
                    if (rawLen < 0) throw new IOException("Block exceeds buffer");
                }
                int pos = 0;
                while (pos < rawLen) {
                    int nl = indexOf(raw, (byte) '\n', pos, rawLen);
                    if (pos < nl && raw[pos] != '#') {
                        int tab = indexOf(raw, (byte) '\t', pos, nl);
                        if (tab > pos && tab + 1 < nl && pos <= 0x7FFF) {
                            String reading = new String(raw, pos, tab - pos, StandardCharsets.UTF_8);
                            boolean hasNonSelf = hasDifferentValue(raw, pos, tab, nl);
                            visitor.visit(blockId, pos, reading, hasNonSelf);
                        }
                    }
                    pos = nl + 1;
                }
            }
        } finally {
            local.end();
        }
    }

    private static boolean hasDifferentValue(byte[] raw, int keyStart, int tab, int nl) {
        int keyLen = tab - keyStart;
        int start = tab + 1;
        while (start < nl) {
            int next = indexOf(raw, (byte) '\t', start, nl);
            int valLen = next - start;
            if (valLen > 0) {
                if (valLen != keyLen) return true;
                boolean same = true;
                for (int i = 0; i < keyLen; i++) {
                    if (raw[keyStart + i] != raw[start + i]) { same = false; break; }
                }
                if (!same) return true;
            }
            start = next + 1;
        }
        return false;
    }

    private synchronized byte[] loadBlock(int blockId) throws IOException {
        if (closed) throw new IOException("Dictionary closed");
        byte[] hit = cache.get(blockId);
        if (hit != null) return hit;
        int start = blockOffsets[blockId], end = blockOffsets[blockId + 1];
        int compLen = end - start;
        if (compLen > compressedBuf.length) compressedBuf = new byte[compLen];
        readFully(channel, baseOffset + start, ByteBuffer.wrap(compressedBuf, 0, compLen));
        int rawLen = inflateBlock(inflater, compressedBuf, compLen, scratchBuf);
        while (rawLen < 0) {
            scratchBuf = new byte[scratchBuf.length * 2];
            rawLen = inflateBlock(inflater, compressedBuf, compLen, scratchBuf);
        }
        byte[] block = Arrays.copyOf(scratchBuf, rawLen);
        if (rawLen <= MAX_CACHED_BLOCK_BYTES) cache.put(blockId, block);
        return block;
    }

    private static int inflateBlock(Inflater inflater, byte[] input, int inputLen, byte[] out) throws IOException {
        inflater.reset();
        inflater.setInput(input, 0, inputLen);
        int total = 0;
        try {
            while (!inflater.finished()) {
                if (total == out.length) return -1;
                int n = inflater.inflate(out, total, out.length - total);
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break;
                }
                total += n;
            }
        } catch (DataFormatException e) {
            throw new IOException("Corrupt compressed dictionary block", e);
        }
        return total;
    }

    static void readFully(FileChannel channel, long position, ByteBuffer dst) throws IOException {
        long at = position;
        while (dst.hasRemaining()) {
            int n = channel.read(dst, at);
            if (n < 0) throw new EOFException("Unexpected EOF at " + at);
            at += n;
        }
    }

    private static int indexOf(byte[] data, byte needle, int from, int limit) {
        for (int i = from; i < limit; i++) if (data[i] == needle) return i;
        return limit;
    }

    private static boolean regionEquals(byte[] data, int offset, byte[] target) {
        for (int i = 0; i < target.length; i++) if (data[offset + i] != target[i]) return false;
        return true;
    }

    private static int compareUnsigned(byte[] data, int offset, int length, byte[] target) {
        int min = Math.min(length, target.length);
        for (int i = 0; i < min; i++) {
            int a = data[offset + i] & 0xFF, b = target[i] & 0xFF;
            if (a != b) return a - b;
        }
        return length - target.length;
    }

    @Override public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        cache.clear();
        inflater.end();
        owner.close();
    }
}
