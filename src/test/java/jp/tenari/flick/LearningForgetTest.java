package jp.tenari.flick;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class LearningForgetTest {
    @Test public void learnedCorrectionInTheMiddleKeepsItsSource() {
        Learning learning=new Learning();
        String reading="こどもをたつこする", converted="子供を立つ子する", corrected="子供を抱っこする";
        String[] clauses={"3","子供","1","を","2","立つ","1","子","2","する"};
        assertTrue(learning.clauseCorrectionMatches(reading).isEmpty());
        learning.commit("だっこ","抱っこ","抱っこ",true,false,Collections.emptyList());

        ReadingCorrections found=ReadingCorrections.inClauses(
                learning.clauseCorrectionMatches(reading),reading,converted,clauses);
        List<String> choices=new ArrayList<>(Collections.singletonList(converted));
        Learning.Word candidate=found.addTo(choices,1).get(corrected);
        assertEquals(Arrays.asList(converted,corrected),choices);
        assertEquals("こどもをだっこする",candidate.reading);
        assertTrue(learning.clauseCorrectionMatches("こどもをだっこする").isEmpty());
        assertTrue(learning.clauseCorrectionMatches("こどもをたづこする").isEmpty());

        LearnedCandidate learned=learning.learnedWord(corrected,candidate);
        assertNotNull(learned);
        assertEquals(Collections.singletonList("抱っこ"),learned.words());
        learning.forget(learned);
        assertTrue(learning.clauseCorrectionMatches(reading).isEmpty());
    }

    @Test public void chosenWordCanBeForgotten() {
        Learning learning = new Learning();
        List<String> raw = Arrays.asList("日本", "二本", "にほん", "ニホン");
        learning.commit("にほん", "二本", "日本", true, true, Collections.emptyList());

        List<String> ranked = learning.apply("にほん", raw);
        assertEquals(Arrays.asList("二本", "日本", "にほん", "ニホン"), ranked);
        assertNull(learning.learnedConversion("にほん", "日本", raw.get(0)));
        assertNull(learning.learnedConversion("にほん", "にほん", raw.get(0)));

        LearnedCandidate learned = learning.learnedConversion("にほん", "二本", raw.get(0));
        assertNotNull(learned);
        assertEquals(Collections.singletonList("二本"), learned.words());

        learning.forget(learned);
        assertTrue(learning.isEmpty());
        assertEquals(Arrays.asList("日本", "二本", "にほん", "ニホン"), learning.apply("にほん", raw));
    }

    @Test public void predictionCanBeForgottenAfterAParticle() {
        Learning learning = new Learning();
        Learning.Word phrase = new Learning.Word("がくしゅうもじれつ", "学習文字列", "学習文字列", false, false);
        learning.commit("がくしゅうもじれつ", "学習文字列", "学習文字列", false, false, Collections.singletonList(phrase));

        List<Learning.Word> predictions = learning.predictions("これはがく", "これは学");
        assertEquals(1, predictions.size());
        Learning.Word prediction = predictions.get(0);
        assertEquals("これは学習文字列", prediction.text);
        assertNull(learning.learnedConversion("これはがく", "これは学", "これは学"));

        LearnedCandidate learned = learning.learnedWord(prediction.text, prediction);
        assertNotNull(learned);
        assertEquals(Collections.singletonList("学習文字列"), learned.words());

        learning.forget(learned);
        assertTrue(learning.isEmpty());
        assertTrue(learning.predictions("これはがく", "これは学").isEmpty());
    }

    @Test public void wordUsedInsideASentenceCanBeForgotten() {
        Learning learning = new Learning();
        learning.commit("わたし", "わたし", "私", true, false, Collections.emptyList());

        List<String> raw = Arrays.asList("私は", "わたしは", "ワタシハ");
        List<String> ranked = learning.apply("わたしは", raw);
        assertEquals("わたしは", ranked.get(0));

        LearnedCandidate learned = learning.learnedConversion("わたしは", "わたしは", raw.get(0));
        assertNotNull(learned);
        assertEquals(Collections.singletonList("わたし"), learned.words());

        learning.forget(learned);
        assertTrue(learning.isEmpty());
        assertEquals("私は", learning.apply("わたしは", raw).get(0));
    }

    @Test public void kanjiReplacementInsideASentenceCanBeForgotten() {
        Learning learning = new Learning();
        learning.commit("にほん", "二本", "日本", true, false, Collections.emptyList());

        List<String> raw = Arrays.asList("日本へ", "にほんへ");
        List<String> ranked = learning.apply("にほんへ", raw);
        assertEquals(Arrays.asList("日本へ", "二本へ", "にほんへ"), ranked);
        assertNull(learning.learnedConversion("にほんへ", "日本へ", raw.get(0)));

        LearnedCandidate learned = learning.learnedConversion("にほんへ", "二本へ", raw.get(0));
        assertNotNull(learned);
        assertEquals(Collections.singletonList("二本"), learned.words());

        learning.forget(learned);
        assertTrue(learning.isEmpty());
        assertEquals(Arrays.asList("日本へ", "にほんへ"), learning.apply("にほんへ", raw));
    }

    @Test public void correctedWordWithParticleCanBeForgotten() {
        Learning learning = new Learning();
        learning.commit("にほん", "弐本", "日本", true, false, Collections.emptyList());

        Learning.Word learnedCorrection = new Learning.Word("にほんに", "弐本に", "弐本に", false, false);
        Learning.Word dictionaryCorrection = new Learning.Word("にほんに", "日本に", "日本に", false, false);

        LearnedCandidate learned = learning.learnedWord("弐本に", learnedCorrection);
        assertNotNull(learned);
        assertEquals(Collections.singletonList("弐本"), learned.words());
        assertNull(learning.learnedWord("日本に", dictionaryCorrection));

        learning.forget(learned);
        assertTrue(learning.isEmpty());
        assertNull(learning.learnedWord("弐本に", learnedCorrection));
    }

    @Test public void registeredWordStaysWhenItsMemoryIsForgotten() {
        Learning learning = new Learning();
        UserDictionary dictionary = new UserDictionary();
        dictionary.put(UserDictionary.Word.create("にほん", "ニッポン"), null);

        List<String> raw = Arrays.asList("日本", "にほん", "ニホン");
        List<String> before = dictionary.ranked("にほん", learning.apply("にほん", raw));
        assertEquals(Arrays.asList("日本", "ニッポン", "にほん", "ニホン"), before);
        assertNull(learning.learnedConversion("にほん", "ニッポン", raw.get(0)));

        learning.commit("にほん", "ニッポン", "日本", true, false, Collections.emptyList());
        List<String> learnedOrder = dictionary.ranked("にほん", learning.apply("にほん", raw));
        assertEquals("ニッポン", learnedOrder.get(0));

        LearnedCandidate learned = learning.learnedConversion("にほん", "ニッポン", raw.get(0));
        assertNotNull(learned);
        learning.forget(learned);

        List<String> after = dictionary.ranked("にほん", learning.apply("にほん", raw));
        assertEquals("日本", after.get(0));
        assertEquals("ニッポン", after.get(1));
    }

    @Test public void clauseWordCanBeForgotten() {
        Learning learning = new Learning();
        learning.commit("にほ", "二歩", "にほ", true, false, Collections.emptyList());

        assertNull(learning.learnedClause("にほ", "にほ"));
        LearnedCandidate learned = learning.learnedClause("にほ", "二歩");
        assertNotNull(learned);
        assertEquals(Collections.singletonList("二歩"), learned.words());

        learning.forget(learned);
        assertTrue(learning.isEmpty());
        assertNull(learning.learnedClause("にほ", "二歩"));
    }

    @Test public void nextPhraseCanBeForgottenWithoutForgettingWordMemory() {
        Learning learning = new Learning();
        learning.commit("にほん", "日本", "日本", false, true, Collections.emptyList());
        learning.commit("がっこう", "学校", "学校", false, true, Collections.emptyList());
        learning.breakChain();
        learning.commit("にほん", "日本", "日本", false, true, Collections.emptyList());

        assertEquals(1, learning.continuations().size());
        assertEquals("学校", learning.continuations().get(0).text);

        LearnedCandidate next = learning.learnedContinuation("学校");
        assertNotNull(next);
        assertTrue(next.continuation);
        assertEquals(Collections.singletonList("学校"), next.words());

        learning.forget(next);
        assertTrue(learning.continuations().isEmpty());
        assertFalse(learning.hasLinks());
        assertFalse(learning.known("がっこう", "学校").isEmpty());
    }

    @Test public void forgottenLinkDoesNotComeBackByUndo() {
        Learning learning = new Learning();
        learning.commit("こう", "甲", "甲", false, true, Collections.emptyList());
        learning.commit("おつ", "乙", "乙", false, true, Collections.emptyList());
        learning.breakChain();
        learning.commit("こう", "甲", "甲", false, true, Collections.emptyList());
        assertEquals(1, learning.continuations().size());
        assertEquals("乙", learning.continuations().get(0).text);

        learning.forgetContinuation("乙");
        assertTrue(learning.continuations().isEmpty());
        assertFalse(learning.hasLinks());

        // 次の確定を取り消しても、消したつながりは戻らない
        learning.commit("へい", "丙", "丙", false, true, Collections.emptyList());
        learning.undo("甲丙");
        assertTrue(learning.continuations().isEmpty());

        // さらに直前の確定を取り消しても、消したつながりは戻らない
        learning.undo("甲");
        assertFalse(learning.hasLinks());

        // また続けて使えば覚える
        learning.commit("こう", "甲", "甲", false, true, Collections.emptyList());
        learning.commit("おつ", "乙", "乙", false, true, Collections.emptyList());
        learning.breakChain();
        learning.commit("こう", "甲", "甲", false, true, Collections.emptyList());
        assertEquals(1, learning.continuations().size());
        assertEquals("乙", learning.continuations().get(0).text);
    }

    @Test public void forgetBarQuestionTextFormatsWords() {
        assertEquals("「二本」を学習から消しますか？",
                ForgetBar.questionText(Collections.singletonList("二本")));
        assertEquals("「わたし」「二本」を学習から消しますか？",
                ForgetBar.questionText(Arrays.asList("わたし", "二本")));
    }
}
