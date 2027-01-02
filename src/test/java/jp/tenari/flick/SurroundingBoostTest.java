package jp.tenari.flick;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class SurroundingBoostTest {
    @Test public void eligibilityFiltersShortAndHiraganaOnlyCandidates() {
        assertFalse(SurroundingBoost.isEligible(null));
        assertFalse(SurroundingBoost.isEligible(""));
        assertFalse(SurroundingBoost.isEligible("私"));
        assertFalse(SurroundingBoost.isEligible("A"));
        assertFalse(SurroundingBoost.isEligible("ア"));
        assertFalse(SurroundingBoost.isEligible("\uD867\uDE3D")); // single surrogate-pair kanji (𩸽)
        assertFalse(SurroundingBoost.isEligible("こと"));
        assertFalse(SurroundingBoost.isEligible("さいとう"));
        assertFalse(SurroundingBoost.isEligible("さーばー"));
        assertFalse(SurroundingBoost.isEligible("123"));
        assertFalse(SurroundingBoost.isEligible("。。"));

        assertTrue(SurroundingBoost.isEligible("斎藤"));
        assertTrue(SurroundingBoost.isEligible("行う"));
        assertTrue(SurroundingBoost.isEligible("サーバー"));
        assertTrue(SurroundingBoost.isEligible("ｻｰﾊﾞｰ"));
        assertTrue(SurroundingBoost.isEligible("API"));
        assertTrue(SurroundingBoost.isEligible("v2"));
        assertTrue(SurroundingBoost.isEligible("\uD867\uDE3D魚"));
    }

    @Test public void boostsMatchedCandidateToSecondWithoutStealingFirst() {
        List<String> candidates = Arrays.asList("佐藤", "斉藤", "斎藤", "さいとう");
        List<String> boosted = SurroundingBoost.boost(candidates, 1, "先日の会議で斎藤さんと話した。", "");
        assertEquals(Arrays.asList("佐藤", "斎藤", "斉藤", "さいとう"), boosted);
    }

    @Test public void boostsCandidateFoundAfterCursor() {
        List<String> candidates = Arrays.asList("サーバ", "サーバー", "さーばー");
        List<String> boosted = SurroundingBoost.boost(candidates, 1, "", "のサーバー設定を見直す");
        assertEquals(Arrays.asList("サーバ", "サーバー", "さーばー"), boosted);

        List<String> candidates2 = Arrays.asList("さーばー", "サーバ", "サーバー");
        List<String> boosted2 = SurroundingBoost.boost(candidates2, 1, "", "のサーバー設定を見直す");
        assertEquals(Arrays.asList("さーばー", "サーバー", "サーバ"), boosted2);
    }

    @Test public void respectsAnchorPositionAfterUserDictionaryEntries() {
        // index 0 = LM #1, index 1 = UserDictionary entry -> anchor = 2
        List<String> candidates = Arrays.asList("佐藤", "齊藤", "斉藤", "斎藤");
        List<String> boosted = SurroundingBoost.boost(candidates, 2, "斎藤様", "");
        assertEquals(Arrays.asList("佐藤", "齊藤", "斎藤", "斉藤"), boosted);
    }

    @Test public void neverMovesIndexZeroEvenIfInsertAtIsZero() {
        List<String> candidates = Arrays.asList("佐藤", "斉藤", "斎藤");
        List<String> boosted = SurroundingBoost.boost(candidates, 0, "斎藤", "");
        assertEquals(Arrays.asList("佐藤", "斎藤", "斉藤"), boosted);
    }

    @Test public void prefersCloserOccurrenceToCursorAndCapsAtMaxBoost() {
        List<String> candidates = Arrays.asList("一位", "候補A", "候補B", "候補C", "候補D", "候補E");
        String before = "候補Aは遠い。候補Bも少し前。候補Cは直前";
        String after = "候補Dは直後。候補Eは少し後。";
        List<String> boosted = SurroundingBoost.boost(candidates, 1, before, after);
        // Distances: 候補D=0 (after start), 候補C=3 ("は直前"), 候補E=7 ("候補Dは直後。"), 候補B=11
        assertEquals("一位", boosted.get(0));
        assertEquals(Arrays.asList("候補D", "候補C", "候補E"), boosted.subList(1, 4));
        // 候補A and 候補B remain in original relative order after the 3 boosted entries
        assertEquals(Arrays.asList("候補A", "候補B"), boosted.subList(4, 6));
    }

    @Test public void ignoresMatchesOutsideMaxWindow() {
        StringBuilder padding = new StringBuilder();
        for (int i = 0; i < SurroundingBoost.MAX_WINDOW + 10; i++) padding.append('あ');
        List<String> candidates = Arrays.asList("佐藤", "斉藤", "斎藤");
        // "斎藤" is beyond 800 chars before cursor and beyond 800 chars after cursor
        List<String> boosted = SurroundingBoost.boost(
                candidates, 1, "斎藤" + padding, padding + "斎藤");
        assertEquals(candidates, boosted);
    }

    @Test public void enforcesAsciiWordBoundaries() {
        List<String> candidates = Arrays.asList("案", "an", "app", "API");
        // "an" appears inside "android" (should NOT match), "app" matches standalone, "API" matches before kanji
        List<String> boosted = SurroundingBoost.boost(candidates, 1, "android app のAPI連携", "");
        assertEquals(Arrays.asList("案", "API", "app", "an"), boosted);
    }

    @Test public void ignoresPureHiraganaAndSingleCharMatches() {
        List<String> candidates = Arrays.asList("佐藤", "私", "こと", "斎藤");
        List<String> boosted = SurroundingBoost.boost(candidates, 1, "私のことは気にしないで", "");
        assertEquals(candidates, boosted);
    }

    @Test public void ignoresMatchOnlyCoveredByHigherCandidate() {
        List<String> candidates = Arrays.asList("二本松", "にほん", "日本", "二本");
        assertEquals(candidates, SurroundingBoost.boost(candidates, 2, "二本松", ""));
        assertEquals(Arrays.asList("二本松", "にほん", "二本", "日本"),
                SurroundingBoost.boost(candidates, 2, "二本松で二本買った", ""));
    }

    @Test public void boostsRareWordFromExtrasOnlyWhenMatched() {
        List<String> engineTop = Arrays.asList("周旋", "終戦", "秋扇");
        List<String> lexiconSurfaces = Arrays.asList("周旋", "終戦", "鞦韆", "衆選");
        SurroundingBoost.Result boosted = SurroundingBoost.boostWithExtras(
                engineTop, lexiconSurfaces, 1, "公園の鞦韆。", "");
        assertEquals(Arrays.asList("周旋", "鞦韆", "終戦", "秋扇"), boosted.candidates);
        assertEquals(1, boosted.promotedCount);

        SurroundingBoost.Result noMatch = SurroundingBoost.boostWithExtras(
                engineTop, lexiconSurfaces, 1, "今日は晴れ", "");
        assertEquals(engineTop, noMatch.candidates);
        assertEquals(0, noMatch.promotedCount);
    }
}
