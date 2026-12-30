package jp.tenari.flick;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

/** 確定した読みと表記だけを保存し、明示的な選択と予測に使った語を分ける。 */
final class Learning {
    static final int MAX_READING=24;
    private static final String MARKS="、。！？…\n";
    private static final String BOUNDARIES="はがをにへとでものやか「」 　"+MARKS;
    private static final Set<String> PARTICLES=new HashSet<>(Arrays.asList(
            "は","が","を","に","へ","と","で","も","の","や","から","まで","より"));

    static final class Word {
        final String reading,text,plain;
        final boolean chosen,sentence;

        Word(String reading,String text,String plain,boolean chosen,boolean sentence) {
            this.reading=reading;
            this.text=text;
            this.plain=plain;
            this.chosen=chosen;
            this.sentence=sentence;
        }
    }

    private static final class Link {
        final String before;
        final Word next;
        final int count;

        Link(String before,Word next,int count) {
            this.before=before;
            this.next=next;
            this.count=count;
        }
    }

    static final class Commit {
        final Word whole;
        final List<Link> previousLinks;
        final String previousSentence,previousPhrase;
        boolean undone;

        Commit(Word whole,List<Link> previousLinks,String previousSentence,String previousPhrase) {
            this.whole=whole;
            this.previousLinks=previousLinks;
            this.previousSentence=previousSentence;
            this.previousPhrase=previousPhrase;
        }
    }

    private static Learning instance;
    private final SharedPreferences saved;
    private final List<Word> words=new ArrayList<>();
    private final List<Link> links=new ArrayList<>();
    private final ArrayDeque<Commit> recent=new ArrayDeque<>();
    private String lastSentence="", lastPhrase="";
    private int generation;

    static Learning get(Context context) {
        if (instance==null) instance=new Learning(context.getApplicationContext());
        return instance;
    }

    private Learning(Context context) {
        saved=context.getSharedPreferences("conversion_history",0);
        if (!saved.contains("words")) {
            SharedPreferences legacy=context.getSharedPreferences("learned",0);
            for (Map.Entry<String,?> old:legacy.getAll().entrySet()) {
                if (old.getValue() instanceof String && valid(old.getKey(),(String)old.getValue()))
                    words.add(new Word(old.getKey(),(String)old.getValue(),(String)old.getValue(),true,old.getKey().length()>8));
            }
            save();
            legacy.edit().clear().apply();
        } else try {
            JSONArray stored=new JSONArray(saved.getString("words","[]"));
            for (int i=0;i<stored.length();i++) words.add(readWord(stored.getJSONArray(i)));
            JSONArray following=new JSONArray(saved.getString("links","[]"));
            for (int i=0;i<following.length();i++) {
                JSONArray row=following.getJSONArray(i);
                links.add(new Link(row.getString(0),readWord(row.getJSONArray(1)),row.getInt(2)));
            }
        } catch (JSONException e) {
            words.clear();
            links.clear();
        }
    }

    private static Word readWord(JSONArray item) throws JSONException {
        return new Word(item.getString(0),item.getString(1),item.getString(2),item.getBoolean(3),item.getBoolean(4));
    }

    private static JSONArray json(Word word) {
        return new JSONArray().put(word.reading).put(word.text).put(word.plain).put(word.chosen).put(word.sentence);
    }

    private void save() {
        JSONArray entries=new JSONArray(), following=new JSONArray();
        for (Word word:words) entries.put(json(word));
        for (Link link:links) following.put(new JSONArray().put(link.before).put(json(link.next)).put(link.count));
        saved.edit().putString("words",entries.toString()).putString("links",following.toString()).apply();
    }

    void clear() {
        generation++;
        words.clear();
        links.clear();
        breakChain();
        save();
    }

    int generation() { return generation; }

    void forget(UserDictionary.Word entry) {
        generation++;
        words.removeIf(word -> word.reading.equals(entry.reading) && word.text.equals(entry.text));
        links.removeIf(link -> link.next.reading.equals(entry.reading) && link.next.text.equals(entry.text));
        breakChain();
        save();
    }

    private static boolean valid(String reading,String text) {
        return !reading.isEmpty() && reading.length()<=MAX_READING && !text.isEmpty();
    }

    static String withoutMarks(String text) {
        int end=text.length();
        while (end>0 && MARKS.indexOf(text.charAt(end-1))>=0) end--;
        return text.substring(0,end);
    }

    private static boolean kana(String text) {
        return text.chars().allMatch(c -> c>='ぁ' && c<='ゖ' || c>='ァ' && c<='ー' || MARKS.indexOf(c)>=0);
    }

    private void remember(Word word) {
        if (!valid(word.reading,word.text)) return;
        if (word.chosen) {
            Word picked=word;
            words.removeIf(old -> old.reading.equals(picked.reading) ||
                    old.chosen && !replace(old,picked.text,picked.reading).equals(picked.text));
        } else {
            if (word.reading.length()<=(word.sentence ? 3 : 1) || kana(word.text) && word.text.length()<3) return;
            for (Iterator<Word> iterator=words.iterator();iterator.hasNext();) {
                Word old=iterator.next();
                if (old.reading.equals(word.reading) && old.text.equals(word.text)) {
                    iterator.remove();
                    if (old.chosen) word=new Word(old.reading,old.text,old.plain,true,word.sentence);
                    break;
                }
            }
        }
        words.add(word);
        int[] remaining={1000,500,300};
        for (int i=words.size()-1;i>=0;i--) {
            Word entry=words.get(i);
            if (remaining[entry.chosen ? 0 : entry.sentence ? 2 : 1]--<=0) words.remove(i);
        }
    }

    private Word choice(String reading) {
        for (int i=words.size()-1;i>=0;i--) {
            Word word=words.get(i);
            if (word.chosen && word.reading.equals(reading)) return word;
        }
        return null;
    }

    List<String> apply(String reading,List<String> ranked) {
        LinkedHashSet<String> choices=new LinkedHashSet<>();
        Word chosen=choice(reading);
        if (chosen!=null) choices.add(chosen.text);
        String first=ranked.get(0), withKana=first;
        for (Word old:words) if (old.chosen && kana(old.text)) withKana=replace(old,withKana,reading);
        choices.add(withKana);
        String alternate=withKana;
        for (Word old:words) if (old.chosen && !kana(old.text)) alternate=replace(old,alternate,reading);
        choices.add(alternate);
        // 残りの候補には、かなに直す前の表記も残す。
        choices.addAll(ranked);
        return new ArrayList<>(choices);
    }

    private static int onlyPlace(String part,String text) {
        if (part.isEmpty()) return -1;
        int at=text.indexOf(part);
        return at>=0 && text.indexOf(part,at+part.length())<0 ? at : -1;
    }

    private static String replace(Word old,String text,String reading) {
        if (old.reading.length()<2 || old.plain.equals(old.text) ||
                kana(old.plain) && old.plain.length()<=2 || onlyPlace(old.reading,reading)<0) return text;
        int at=onlyPlace(old.plain,text);
        if (at<0 || at>0 && BOUNDARIES.indexOf(text.charAt(at-1))<0) return text;
        int end=at+old.plain.length();
        if (end<text.length() && Character.isIdeographic(text.codePointAt(end))) return text;
        return text.substring(0,at)+old.text+text.substring(end);
    }

    private List<Word> matches(String typed) {
        List<Word> exact=new ArrayList<>(), loose=new ArrayList<>();
        for (int i=words.size()-1;i>=0;i--) {
            Word word=words.get(i);
            if (typed.length()<(word.sentence ? 3 : 1) || typed.length()>word.reading.length() ||
                    kana(word.text) && word.text.length()<3) continue;
            int match=match(typed,word.reading);
            if (match==1) exact.add(word);
            if (match==2) loose.add(word);
        }
        exact.addAll(loose);
        return exact;
    }

    /** 完全一致する読みは通常の変換に任せる。打った字を勝手に濁点なしにはしない。 */
    static int match(String typed,String reading) {
        if (typed.isEmpty() || typed.length()>reading.length()) return 0;
        boolean loose=false;
        for (int i=0;i<typed.length();i++) {
            char key=typed.charAt(i), wanted=reading.charAt(i);
            if (key==wanted) continue;
            if (key!=Engine.baseKana(wanted)) return 0;
            loose=true;
        }
        return loose ? 2 : typed.length()<reading.length() ? 1 : 0;
    }

    static List<Word> searchPredictions(String reading, String shown,
            java.util.function.BiFunction<String,Boolean,List<Word>> matches) {
        List<Word> found=matches.apply(reading,false);
        for (int i=reading.length()-1;i>=0;i--) {
            String mark=reading.substring(i,i+1);
            if (!BOUNDARIES.contains(mark) || onlyPlace(mark,reading)<0) continue;
            int at=onlyPlace(mark,shown);
            if (at<0) continue;
            List<Word> rest=matches.apply(reading.substring(i+1),true);
            if (rest.isEmpty()) continue;
            for (Word word:rest) found.add(new Word(reading.substring(0,i+1)+word.reading,
                    shown.substring(0,at+1)+word.text,word.plain,false,word.sentence));
            break;
        }
        return found;
    }

    List<Word> predictions(String reading,String shown) {
        List<Word> found=searchPredictions(reading,shown,(typed,tail) -> matches(typed));
        Set<String> seen=new HashSet<>();
        List<Word> result=new ArrayList<>();
        for (boolean sentence:new boolean[]{false,true}) {
            int count=0;
            for (Word word:found) if (word.sentence==sentence && seen.add(word.text)) {
                result.add(word);
                if (++count==(sentence ? 2 : 3)) break;
            }
        }
        return result;
    }

    Commit commit(String reading,String text,String plain,boolean chosen,boolean continuation,List<Word> parts) {
        Word whole=new Word(withoutMarks(reading),withoutMarks(text),plain,chosen,reading.length()>8);
        if (chosen) {
            Word old=choice(reading);
            remember(new Word(reading,text,old==null ? plain : old.plain,true,whole.sentence));
        } else remember(whole);
        for (Word part:parts) if (part.chosen) remember(part);
        Commit commit=null;
        if (continuation) {
            commit=new Commit(whole,new ArrayList<>(links),lastSentence,lastPhrase);
            recent.addLast(commit);
            if (recent.size()>12) recent.removeFirst();
            if (valid(whole.reading,whole.text)) {
                if (!lastSentence.isEmpty()) addLink(lastSentence,whole,true);
                lastSentence=whole.text;
            } else lastSentence="";
        } else breakChain();
        useParts(whole,parts,commit);
        return commit;
    }

    void addParts(String reading,String text,List<Word> parts,Commit commit,int stamp) {
        if (stamp!=generation || commit!=null && commit.undone) return;
        useParts(new Word(reading,text,text,false,reading.length()>8),parts,commit);
    }

    private void useParts(Word whole,List<Word> parts,Commit commit) {
        boolean matched=!parts.isEmpty() && withoutMarks(whole.text).equals(withoutMarks(join(parts)));
        List<Word> phrases=new ArrayList<>();
        if (matched) {
            String previous="";
            for (Word part:parts) {
                remember(part);
                boolean mark=withoutMarks(part.text).isEmpty();
                boolean startsPhrase=!mark && !PARTICLES.contains(part.text) &&
                        (PARTICLES.contains(previous) || !kana(part.text) && kana(previous));
                if (phrases.isEmpty() || startsPhrase) phrases.add(part);
                else {
                    Word last=phrases.remove(phrases.size()-1);
                    phrases.add(new Word(last.reading+part.reading,last.text+part.text,"",false,false));
                }
                previous=part.text;
            }
            for (Word phrase:phrases) remember(phrase);
            if (parts.size()>1)
                remember(new Word(whole.reading,whole.text,whole.plain,false,phrases.size()>1));
        }
        if (commit!=null && recent.peekLast()==commit && !phrases.isEmpty()) {
            lastPhrase=commit.previousPhrase;
            for (Word phrase:phrases) {
                Word trimmed=new Word(withoutMarks(phrase.reading),withoutMarks(phrase.text),"",false,false);
                if (!lastPhrase.isEmpty()) addLink(lastPhrase,trimmed,false);
                lastPhrase=valid(trimmed.reading,trimmed.text) ? trimmed.text : "";
            }
        } else if (commit!=null && recent.peekLast()==commit) lastPhrase="";
        save();
    }

    private static String join(List<Word> parts) {
        StringBuilder text=new StringBuilder();
        for (Word word:parts) text.append(word.text);
        return text.toString();
    }

    private void addLink(String before,Word next,boolean sentence) {
        if (!valid(next.reading,next.text) || before.equals(next.text) || kana(next.text) && next.text.length()<3) return;
        int count=0;
        for (Iterator<Link> iterator=links.iterator();iterator.hasNext();) {
            Link old=iterator.next();
            if (old.next.sentence==sentence && old.before.equals(before) && old.next.text.equals(next.text)) {
                count=old.count;
                iterator.remove();
                break;
            }
        }
        links.add(new Link(before,new Word(next.reading,next.text,next.text,false,sentence),Math.min(30,count+1)));
        int remaining=sentence ? 300 : 500;
        for (int i=links.size()-1;i>=0;i--) {
            if (links.get(i).next.sentence==sentence && remaining--<=0) links.remove(i);
        }
    }

    List<Word> continuations() {
        List<Link> found=new ArrayList<>();
        for (int i=links.size()-1;i>=0;i--) {
            Link link=links.get(i);
            if (link.before.equals(link.next.sentence ? lastSentence : lastPhrase)) found.add(link);
        }
        found.sort(Comparator.comparingInt((Link link) -> link.count).reversed());
        Set<String> seen=new HashSet<>();
        List<Word> result=new ArrayList<>();
        for (boolean sentence:new boolean[]{true,false}) {
            int count=0;
            for (Link link:found) if (link.next.sentence==sentence && seen.add(link.next.text)) {
                result.add(link.next);
                if (++count==(sentence ? 2 : 3)) break;
            }
        }
        return result;
    }

    void breakChain() {
        recent.clear();
        lastSentence=lastPhrase="";
    }

    void checkCursor(String before) {
        if (!lastSentence.isEmpty() && !withoutMarks(before).endsWith(lastSentence)) breakChain();
    }

    void undo(String before) {
        Commit commit=recent.peekLast();
        if (commit==null || !before.endsWith(commit.whole.text) || commit.whole.text.isEmpty()) return;
        recent.removeLast();
        commit.undone=true;
        links.clear();
        links.addAll(commit.previousLinks);
        lastSentence=commit.previousSentence;
        lastPhrase=commit.previousPhrase;
        save();
    }
}
