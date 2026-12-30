package jp.tenari.flick;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Engine {
    static final String[][] KEYS = {
        {"あいうえお","かきくけこ","さしすせそ","たちつてと","なにぬねの","はひふへほ",
         "まみむめも","や「ゆ」よ","らりるれろ","","わをんー〜","、。？！…"},
        {"@#/&_","abc","def","ghi","jkl","mno","pqrs","tuv","wxyz","","'\"():",".,?!-"},
        {"1☆♪→","2¥$€","3%°#","4○*・","5+×÷","6<=>","7「」:","8〒々〆","9^|\\","()[]","0〜…",".,-/"}
    };
    private static final String[] CYCLES = ("あぁ いぃ うぅゔ えぇ おぉ かが きぎ くぐ けげ こご " +
        "さざ しじ すず せぜ そぞ ただ ちぢ つっづ てで とど はばぱ ひびぴ ふぶぷ へべぺ ほぼぽ やゃ ゆゅ よょ").split(" ");

    static char baseKana(char wanted) {
        for (String cycle:CYCLES) if (cycle.indexOf(wanted)>=0) return cycle.charAt(0);
        return wanted;
    }

    static int direction(float x, float y, float threshold) {
        if (Math.hypot(x,y) < threshold) return 0;
        if (Math.abs(x) > Math.abs(y)) return x < 0 ? 1 : 3;
        return y < 0 ? 2 : 4;
    }

    /** ⌫ を滑らせて 1 文字目を選ぶまでの幅 (dp)。タップのぶれと区別する。 */
    static final float ERASE_SLACK=20;

    /** 1 文字分の幅 (dp)。⌫ を左寄りに置いていると、選べる数を保つために狭くする。 */
    static float eraseStep(float start) { return Math.min(12,Math.max(5,(start-ERASE_SLACK)/25)); }

    /** start で触れた指が x にあるときに消す文字数 (dp)。右へ戻せば減る。 */
    static int eraseCount(float start,float x) {
        float distance=start-x-ERASE_SLACK;
        return distance<0 ? 0 : (int)(distance/eraseStep(start))+1;
    }

    /** 末尾から count 文字の始まり。絵文字などの途中では切らない。 */
    static int eraseStart(String text,int count) {
        java.text.BreakIterator it=java.text.BreakIterator.getCharacterInstance(Locale.ROOT);
        it.setText(text);
        int at=it.last();
        while (count-->0 && at>0) at=it.previous();
        return at;
    }

    final StringBuilder reading = new StringBuilder();
    int cursor;
    void insert(char c) { reading.insert(cursor++, c); }
    void delete() { if (cursor > 0) reading.deleteCharAt(--cursor); }
    void clear() { reading.setLength(0); cursor = 0; }
    void modify() {
        if (cursor == 0) return;
        reading.setCharAt(cursor-1, modified(reading.charAt(cursor-1),0));
    }

    static char modified(char kana, int direction) {
        if (direction != 0 && direction != 1 && direction != 3) return kana;
        for (String cycle : CYCLES) {
            int i = cycle.indexOf(kana);
            if (i < 0) continue;
            if (direction == 0) return cycle.charAt((i+1)%cycle.length());
            String marked = direction == 3 ? "ぱぴぷぺぽ" : "ゔがぎぐげござじずぜぞだぢづでどばびぶべぼ";
            for (char c : cycle.toCharArray()) if (marked.indexOf(c) >= 0) return c;
            break;
        }
        return kana;
    }

    /** 直前のかなに濁点か半濁点を付ける。付かない字はそのまま。 */
    void mark(boolean handakuten) {
        if (cursor > 0) reading.setCharAt(cursor-1, modified(reading.charAt(cursor-1),handakuten ? 3 : 1));
    }

    private final ByteBuffer data;
    Engine(ByteBuffer data) { this.data = data; }

    List<String> lookup(String key) {
        int low = 0, high = data.getInt(0);
        while (low < high) {
            int mid = (low + high) >>> 1;
            int start = data.getInt(4*(mid+1)), end = data.getInt(4*(mid+2));
            byte[] bytes = new byte[end-start];
            data.position(start);
            data.get(bytes);
            String record = new String(bytes, StandardCharsets.UTF_8);
            int tab = record.indexOf('\t');
            int cmp = key.compareTo(record.substring(0,tab));
            if (cmp == 0) return Arrays.asList(record.substring(tab+1).split("\t"));
            if (cmp < 0) high = mid;
            else low = mid+1;
        }
        return Collections.emptyList();
    }

    List<String> candidates(String key, Map<String,?> memory) {
        LinkedHashSet<String> items = new LinkedHashSet<>();
        if (memory.containsKey(key)) items.add((String)memory.get(key));
        List<String> found = lookup(key);
        if (key.length()>1 && !found.isEmpty()) items.add(found.get(0));
        items.add(key);
        StringBuilder kata = new StringBuilder();
        for (char c : key.toCharArray()) kata.append((char)(c >= 'ぁ' && c <= 'ゖ' ? c+96 : c));
        items.add(kata.toString());
        items.addAll(found);
        return new ArrayList<>(items);
    }

    static List<String> merge(String key,Map<String,?> memory,String[] ai,List<String> fallback) {
        LinkedHashSet<String> items=new LinkedHashSet<>();
        if (memory.containsKey(key)) items.add((String)memory.get(key));
        if (key.length()==1) items.add(key);
        for (String text:ai) if (!text.isEmpty()) items.add(text);
        items.addAll(fallback);
        return new ArrayList<>(items);
    }
}
