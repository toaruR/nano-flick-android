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
    static final Set<String> PARTICLES=new HashSet<>(Arrays.asList(
            "は","が","を","に","へ","と","で","も","の","や","から","まで","より"));
    /** 語の後ろに付く助詞。なし、長いものの順。 */
    private static final List<String> PARTICLE_TAILS=particleTails();

    private static List<String> particleTails() {
        List<String> sorted=new ArrayList<>(PARTICLES);
        sorted.sort((a,b) -> {
            int byLength=Integer.compare(b.length(),a.length());
            return byLength!=0 ? byLength : b.compareTo(a);
        });
        List<String> tails=new ArrayList<>(sorted.size()+1);
        tails.add("");
        tails.addAll(sorted);
        return Collections.unmodifiableList(tails);
    }

    static final class Word {
        final String reading,text,plain;
        final boolean chosen,sentence;
        final Word source;

        Word(String reading,String text,String plain,boolean chosen,boolean sentence) {
            this(reading,text,plain,chosen,sentence,null);
        }

        Word(String reading,String text,String plain,boolean chosen,boolean sentence,Word source) {
            this.reading=reading;
            this.text=text;
            this.plain=plain;
            this.chosen=chosen;
            this.sentence=sentence;
            this.source=source;
        }

        Word origin() { return source==null ? this : source; }

        boolean sameEntry(Word other) {
            return other!=null && reading.equals(other.reading) && text.equals(other.text);
        }
    }

    static final class Replacement {
        final String text;
        final List<Word> used;

        Replacement(String text,List<Word> used) {
            this.text=text;
            this.used=used;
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

    /** テスト用のメモリ内インスタンス。 */
    Learning() {
        saved=null;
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
        if (saved==null) return;
        JSONArray entries=new JSONArray(), following=new JSONArray();
        for (Word word:words) entries.put(json(word));
        for (Link link:links) following.put(new JSONArray().put(link.before).put(json(link.next)).put(link.count));
        saved.edit().putString("words",entries.toString()).putString("links",following.toString()).apply();
    }

    boolean isEmpty() { return words.isEmpty(); }
    boolean hasLinks() { return !links.isEmpty(); }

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

    /** 長押しで選んだ候補の元になった語を忘れる。 */
    void forget(List<Word> forgotten) {
        if (forgotten.isEmpty()) return;
        boolean removed=words.removeIf(entry -> {
            for (Word target:forgotten) if (entry.sameEntry(target)) return true;
            return false;
        });
        if (removed) {
            generation++;
            save();
        }
    }

    /** 今出している続きを忘れる。⌫ で直前の確定を取り消しても戻らず、次に続けて使えばまた覚える。 */
    void forgetContinuation(String text) {
        boolean removed=removeContinuationLinks(links,text);
        for (Commit commit:recent) removeContinuationLinks(commit.previousLinks,text);
        if (removed) save();
    }

    private boolean removeContinuationLinks(List<Link> target,String text) {
        return target.removeIf(link -> link.next.text.equals(text) && (
                link.next.sentence ? !lastSentence.isEmpty() && link.before.equals(lastSentence)
                                   : !lastPhrase.isEmpty() && link.before.equals(lastPhrase)));
    }

    void forget(LearnedCandidate candidate) {
        if (candidate==null) return;
        if (candidate.continuation) forgetContinuation(candidate.text);
        else forget(candidate.entries);
    }

    /** 覚えている中の、同じ語。 */
    List<Word> known(String reading,String text) {
        List<Word> found=new ArrayList<>();
        for (Word word:words) if (word.reading.equals(reading) && word.text.equals(text)) found.add(word);
        return found;
    }

    /** 予測や補正の元になった語。補正は覚えた語に助詞を付けていることがある。 */
    List<Word> knownWithParticle(Word entry) {
        if (entry==null) return Collections.emptyList();
        Word origin=entry.origin();
        for (String particle:PARTICLE_TAILS) {
            if (particle.isEmpty() ||
                    origin.reading.endsWith(particle) && origin.text.endsWith(particle)) {
                String r=origin.reading.substring(0,origin.reading.length()-particle.length());
                String t=origin.text.substring(0,origin.text.length()-particle.length());
                List<Word> found=known(r,t);
                if (!found.isEmpty()) return found;
            }
        }
        return Collections.emptyList();
    }

    /** 変換候補が学習から出たものなら、その元。 */
    LearnedCandidate learnedConversion(String reading,String text,String firstRaw) {
        List<Word> found=new ArrayList<>(known(reading,text));
        if (firstRaw!=null && !firstRaw.isEmpty()) {
            Replacement kept=replacing(firstRaw,reading,true);
            Replacement replaced=replacing(kept.text,reading,false);
            List<Word> used=Collections.emptyList();
            if (text.equals(kept.text)) used=kept.used;
            else if (text.equals(replaced.text)) {
                used=new ArrayList<>(kept.used.size()+replaced.used.size());
                used.addAll(kept.used);
                used.addAll(replaced.used);
            }
            for (Word entry:used) {
                boolean present=false;
                for (Word existing:found) if (existing.sameEntry(entry)) { present=true; break; }
                if (!present) found.add(entry);
            }
        }
        return found.isEmpty() ? null : LearnedCandidate.words(text,found);
    }

    /** 文節の候補が学習から出たものなら、その元。 */
    LearnedCandidate learnedClause(String reading,String text) {
        List<Word> found=known(reading,text);
        return found.isEmpty() ? null : LearnedCandidate.words(text,found);
    }

    /** 予測や補正候補が学習から出たものなら、その元。 */
    LearnedCandidate learnedWord(String text,Word entry) {
        List<Word> found=knownWithParticle(entry);
        return found.isEmpty() ? null : LearnedCandidate.words(text,found);
    }

    /** 確定後の続き候補が現在表示中なら、その元。 */
    LearnedCandidate learnedContinuation(String text) {
        for (Word next:continuations()) if (next.text.equals(text)) return LearnedCandidate.continuation(text);
        return null;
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
        // 「@」で始まるものはドメインだけで、useDomains で覚える
        if (!valid(word.reading,word.text) || word.reading.startsWith("@")) return;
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
        trim();
    }

    private void trim() {
        int[] remaining={1000,500,300};
        for (int i=words.size()-1;i>=0;i--) {
            Word entry=words.get(i);
            if (remaining[entry.chosen ? 0 : entry.sentence ? 2 : 1]--<=0) words.remove(i);
        }
    }

    Word choice(String reading) {
        for (int i=words.size()-1;i>=0;i--) {
            Word word=words.get(i);
            if (word.chosen && word.reading.equals(reading)) return word;
        }
        return null;
    }

    List<String> apply(String reading,List<String> ranked) {
        if (ranked.isEmpty()) return Collections.emptyList();
        LinkedHashSet<String> choices=new LinkedHashSet<>();
        Word chosen=choice(reading);
        if (chosen!=null) choices.add(chosen.text);
        Replacement kept=replacing(ranked.get(0),reading,true);
        choices.add(kept.text);
        Replacement alternate=replacing(kept.text,reading,false);
        choices.add(alternate.text);
        // 残りの候補には、かなに直す前の表記も残す。
        choices.addAll(ranked);
        return new ArrayList<>(choices);
    }

    /** 文の中の語を覚えた表記に替え、替えるのに使った語と一緒に返す。 */
    Replacement replacing(String text,String reading,boolean onlyKana) {
        List<Word> used=new ArrayList<>();
        String current=text;
        for (Word old:words) {
            if (!old.chosen || onlyKana!=kana(old.text)) continue;
            String next=replace(old,current,reading);
            if (!next.equals(current)) {
                current=next;
                used.add(old);
            }
        }
        return new Replacement(current,used);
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
            if (word.reading.startsWith("@") || typed.length()<(word.sentence ? 3 : 1) || typed.length()>word.reading.length() ||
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
        return match(typed,0,typed.length(),reading);
    }

    private static int match(String typed,int start,int length,String reading) {
        if (length==0 || length>reading.length()) return 0;
        int omitted=ReadingCorrections.omissions(typed,start,length,reading);
        if (omitted<0) return 0;
        return omitted>0 ? 2 : length<reading.length() ? 1 : 0;
    }

    List<Word> wholeCorrections(String typed) {
        List<Word> found=new ArrayList<>();
        for (Word word:matches(typed)) {
            if (word.reading.length()==typed.length()) found.add(word);
        }
        return found;
    }

    /** 文中の語は、印を付けずに読みを打ち終えたときだけ直す。 */
    List<ReadingCorrections.ClauseMatch> clauseCorrectionMatches(String typed) {
        List<ReadingCorrections.ClauseMatch> found=new ArrayList<>();
        if (typed.length()<3 || typed.length()>80) return found;
        for (int i=words.size()-1;i>=0;i--) {
            Word word=words.get(i);
            int length=word.reading.length();
            if (word.sentence || length<2 || length>=typed.length() ||
                    kana(word.text) && word.text.length()<3) continue;
            char first=word.reading.charAt(0), base=Engine.baseKana(first);
            for (int start=0;start+length<=typed.length();start++) {
                char key=typed.charAt(start);
                if ((key==first || key==base) && match(typed,start,length,word.reading)==2)
                    found.add(new ReadingCorrections.ClauseMatch(start,start+length,word));
            }
        }
        return found;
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
                    shown.substring(0,at+1)+word.text,word.plain,false,word.sentence,word.origin()));
            break;
        }
        return found;
    }

    /** 確定した文字の中のメールアドレスのドメインを、「@」から後ろだけで覚える。context は読みの前にある文字。 */
    void useDomains(String reading,String text,String context) {
        boolean added=false;
        for (String found:MailDomain.domains(reading,context)) {
            if (!text.contains(found) || found.length()>MAX_READING+1) continue;
            String domain=found.toLowerCase(Locale.ROOT);
            words.removeIf(old -> old.reading.equals(domain));
            words.add(new Word(domain,domain,domain,false,false));
            added=true;
        }
        if (!added) return;
        trim();
        save();
    }

    /** 名前に続く「@」の後ろに補うドメイン。新しい順。 */
    private List<Word> domainPredictions(String reading,String shown,String context) {
        List<Word> found=new ArrayList<>();
        String typed=MailDomain.typing(reading,context);
        if (typed==null || !shown.endsWith(typed)) return found;
        String prefix=typed.toLowerCase(Locale.ROOT);
        for (int i=words.size()-1;i>=0 && found.size()<3;i--) {
            Word word=words.get(i);
            // 前の版が文節として覚えた「@taro」などは出さない
            if (!word.reading.startsWith(prefix) || word.text.equals(typed) || !word.reading.equals(word.text) ||
                    !MailDomain.domains(word.text,"a").contains(word.text)) continue;
            found.add(new Word(reading.substring(0,reading.length()-typed.length())+word.reading,
                    shown.substring(0,shown.length()-typed.length())+word.text,word.plain,false,false,word));
        }
        return found;
    }

    List<Word> predictions(String reading,String shown) { return predictions(reading,shown,""); }

    /** 名前に続く「@」の後ろでは、覚えたドメインも返す。context は読みの前にある文字。 */
    List<Word> predictions(String reading,String shown,String context) {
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
        for (Word word:domainPredictions(reading,shown,context)) if (seen.add(word.text)) result.add(word);
        return result;
    }

    Commit commit(String reading,String text,String plain,boolean chosen,boolean continuation,List<Word> parts) {
        // アドレスの途中で切ったものは、覚えても使えない
        if (MailDomain.isPlainAddress(reading)) parts=Collections.emptyList();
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
        if (stamp!=generation || commit!=null && commit.undone || MailDomain.isPlainAddress(reading)) return;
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
