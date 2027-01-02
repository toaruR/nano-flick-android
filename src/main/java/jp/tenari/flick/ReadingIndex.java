package jp.tenari.flick;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.util.*;

/**
 * 読みの付け忘れ補正用コンパクト参照索引 (reading-base-v1.idx)。
 * - 文字列を持たず (u32 hash(base), u32 target_ref) の 8 B 配列と starts ハッシュ集合だけを保持する。
 * - 初回起動時に展開済みの lexicon.dict と BlockDictionary から生成し、APK 容量増分を 0 にする。
 * - 検索時は 4 KB ページの先頭キー表 (数 KB) から対象 1 ページだけを pread で読むため PSS が増えない。
 */
final class ReadingIndex implements Closeable {
    static final String FILE_NAME = "reading-base-v1.idx";
    private static final int MAGIC = 0x4E465231; // "NFR1"
    private static final int HEADER_SIZE = 48;
    private static final int PAGE_ENTRIES = 512; // 512 * 8 B = 4096 B
    private static final int MAX_BASE_COST = 6500;
    private static final int MAX_CORRECTION_COST = 5200;
    private static final int MAX_USUAL_COST = 5000;

    private final BlockDictionary words;
    private final FileChannel indexChannel;
    private final FileChannel lexiconChannel;
    private final int baseCount;
    private final int startsCount;
    private final int baseTableOffset;
    private final int startsTableOffset;
    private final long[] basePageFirstKey;
    private final long[] startsPageFirstKey;

    // lexicon.dict (MTSMDICT) section offsets
    private final int lexReadings;
    private final long rOffsPos, firstsPos, lastsPos, pairsPos, sOffsPos, blobPos, namesPos;

    private final ByteBuffer pageBuf = ByteBuffer.allocate(PAGE_ENTRIES * 8);
    private final ByteBuffer smallLe = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN);
    private byte[] strBuf = new byte[256];
    private boolean closed;

    static ReadingIndex openIfValid(BlockDictionary words, File lexiconFile, File indexFile) {
        if (words == null || !lexiconFile.isFile() || !indexFile.isFile()) return null;
        try {
            return new ReadingIndex(words, lexiconFile, indexFile);
        } catch (IOException e) {
            return null;
        }
    }

    static ReadingIndex openOrBuild(BlockDictionary words, File lexiconFile, File indexFile) throws IOException {
        ReadingIndex existing = openIfValid(words, lexiconFile, indexFile);
        if (existing != null) return existing;
        build(words, lexiconFile, indexFile);
        return new ReadingIndex(words, lexiconFile, indexFile);
    }

    private ReadingIndex(BlockDictionary words, File lexiconFile, File indexFile) throws IOException {
        this.words = words;
        FileChannel idx = FileChannel.open(indexFile.toPath(), StandardOpenOption.READ);
        FileChannel lex = null;
        try {
            ByteBuffer hdr = ByteBuffer.allocate(HEADER_SIZE);
            BlockDictionary.readFully(idx, 0L, hdr);
            hdr.flip();
            if (hdr.getInt() != MAGIC) throw new IOException("Invalid reading index magic");
            long fp = hdr.getLong();
            long lexSize = hdr.getLong();
            if (fp != words.fingerprint() || lexSize != lexiconFile.length()) {
                throw new IOException("Stale reading index");
            }
            this.baseCount = hdr.getInt();
            this.startsCount = hdr.getInt();
            this.baseTableOffset = hdr.getInt();
            this.startsTableOffset = hdr.getInt();
            long expectedSize = (long) startsTableOffset + (long) startsCount * 8L;
            if (baseCount < 0 || startsCount < 0 || idx.size() < expectedSize) {
                throw new IOException("Truncated reading index");
            }

            lex = FileChannel.open(lexiconFile.toPath(), StandardOpenOption.READ);
            LexHeader lh = readLexiconHeader(lex);
            this.lexReadings = lh.readings;
            this.rOffsPos = lh.rOffsPos;
            this.firstsPos = lh.firstsPos;
            this.lastsPos = lh.lastsPos;
            this.pairsPos = lh.pairsPos;
            this.sOffsPos = lh.sOffsPos;
            this.blobPos = lh.blobPos;
            this.namesPos = lh.namesPos;

            this.basePageFirstKey = readPageDirectory(idx, baseTableOffset, baseCount);
            this.startsPageFirstKey = readPageDirectory(idx, startsTableOffset, startsCount);
            this.indexChannel = idx;
            this.lexiconChannel = lex;
        } catch (IOException | RuntimeException e) {
            try { idx.close(); } catch (IOException ignored) {}
            if (lex != null) try { lex.close(); } catch (IOException ignored) {}
            throw e;
        }
    }

    private static long[] readPageDirectory(FileChannel ch, int tableOffset, int count) throws IOException {
        int pages = (count + PAGE_ENTRIES - 1) / PAGE_ENTRIES;
        long[] dir = new long[pages];
        ByteBuffer one = ByteBuffer.allocate(8);
        for (int p = 0; p < pages; p++) {
            one.clear();
            BlockDictionary.readFully(ch, (long) tableOffset + (long) p * PAGE_ENTRIES * 8L, one);
            one.flip();
            dir[p] = one.getLong();
        }
        return dir;
    }

    private static final class LexHeader {
        final int readings, surfaces, entries, readingBlobSize;
        final long rOffsPos, firstsPos, lastsPos, pairsPos, sOffsPos, blobPos, namesPos;

        LexHeader(int readings, int surfaces, int entries, int readingBlobSize) {
            this.readings = readings;
            this.surfaces = surfaces;
            this.entries = entries;
            this.readingBlobSize = readingBlobSize;
            long at = 64L;
            this.rOffsPos = at; at += 4L * (readings + 1L);
            this.firstsPos = at; at += 4L * (readings + 1L);
            this.lastsPos = at; at += 4L * readings;
            this.pairsPos = at; at += 8L * entries;
            this.sOffsPos = at; at += 4L * (surfaces + 1L);
            this.blobPos = at;
            this.namesPos = at + (((long) readingBlobSize + 3L) & ~3L);
        }
    }

    private static LexHeader readLexiconHeader(FileChannel lex) throws IOException {
        ByteBuffer hdr = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        BlockDictionary.readFully(lex, 0L, hdr);
        hdr.flip();
        byte[] magic = new byte[8];
        hdr.get(magic);
        if (!"MTSMDICT".equals(new String(magic, StandardCharsets.US_ASCII))) {
            throw new IOException("Unknown model lexicon format");
        }
        int readings = hdr.getInt(20);
        int surfaces = hdr.getInt(24);
        int entries = hdr.getInt(28);
        int blobSize = hdr.getInt(32);
        return new LexHeader(readings, surfaces, entries, blobSize);
    }

    static void build(BlockDictionary words, File lexiconFile, File indexFile) throws IOException {
        File parent = indexFile.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Cannot create index directory");
        }
        LexHeader lh;
        try (FileChannel lex = FileChannel.open(lexiconFile.toPath(), StandardOpenOption.READ)) {
            lh = readLexiconHeader(lex);
        }

        LongList baseEntries = new LongList(262144);
        LongHashSet starts = new LongHashSet(131072);

        // Stream lexicon.dict sequentially with small 64 KB buffers (low peak RAM).
        try (BufferedInputStream rOffsIn = openAt(lexiconFile, lh.rOffsPos);
             BufferedInputStream firstsIn = openAt(lexiconFile, lh.firstsPos);
             BufferedInputStream lastsIn = openAt(lexiconFile, lh.lastsPos);
             BufferedInputStream pairsIn = openAt(lexiconFile, lh.pairsPos);
             BufferedInputStream blobIn = openAt(lexiconFile, lh.blobPos)) {
            byte[] wordBytes = new byte[256];
            int rCurr = readLeInt(rOffsIn);
            long pairsCursor = 0;
            long blobCursor = 0;
            for (int i = 0; i < lh.readings; i++) {
                int rStart = rCurr;
                rCurr = readLeInt(rOffsIn);
                int rEnd = rCurr;
                int first = readLeInt(firstsIn);
                int last = readLeInt(lastsIn);
                if (first == last) continue;

                long skipPairs = ((long) first - pairsCursor) * 8L;
                if (skipPairs > 0) skipFully(pairsIn, skipPairs);
                int minCost = Integer.MAX_VALUE;
                for (int p = first; p < last; p++) {
                    readLeInt(pairsIn); // surface id
                    int cost = readLeInt(pairsIn);
                    if (cost < minCost) minCost = cost;
                }
                pairsCursor = last;
                if (minCost > MAX_BASE_COST) continue;

                long skipBlob = (long) rStart - blobCursor;
                if (skipBlob > 0) skipFully(blobIn, skipBlob);
                int len = rEnd - rStart;
                if (len > wordBytes.length) wordBytes = new byte[len];
                readFully(blobIn, wordBytes, len);
                blobCursor = rEnd;

                String reading = new String(wordBytes, 0, len, StandardCharsets.UTF_8);
                if (minCost <= MAX_USUAL_COST) {
                    for (int n = 1; n < reading.length(); n++) {
                        starts.add(fnv1a64(reading, 0, n));
                    }
                }
                if (isValidBaseReading(reading)) {
                    String base = baseReading(reading);
                    if (!base.equals(reading)) {
                        baseEntries.add(packBaseEntry(fnv1a32(base), 0x80000000 | i));
                    }
                }
            }
        }

        words.forEachNormalRecord((blockId, byteOffset, reading, hasNonSelfText) -> {
            if (!hasNonSelfText || !isValidBaseReading(reading)) return;
            String base = baseReading(reading);
            if (!base.equals(reading)) {
                baseEntries.add(packBaseEntry(fnv1a32(base), (blockId << 15) | byteOffset));
            }
        });

        int uniqueBase = baseEntries.sortAndDedupe();
        long[] sortedStarts = starts.toSortedArray();

        int baseOffset = HEADER_SIZE;
        int startsOffset = baseOffset + uniqueBase * 8;
        File tmp = new File(indexFile.getParentFile(), indexFile.getName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp), 65536))) {
            out.writeInt(MAGIC);
            out.writeLong(words.fingerprint());
            out.writeLong(lexiconFile.length());
            out.writeInt(uniqueBase);
            out.writeInt(sortedStarts.length);
            out.writeInt(baseOffset);
            out.writeInt(startsOffset);
            out.writeInt(0);
            out.writeInt(0);
            out.writeInt(0);
            for (int i = 0; i < uniqueBase; i++) out.writeLong(baseEntries.data[i]);
            for (long h : sortedStarts) out.writeLong(h);
        }
        if (indexFile.exists() && !indexFile.delete()) {
            // Fall through to renameTo which works atomically on POSIX/Android.
        }
        if (!tmp.renameTo(indexFile)) {
            tmp.delete();
            throw new IOException("Failed to rename reading index");
        }
    }

    /** 変換候補の付け忘れ補正 (#base. 相当)。omissions → cost → reading → text 順で返す。 */
    synchronized List<Learning.Word> baseMatches(String typed, String suffix) {
        if (closed || typed.length() < 2) return Collections.emptyList();
        String base = baseReading(typed);
        int[] refs;
        try {
            refs = lookupBaseRefs(fnv1a32(base));
        } catch (IOException e) {
            return Collections.emptyList();
        }
        if (refs.length == 0) return Collections.emptyList();

        List<BaseCandidate> candidates = new ArrayList<>();
        for (int ref : refs) {
            try {
                if ((ref & 0x80000000) != 0) {
                    int id = ref & 0x7FFFFFFF;
                    String reading = readLexiconReading(id);
                    if (reading.length() != typed.length()) continue;
                    int omitted = ReadingCorrections.omissions(typed, 0, typed.length(), reading);
                    if (omitted <= 0) continue;
                    if (!suffix.isEmpty() && !reading.endsWith("っ")) continue;
                    List<SurfaceCost> surfaces = readLexiconSurfaces(id, MAX_BASE_COST);
                    for (SurfaceCost sc : surfaces) {
                        if (sc.surface.equals(reading) || hasControlChar(sc.surface)) continue;
                        if (!suffix.isEmpty() && !sc.surface.endsWith("っ")) continue;
                        candidates.add(new BaseCandidate(omitted, sc.cost, reading, sc.surface));
                    }
                } else {
                    int blockId = (ref >>> 15) & 0xFFFF;
                    int byteOffset = ref & 0x7FFF;
                    String[] rec = words.readRecordAt(blockId, byteOffset);
                    if (rec == null || rec.length < 2) continue;
                    String reading = rec[0];
                    if (reading.length() != typed.length()) continue;
                    int omitted = ReadingCorrections.omissions(typed, 0, typed.length(), reading);
                    if (omitted <= 0) continue;
                    if (!suffix.isEmpty() && !reading.endsWith("っ")) continue;
                    for (int i = 1; i < rec.length; i++) {
                        String text = rec[i];
                        if (text.equals(reading) || hasControlChar(text)) continue;
                        if (!suffix.isEmpty() && !text.endsWith("っ")) continue;
                        candidates.add(new BaseCandidate(omitted, MAX_BASE_COST + 1, reading, text));
                    }
                }
            } catch (IOException ignored) {}
        }
        if (candidates.isEmpty()) return Collections.emptyList();
        candidates.sort((a, b) -> {
            int c = Integer.compare(a.omissions, b.omissions);
            if (c != 0) return c;
            c = Integer.compare(a.cost, b.cost);
            if (c != 0) return c;
            c = a.reading.compareTo(b.reading);
            return c != 0 ? c : a.text.compareTo(b.text);
        });
        List<Learning.Word> result = new ArrayList<>(candidates.size());
        for (BaseCandidate c : candidates) {
            result.add(new Learning.Word(c.reading + suffix, c.text + suffix, c.text + suffix, false, false));
        }
        return result;
    }

    /**
     * 従来の #reading. (lookup/corrections.tsv.gz) と完全同一の規則で補正候補を引く。
     * 候補が見つかったときだけ lexicon.dict の own コストと starts を参照する。
     */
    synchronized ReadingCorrections correctionRows(String typed, String suffix) {
        ReadingCorrections result = new ReadingCorrections();
        if (closed || typed.length() < 2 || typed.length() > 12) return result;
        int[] refs;
        try {
            refs = lookupBaseRefs(fnv1a32(baseReading(typed)));
        } catch (IOException e) {
            return result;
        }
        if (refs.length == 0) return result;

        int own = -1;
        Boolean inStarts = null;
        List<CorrectionCandidate> items = null;

        for (int ref : refs) {
            if ((ref & 0x80000000) == 0) continue; // corrections は Mozc (lexicon.dict) のみ
            int id = ref & 0x7FFFFFFF;
            try {
                String reading = readLexiconReading(id);
                if (!isValidCorrectionReading(reading) || !matchesCorrection(typed, reading)) continue;
                int marks = marksCount(reading);
                if (marks < 1 || marks > 5) continue;

                List<SurfaceCost> surfaces = readLexiconSurfaces(id, Integer.MAX_VALUE);
                if (surfaces.isEmpty()) continue;
                surfaces.sort((a, b) -> {
                    int c = Integer.compare(a.cost, b.cost);
                    return c != 0 ? c : a.surface.compareTo(b.surface);
                });
                int cost = surfaces.get(0).cost;
                if (cost > MAX_CORRECTION_COST) continue;

                if (own < 0) own = minMozcCost(typed);
                if (inStarts == null) inStarts = inStartsTable(fnv1a64(typed, 0, typed.length()));
                boolean isUsual = own <= MAX_USUAL_COST;
                boolean isWord = own < cost + 1500 || inStarts;
                boolean existing = cost <= 4700 && !(isWord && cost > 4000 || typed.length() == 2 && cost > 3800);
                if (!existing && (typed.length() < 3 || isUsual || inStarts)) continue;
                boolean weak = existing && (isWord || typed.length() == 2);

                int added = 0;
                for (SurfaceCost sc : surfaces) {
                    if (sc.cost > cost + 800) break;
                    if (sc.surface.equals(reading) && sc.cost > 3500) continue;
                    if (sc.surface.length() > 1 || typed.length() > 2) {
                        if (items == null) items = new ArrayList<>();
                        items.add(new CorrectionCandidate(!existing, weak, cost, reading, sc.surface));
                    }
                    if (++added == 2) break;
                }
            } catch (IOException ignored) {}
        }
        if (items == null || items.isEmpty()) return result;

        items.sort((a, b) -> {
            int c = Boolean.compare(a.notExisting, b.notExisting);
            if (c != 0) return c;
            c = Boolean.compare(a.weak, b.weak);
            if (c != 0) return c;
            c = Integer.compare(a.cost, b.cost);
            if (c != 0) return c;
            c = a.reading.compareTo(b.reading);
            return c != 0 ? c : a.text.compareTo(b.text);
        });
        int limit = Math.min(3, items.size());
        for (int i = 0; i < limit; i++) {
            CorrectionCandidate c = items.get(i);
            Learning.Word word = new Learning.Word(c.reading + suffix, c.text + suffix, c.text + suffix, false, false);
            (c.weak ? result.others : result.likely).add(word);
        }
        return result;
    }

    private int[] lookupBaseRefs(int hash32) throws IOException {
        if (baseCount == 0) return EMPTY_INTS;
        long loKey = ((long) hash32) << 32;
        int page = lowerBound(basePageFirstKey, loKey);
        if (page > 0) page--;

        int[] found = null;
        int foundCount = 0;
        int totalPages = basePageFirstKey.length;
        for (int p = page; p < totalPages; p++) {
            int countInPage = readPage(baseTableOffset, baseCount, p);
            int start = 0;
            if (p == page) {
                start = lowerBoundInPage(countInPage, loKey);
            }
            for (int i = start; i < countInPage; i++) {
                long entry = pageBuf.getLong(i * 8);
                int h = (int) (entry >>> 32);
                if (h < hash32) continue;
                if (h > hash32) return found == null ? EMPTY_INTS : Arrays.copyOf(found, foundCount);
                if (found == null) found = new int[4];
                else if (foundCount == found.length) found = Arrays.copyOf(found, found.length * 2);
                found[foundCount++] = (int) entry;
            }
            if (countInPage > 0 && (int) (pageBuf.getLong((countInPage - 1) * 8) >>> 32) > hash32) break;
        }
        return found == null ? EMPTY_INTS : Arrays.copyOf(found, foundCount);
    }

    private boolean inStartsTable(long hash64) throws IOException {
        if (startsCount == 0) return false;
        int idx = Arrays.binarySearch(startsPageFirstKey, hash64);
        if (idx >= 0) return true;
        int page = (-idx - 1) - 1;
        if (page < 0) return false;
        int countInPage = readPage(startsTableOffset, startsCount, page);
        int lo = 0, hi = countInPage - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            long v = pageBuf.getLong(mid * 8);
            if (v == hash64) return true;
            if (v < hash64) lo = mid + 1;
            else hi = mid - 1;
        }
        return false;
    }

    private int readPage(int tableOffset, int totalCount, int page) throws IOException {
        int startEntry = page * PAGE_ENTRIES;
        int count = Math.min(PAGE_ENTRIES, totalCount - startEntry);
        pageBuf.clear();
        pageBuf.limit(count * 8);
        BlockDictionary.readFully(indexChannel, (long) tableOffset + (long) startEntry * 8L, pageBuf);
        return count;
    }

    private int lowerBoundInPage(int count, long target) {
        int lo = 0, hi = count;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (pageBuf.getLong(mid * 8) < target) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private static int lowerBound(long[] arr, long target) {
        int lo = 0, hi = arr.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (arr[mid] < target) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private String readLexiconReading(int id) throws IOException {
        smallLe.clear();
        smallLe.limit(8);
        BlockDictionary.readFully(lexiconChannel, rOffsPos + 4L * id, smallLe);
        int start = smallLe.getInt(0), end = smallLe.getInt(4);
        int len = end - start;
        if (len <= 0) return "";
        if (len > strBuf.length) strBuf = new byte[len];
        BlockDictionary.readFully(lexiconChannel, blobPos + Integer.toUnsignedLong(start), ByteBuffer.wrap(strBuf, 0, len));
        return new String(strBuf, 0, len, StandardCharsets.UTF_8);
    }

    private List<SurfaceCost> readLexiconSurfaces(int id, int maxCost) throws IOException {
        smallLe.clear();
        smallLe.limit(4);
        BlockDictionary.readFully(lexiconChannel, firstsPos + 4L * id, smallLe);
        int first = smallLe.getInt(0);
        smallLe.clear();
        smallLe.limit(4);
        BlockDictionary.readFully(lexiconChannel, lastsPos + 4L * id, smallLe);
        int last = smallLe.getInt(0);
        if (first >= last) return Collections.emptyList();

        int count = last - first;
        ByteBuffer pairs = ByteBuffer.allocate(count * 8).order(ByteOrder.LITTLE_ENDIAN);
        BlockDictionary.readFully(lexiconChannel, pairsPos + 8L * Integer.toUnsignedLong(first), pairs);
        List<SurfaceCost> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int surfaceId = pairs.getInt(i * 8);
            int cost = pairs.getInt(i * 8 + 4);
            if (cost > maxCost) continue;
            String surface = readLexiconSurface(surfaceId);
            list.add(new SurfaceCost(surface, cost));
        }
        return list;
    }

    /** lexicon.dict（Mozc + SudachiDict）に登録されている読み完全一致の全表記を返す。 */
    synchronized List<String> allSurfaces(String reading) {
        if (closed || reading == null || reading.isEmpty() || lexReadings <= 0) return Collections.emptyList();
        try {
            byte[] target = reading.getBytes(StandardCharsets.UTF_8);
            int lo = 0, hi = lexReadings - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                smallLe.clear();
                smallLe.limit(8);
                BlockDictionary.readFully(lexiconChannel, rOffsPos + 4L * mid, smallLe);
                int start = smallLe.getInt(0), end = smallLe.getInt(4);
                int len = end - start;
                if (len > strBuf.length) strBuf = new byte[len];
                BlockDictionary.readFully(lexiconChannel, blobPos + Integer.toUnsignedLong(start), ByteBuffer.wrap(strBuf, 0, len));
                int cmp = compareUnsigned(strBuf, len, target);
                if (cmp == 0) {
                    smallLe.clear();
                    smallLe.limit(8);
                    BlockDictionary.readFully(lexiconChannel, firstsPos + 4L * mid, smallLe);
                    int first = smallLe.getInt(0), nextFirst = smallLe.getInt(4);
                    if (first >= nextFirst) return Collections.emptyList();
                    int count = nextFirst - first;
                    ByteBuffer pairs = ByteBuffer.allocate(count * 8).order(ByteOrder.LITTLE_ENDIAN);
                    BlockDictionary.readFully(lexiconChannel, pairsPos + 8L * Integer.toUnsignedLong(first), pairs);
                    List<String> result = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        String surface = readLexiconSurface(pairs.getInt(i * 8));
                        if (!surface.isEmpty() && !hasControlChar(surface)) result.add(surface);
                    }
                    return result;
                }
                if (cmp < 0) lo = mid + 1;
                else hi = mid - 1;
            }
        } catch (IOException ignored) {
        }
        return Collections.emptyList();
    }

    private String readLexiconSurface(int surfaceId) throws IOException {
        smallLe.clear();
        smallLe.limit(8);
        BlockDictionary.readFully(lexiconChannel, sOffsPos + 4L * Integer.toUnsignedLong(surfaceId), smallLe);
        int start = smallLe.getInt(0), end = smallLe.getInt(4);
        int len = end - start;
        if (len <= 0) return "";
        if (len > strBuf.length) strBuf = new byte[len];
        BlockDictionary.readFully(lexiconChannel, namesPos + Integer.toUnsignedLong(start), ByteBuffer.wrap(strBuf, 0, len));
        return new String(strBuf, 0, len, StandardCharsets.UTF_8);
    }

    private int minMozcCost(String reading) throws IOException {
        byte[] target = reading.getBytes(StandardCharsets.UTF_8);
        int lo = 0, hi = lexReadings - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            smallLe.clear();
            smallLe.limit(8);
            BlockDictionary.readFully(lexiconChannel, rOffsPos + 4L * mid, smallLe);
            int start = smallLe.getInt(0), end = smallLe.getInt(4);
            int len = end - start;
            if (len > strBuf.length) strBuf = new byte[len];
            BlockDictionary.readFully(lexiconChannel, blobPos + Integer.toUnsignedLong(start), ByteBuffer.wrap(strBuf, 0, len));
            int cmp = compareUnsigned(strBuf, len, target);
            if (cmp == 0) {
                smallLe.clear();
                smallLe.limit(4);
                BlockDictionary.readFully(lexiconChannel, firstsPos + 4L * mid, smallLe);
                int first = smallLe.getInt(0);
                smallLe.clear();
                smallLe.limit(4);
                BlockDictionary.readFully(lexiconChannel, lastsPos + 4L * mid, smallLe);
                int last = smallLe.getInt(0);
                if (first >= last) return 99999;
                int count = last - first;
                ByteBuffer pairs = ByteBuffer.allocate(count * 8).order(ByteOrder.LITTLE_ENDIAN);
                BlockDictionary.readFully(lexiconChannel, pairsPos + 8L * Integer.toUnsignedLong(first), pairs);
                int best = 99999;
                for (int i = 0; i < count; i++) {
                    int cost = pairs.getInt(i * 8 + 4);
                    if (cost < best) best = cost;
                }
                return best;
            }
            if (cmp < 0) lo = mid + 1;
            else hi = mid - 1;
        }
        return 99999;
    }

    private static int compareUnsigned(byte[] a, int aLen, byte[] b) {
        int min = Math.min(aLen, b.length);
        for (int i = 0; i < min; i++) {
            int x = a[i] & 0xFF, y = b[i] & 0xFF;
            if (x != y) return x - y;
        }
        return aLen - b.length;
    }

    static String baseReading(String reading) {
        StringBuilder sb = new StringBuilder(reading.length());
        for (int i = 0; i < reading.length(); i++) sb.append(Engine.baseKana(reading.charAt(i)));
        return sb.toString();
    }

    static boolean isValidBaseReading(String r) {
        if (r.length() < 2) return false;
        for (int i = 0; i < r.length(); i++) {
            char c = r.charAt(i);
            if (!((c >= 'ぁ' && c <= 'ゔ') || c == 'ー')) return false;
        }
        return true;
    }

    private static boolean isValidCorrectionReading(String r) {
        int len = r.length();
        if (len < 2 || len > 12 || r.charAt(len - 1) == 'っ') return false;
        for (int i = 0; i < len; i++) {
            char c = r.charAt(i);
            if (!((c >= 'ぁ' && c <= 'ゖ') || c == 'ー')) return false;
        }
        return true;
    }

    private static boolean matchesCorrection(String typed, String reading) {
        if (typed.length() != reading.length() || typed.equals(reading)) return false;
        for (int i = 0; i < typed.length(); i++) {
            char t = typed.charAt(i), r = reading.charAt(i);
            if (t == r || t == Engine.baseKana(r)) continue;
            if ((r == 'ぱ' || r == 'ぴ' || r == 'ぷ' || r == 'ぺ' || r == 'ぽ') && t == (char) (r - 1)) continue;
            return false;
        }
        return true;
    }

    private static int marksCount(String reading) {
        int count = 0;
        for (int i = 0; i < reading.length(); i++) {
            char c = reading.charAt(i);
            if (c != Engine.baseKana(c)) count++;
        }
        return count;
    }

    private static boolean hasControlChar(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\t' || c == '\r' || c == '\n' || c == '\u001f') return true;
        }
        return false;
    }

    private static long packBaseEntry(int hash32, int ref) {
        return (((long) hash32) << 32) | (ref & 0xFFFFFFFFL);
    }

    static int fnv1a32(String s) {
        int h = 0x811C9DC5;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            h ^= (c & 0xFF); h *= 0x01000193;
            h ^= (c >>> 8); h *= 0x01000193;
        }
        return h;
    }

    static long fnv1a64(String s, int start, int end) {
        long h = 0xCBF29CE484222325L;
        for (int i = start; i < end; i++) {
            char c = s.charAt(i);
            h ^= (c & 0xFF); h *= 0x100000001B3L;
            h ^= (c >>> 8); h *= 0x100000001B3L;
        }
        return h;
    }

    private static BufferedInputStream openAt(File file, long offset) throws IOException {
        FileInputStream in = new FileInputStream(file);
        try {
            in.getChannel().position(offset);
            return new BufferedInputStream(in, 65536);
        } catch (IOException e) {
            in.close();
            throw e;
        }
    }

    private static int readLeInt(InputStream in) throws IOException {
        int b0 = in.read(), b1 = in.read(), b2 = in.read(), b3 = in.read();
        if ((b0 | b1 | b2 | b3) < 0) throw new EOFException();
        return (b0 & 0xFF) | ((b1 & 0xFF) << 8) | ((b2 & 0xFF) << 16) | ((b3 & 0xFF) << 24);
    }

    private static void readFully(InputStream in, byte[] buf, int len) throws IOException {
        int off = 0;
        while (off < len) {
            int n = in.read(buf, off, len - off);
            if (n < 0) throw new EOFException();
            off += n;
        }
    }

    private static void skipFully(InputStream in, long bytes) throws IOException {
        long left = bytes;
        while (left > 0) {
            long skipped = in.skip(left);
            if (skipped > 0) left -= skipped;
            else if (in.read() < 0) throw new EOFException();
            else left--;
        }
    }

    private static final int[] EMPTY_INTS = new int[0];

    private static final class SurfaceCost {
        final String surface;
        final int cost;
        SurfaceCost(String surface, int cost) { this.surface = surface; this.cost = cost; }
    }

    private static final class BaseCandidate {
        final int omissions, cost;
        final String reading, text;
        BaseCandidate(int omissions, int cost, String reading, String text) {
            this.omissions = omissions;
            this.cost = cost;
            this.reading = reading;
            this.text = text;
        }
    }

    private static final class CorrectionCandidate {
        final boolean notExisting, weak;
        final int cost;
        final String reading, text;
        CorrectionCandidate(boolean notExisting, boolean weak, int cost, String reading, String text) {
            this.notExisting = notExisting;
            this.weak = weak;
            this.cost = cost;
            this.reading = reading;
            this.text = text;
        }
    }

    private static final class LongList {
        long[] data;
        int size;
        LongList(int cap) { data = new long[cap]; }
        void add(long v) {
            if (size == data.length) data = Arrays.copyOf(data, data.length * 2);
            data[size++] = v;
        }
        int sortAndDedupe() {
            Arrays.sort(data, 0, size);
            int out = 0;
            for (int i = 0; i < size; i++) {
                if (out == 0 || data[i] != data[out - 1]) data[out++] = data[i];
            }
            size = out;
            return out;
        }
    }

    private static final class LongHashSet {
        private long[] keys;
        private boolean[] used;
        private int size;
        private int mask;

        LongHashSet(int capacity) {
            int cap = Integer.highestOneBit(Math.max(16, capacity) - 1) << 1;
            keys = new long[cap];
            used = new boolean[cap];
            mask = cap - 1;
        }

        void add(long key) {
            if (size * 10 >= keys.length * 7) rehash();
            int idx = mix(key) & mask;
            while (used[idx]) {
                if (keys[idx] == key) return;
                idx = (idx + 1) & mask;
            }
            used[idx] = true;
            keys[idx] = key;
            size++;
        }

        private void rehash() {
            long[] oldKeys = keys;
            boolean[] oldUsed = used;
            int cap = oldKeys.length * 2;
            keys = new long[cap];
            used = new boolean[cap];
            mask = cap - 1;
            size = 0;
            for (int i = 0; i < oldKeys.length; i++) if (oldUsed[i]) add(oldKeys[i]);
        }

        long[] toSortedArray() {
            long[] out = new long[size];
            int j = 0;
            for (int i = 0; i < keys.length; i++) if (used[i]) out[j++] = keys[i];
            Arrays.sort(out);
            return out;
        }

        private static int mix(long z) {
            z = (z ^ (z >>> 33)) * 0xff51afd7ed558ccdL;
            z = (z ^ (z >>> 33)) * 0xc4ceb9fe1a85ec53L;
            return (int) (z ^ (z >>> 33));
        }
    }

    @Override public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        try { indexChannel.close(); } finally { lexiconChannel.close(); }
    }
}
