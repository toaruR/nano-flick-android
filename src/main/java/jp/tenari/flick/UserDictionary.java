package jp.tenari.flick;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.Normalizer;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;

/** 登録語は学習履歴と別に保存し、設定とキーボードで共有する。 */
final class UserDictionary {
    static final String READING_FIELD = "jp.tenari.flick.dictionaryReading";
    static final int LIMIT = 1000, MAX_TEXT = 200;

    static final class Word {
        final String reading, text;

        private Word(String reading, String text) {
            this.reading = reading;
            this.text = text;
        }

        static Word create(String reading, String text) {
            String kana = Normalizer.normalize(reading.trim(), Normalizer.Form.NFKC);
            StringBuilder hiragana = new StringBuilder(kana.length());
            for (char c : kana.toCharArray()) {
                hiragana.append(c >= 'ァ' && c <= 'ヶ' ? (char)(c - 'ァ' + 'ぁ') : c);
            }
            reading = hiragana.toString();
            text = text.trim();
            if (reading.isEmpty() || reading.length() > Learning.MAX_READING || reading.startsWith("ー") ||
                    !reading.chars().allMatch(c -> c >= 'ぁ' && c <= 'ゖ' || c == 'ー') ||
                    text.isEmpty() || text.codePointCount(0, text.length()) > MAX_TEXT) return null;
            return new Word(reading, text);
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Word)) return false;
            Word word = (Word)other;
            return reading.equals(word.reading) && text.equals(word.text);
        }

        @Override public int hashCode() { return Objects.hash(reading, text); }
    }

    private final SharedPreferences store;
    private final List<Word> words = new ArrayList<>();

    /** テスト用のメモリ内インスタンス。 */
    UserDictionary() {
        store = null;
    }

    UserDictionary(Context context) {
        store = context.getSharedPreferences("user_dictionary", Context.MODE_PRIVATE);
        try {
            JSONArray saved = new JSONArray(store.getString("words", "[]"));
            for (int i = 0; i < saved.length() && words.size() < LIMIT; i++) {
                JSONArray row = saved.optJSONArray(i);
                if (row == null) continue;
                Word word = Word.create(row.optString(0), row.optString(1));
                if (word != null && !words.contains(word)) words.add(word);
            }
        } catch (JSONException ignored) {
            // JSON が読めない場合は空の辞書を使う。
        }
    }

    List<Word> words() { return Collections.unmodifiableList(words); }

    boolean put(Word word, Word previous) {
        if (previous == null && !words.contains(word) && words.size() >= LIMIT) return false;
        words.remove(previous);
        words.remove(word);
        words.add(word);
        words.sort(Comparator.comparing((Word item) -> item.reading).thenComparing(item -> item.text));
        save();
        return true;
    }

    void remove(Word word) {
        if (words.remove(word)) save();
    }

    private void save() {
        if (store == null) return;
        JSONArray json = new JSONArray();
        for (Word word : words) json.put(new JSONArray().put(word.reading).put(word.text));
        store.edit().putString("words", json.toString()).apply();
    }

    List<String> ranked(String reading, List<String> candidates) {
        LinkedHashSet<String> ranked = new LinkedHashSet<>();
        ranked.add(candidates.get(0));
        for (Word word : words) if (word.reading.equals(reading)) ranked.add(word.text);
        ranked.addAll(candidates);
        return new ArrayList<>(ranked);
    }

    int predictionPosition(String reading, List<String> candidates) {
        int index = 1;
        for (Word word : words) {
            if (word.reading.equals(reading) && !word.text.equals(candidates.get(0))) index++;
        }
        return index;
    }

    List<Learning.Word> predictions(String reading, String converted, Collection<String> candidates) {
        List<Learning.Word> predictions = new ArrayList<>();
        Set<String> seen = new HashSet<>(candidates);
        for (Learning.Word word : Learning.searchPredictions(reading, converted, this::matches)) {
            if (seen.add(word.text)) predictions.add(word);
            if (predictions.size() == 3) break;
        }
        return predictions;
    }

    private List<Learning.Word> matches(String typed, boolean tail) {
        List<Learning.Word> matches = new ArrayList<>();
        if (typed.length() < 2) return matches;
        for (Word word : words) {
            if (word.reading.startsWith(typed) && (tail || !word.reading.equals(typed)))
                matches.add(new Learning.Word(word.reading, word.text, word.text, true, false));
        }
        return matches;
    }
}
