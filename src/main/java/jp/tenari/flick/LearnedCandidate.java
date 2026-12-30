package jp.tenari.flick;

import java.util.*;

/** 学習から出た候補。長押しで学習から消すときに使う。 */
final class LearnedCandidate {
    final String text;
    final List<Learning.Word> entries;
    final boolean continuation;

    private LearnedCandidate(String text, List<Learning.Word> entries, boolean continuation) {
        this.text = text;
        this.entries = entries;
        this.continuation = continuation;
    }

    static LearnedCandidate words(String text, List<Learning.Word> entries) {
        return new LearnedCandidate(text, Collections.unmodifiableList(new ArrayList<>(entries)), false);
    }

    static LearnedCandidate continuation(String text) {
        return new LearnedCandidate(text, Collections.emptyList(), true);
    }

    /** 忘れる語。候補が「これは学習文字列」でも、覚えているのは「学習文字列」だけのことがある。 */
    List<String> words() {
        if (continuation) return Collections.singletonList(text);
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (Learning.Word entry : entries) names.add(entry.text);
        return new ArrayList<>(names);
    }
}
