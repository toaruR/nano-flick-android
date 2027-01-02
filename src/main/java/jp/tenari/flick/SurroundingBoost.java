package jp.tenari.flick;

import java.util.*;

/**
 * 入力欄のカーソル前後（最大 800 文字ずつ）に既出の語と一致する変換候補を、
 * 1 位は奪わずに 2 位付近（insertAt）へ引き上げる。
 * 2 文字以上の非ひらがな候補（漢字・カタカナ・英字を含む語）に限定する。
 */
final class SurroundingBoost {
    static final int MAX_WINDOW = 800;
    static final int MIN_LENGTH = 2;
    static final int MAX_BOOST = 3;

    private SurroundingBoost() {}

    static String clipBefore(CharSequence text) {
        if (text == null || text.length() == 0) return "";
        int len = text.length();
        return len <= MAX_WINDOW ? text.toString() : text.subSequence(len - MAX_WINDOW, len).toString();
    }

    static String clipAfter(CharSequence text) {
        if (text == null || text.length() == 0) return "";
        int len = text.length();
        return len <= MAX_WINDOW ? text.toString() : text.subSequence(0, MAX_WINDOW).toString();
    }

    /** 2 文字以上（コードポイント数）かつ漢字・カタカナ・英字のいずれかを含む候補のみ対象。 */
    static boolean isEligible(String candidate) {
        if (candidate == null) return false;
        int codePoints = 0;
        boolean hasBoostScript = false;
        for (int i = 0; i < candidate.length(); ) {
            int cp = candidate.codePointAt(i);
            i += Character.charCount(cp);
            codePoints++;
            if (isBoostScript(cp)) hasBoostScript = true;
        }
        return codePoints >= MIN_LENGTH && hasBoostScript;
    }

    static final class Result {
        final List<String> candidates;
        final int promotedCount;

        Result(List<String> candidates, int promotedCount) {
            this.candidates = candidates;
            this.promotedCount = promotedCount;
        }
    }

    /**
     * candidates の index >= max(1, insertAt) から、before/after に出現する対象候補を
     * 最大 MAX_BOOST 件だけカーソルに近い順・長語優先で insertAt へ引き上げる。index 0 は絶対に動かさない。
     */
    static List<String> boost(List<String> candidates, int insertAt, String before, String after) {
        return boostWithExtras(candidates, Collections.emptyList(), insertAt, before, after).candidates;
    }

    /**
     * candidates に加えて extras（lexicon.dict の難読語等）も照合し、一致したものだけを最大 MAX_BOOST 件引き上げる。
     * 未一致の extras は候補へ追加しない。
     */
    static Result boostWithExtras(List<String> candidates, List<String> extras, int insertAt, String before, String after) {
        if (candidates == null || candidates.isEmpty()) return new Result(candidates, 0);
        String head = clipBefore(before);
        String tail = clipAfter(after);
        if (head.isEmpty() && tail.isEmpty()) return new Result(candidates, 0);

        int anchor = Math.max(1, Math.min(insertAt, candidates.size()));
        List<String> higher = candidates.subList(0, anchor);
        Set<String> seen = new HashSet<>(candidates);
        List<Match> matches = new ArrayList<>();
        int order = 0;

        for (int i = anchor; i < candidates.size(); i++) {
            String candidate = candidates.get(i);
            Match m = matchIfEligible(candidate, i, order, higher, head, tail);
            if (m != null) { matches.add(m); order++; }
        }
        if (extras != null) {
            for (String extra : extras) {
                if (extra == null || !seen.add(extra)) continue;
                Match m = matchIfEligible(extra, -1, order, higher, head, tail);
                if (m != null) { matches.add(m); order++; }
            }
        }
        if (matches.isEmpty()) return new Result(candidates, 0);

        matches.sort((a, b) -> {
            int byDist = Integer.compare(a.distance, b.distance);
            if (byDist != 0) return byDist;
            int byLen = Integer.compare(b.length, a.length);
            return byLen != 0 ? byLen : Integer.compare(a.order, b.order);
        });
        int count = Math.min(MAX_BOOST, matches.size());
        boolean[] promotedExisting = new boolean[candidates.size()];
        List<String> result = new ArrayList<>(candidates.size() + count);
        for (int i = 0; i < anchor; i++) result.add(candidates.get(i));
        for (int i = 0; i < count; i++) {
            Match m = matches.get(i);
            if (m.existingIndex >= 0) promotedExisting[m.existingIndex] = true;
            result.add(m.text);
        }
        for (int i = anchor; i < candidates.size(); i++) {
            if (!promotedExisting[i]) result.add(candidates.get(i));
        }
        return new Result(result, count);
    }

    private static Match matchIfEligible(String candidate, int existingIndex, int order,
            List<String> higher, String head, String tail) {
        if (!isEligible(candidate)) return null;
        List<String> covering = null;
        for (String top : higher) {
            if (top.length() > candidate.length() && top.contains(candidate)) {
                if (covering == null) covering = new ArrayList<>();
                covering.add(top);
            }
        }
        int distance = nearestDistance(head, tail, candidate, covering);
        if (distance < 0) return null;
        return new Match(candidate, existingIndex, distance, candidate.codePointCount(0, candidate.length()), order);
    }

    private static int nearestDistance(String before, String after, String candidate, List<String> covering) {
        int best = Integer.MAX_VALUE;
        if (!before.isEmpty()) {
            int idx = lastMatch(before, candidate, covering);
            if (idx >= 0) best = Math.min(best, before.length() - (idx + candidate.length()));
        }
        if (!after.isEmpty()) {
            int idx = firstMatch(after, candidate, covering);
            if (idx >= 0) best = Math.min(best, idx);
        }
        return best == Integer.MAX_VALUE ? -1 : best;
    }

    private static int firstMatch(String text, String needle, List<String> covering) {
        int from = 0;
        while (from <= text.length() - needle.length()) {
            int idx = text.indexOf(needle, from);
            if (idx < 0) return -1;
            if (hasValidBoundaries(text, idx, needle) && !isCovered(text, idx, needle.length(), covering)) return idx;
            from = idx + 1;
        }
        return -1;
    }

    private static int lastMatch(String text, String needle, List<String> covering) {
        int from = text.length() - needle.length();
        while (from >= 0) {
            int idx = text.lastIndexOf(needle, from);
            if (idx < 0) return -1;
            if (hasValidBoundaries(text, idx, needle) && !isCovered(text, idx, needle.length(), covering)) return idx;
            from = idx - 1;
        }
        return -1;
    }

    private static boolean isCovered(String text, int start, int length, List<String> covering) {
        if (covering == null) return false;
        int end = start + length;
        for (String top : covering) {
            int minStart = Math.max(0, end - top.length());
            int maxStart = Math.min(start, text.length() - top.length());
            for (int h = minStart; h <= maxStart; h++) {
                if (text.regionMatches(h, top, 0, top.length())) return true;
            }
        }
        return false;
    }

    private static boolean hasValidBoundaries(String text, int index, String needle) {
        if (isAsciiAlnum(needle.charAt(0)) && index > 0 && isAsciiAlnum(text.charAt(index - 1))) {
            return false;
        }
        int end = index + needle.length();
        if (isAsciiAlnum(needle.charAt(needle.length() - 1)) && end < text.length() && isAsciiAlnum(text.charAt(end))) {
            return false;
        }
        return true;
    }

    private static boolean isBoostScript(int cp) {
        if ((cp >= 'A' && cp <= 'Z') || (cp >= 'a' && cp <= 'z')
                || (cp >= 'Ａ' && cp <= 'Ｚ') || (cp >= 'ａ' && cp <= 'ｚ')) return true;
        Character.UnicodeScript script = Character.UnicodeScript.of(cp);
        return script == Character.UnicodeScript.HAN || script == Character.UnicodeScript.KATAKANA;
    }

    private static boolean isAsciiAlnum(char c) {
        return (c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private static final class Match {
        final String text;
        final int existingIndex;
        final int distance;
        final int length;
        final int order;

        Match(String text, int existingIndex, int distance, int length, int order) {
            this.text = text;
            this.existingIndex = existingIndex;
            this.distance = distance;
            this.length = length;
            this.order = order;
        }
    }
}
