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
    private final List<Alternate> alternates = new ArrayList<>();
    int cursor;

    private static final class Alternate {
        final char kana;
        final float weight;

        Alternate(char kana,float weight) {
            this.kana=kana;
            this.weight=weight;
        }
    }

    void insert(char c) { insert(c,'\0',0); }

    void insert(char c,char neighbor,float weight) {
        alternates.add(cursor,weight>0 && neighbor!=c ? new Alternate(neighbor,weight) : null);
        reading.insert(cursor++,c);
    }

    void delete() {
        if (cursor==0) return;
        reading.deleteCharAt(--cursor);
        alternates.remove(cursor);
    }

    void clear() {
        reading.setLength(0);
        alternates.clear();
        cursor=0;
    }

    List<String> alternateReadings() {
        List<Integer> positions=new ArrayList<>();
        for (int i=0;i<alternates.size();i++) if (alternates.get(i)!=null) positions.add(i);
        positions.sort((a,b) -> Float.compare(alternates.get(b).weight,alternates.get(a).weight));
        List<String> result=new ArrayList<>();
        for (int i=0;i<Math.min(3,positions.size());i++) {
            int at=positions.get(i);
            StringBuilder alternative=new StringBuilder(reading);
            alternative.setCharAt(at,alternates.get(at).kana);
            result.add(alternative.toString());
        }
        return result;
    }
    void modify() {
        modifyBeforeCursor(0);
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
        modifyBeforeCursor(handakuten ? 3 : 1);
    }

    private void modifyBeforeCursor(int direction) {
        if (cursor==0) return;
        int at=cursor-1;
        char before=reading.charAt(at), after=modified(before,direction);
        if (before==after) return;
        reading.setCharAt(at,after);
        alternates.set(at,null);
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
        for (String text:keepLiterals(key,ai)) if (!text.isEmpty()) items.add(text);
        items.addAll(fallback);
        return new ArrayList<>(items);
    }

    private static boolean literal(char c) {
        return !(c>='ぁ' && c<='ゖ' || c=='ー' || "、。？！…".indexOf(c)>=0);
    }

    /** 読みに混ぜた英数字などを、打ったとおりに残す変換を先に並べる。なければ読みのままを先頭にする。 */
    static List<String> keepLiterals(String reading,String[] ai) {
        List<String> runs=new ArrayList<>();
        for (int start=0;start<reading.length();) {
            int end=start;
            while (end<reading.length() && literal(reading.charAt(end))) end++;
            if (end>start) runs.add(reading.substring(start,end));
            start=end+1;
        }
        if (runs.isEmpty()) return Arrays.asList(ai);
        List<String> kept=new ArrayList<>(), changed=new ArrayList<>();
        for (String text:ai) {
            int at=0;
            for (String run:runs) {
                int found=text.indexOf(run,at);
                at=found<0 ? -1 : found+run.length();
                if (at<0) break;
            }
            (at<0 ? changed : kept).add(text);
        }
        if (kept.isEmpty()) kept.add(reading);
        kept.addAll(changed);
        return kept;
    }
}
