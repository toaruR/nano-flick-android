package jp.tenari.flick;

import java.util.*;

/** 打った読みの訂正候補。かなの入力と先頭の変換はそのまま使う。 */
final class ReadingCorrections {
    private static final char SEPARATOR='\u001f';
    private static final int MIN_TAIL=3, MAX_TAILS=2;
    // 読みの訂正表を作るときの最長の長さ。
    private static final int MAX_WORD=12;
    private static final List<String> SUFFIXES=new ArrayList<>(Learning.PARTICLES);
    static { SUFFIXES.sort(Comparator.comparingInt(String::length).reversed()); }

    final List<Learning.Word> likely=new ArrayList<>(), others=new ArrayList<>();

    /** 付け忘れた印の数。打った印と辞書の印が違うときは不一致。 */
    static int omissions(String typed,int start,int length,String reading) {
        int omitted=0;
        for (int i=0;i<length;i++) {
            char key=typed.charAt(start+i), wanted=reading.charAt(i);
            if (key==wanted) continue;
            if (key!=Engine.baseKana(wanted)) return -1;
            omitted++;
        }
        return omitted;
    }

    private static List<Learning.Word> dictionaryMatches(Engine engine,String typed,String suffix) {
        StringBuilder base=new StringBuilder(typed.length());
        for (int i=0;i<typed.length();i++) base.append(Engine.baseKana(typed.charAt(i)));
        List<Learning.Word> found=new ArrayList<>();
        for (String row:engine.lookup("#base."+base)) {
            int split=row.indexOf(SEPARATOR);
            if (split!=typed.length()) continue;
            String reading=row.substring(0,split), text=row.substring(split+1);
            if (omissions(typed,0,typed.length(),reading)<=0) continue;
            if (!suffix.isEmpty() && !(reading.endsWith("っ") && text.endsWith("っ"))) continue;
            found.add(new Learning.Word(reading+suffix,text+suffix,text+suffix,false,false));
        }
        found.sort(Comparator.comparingInt(word -> omissions(typed,0,typed.length(),word.reading)));
        return found;
    }

    static ReadingCorrections forConversion(Engine engine,Learning learning,String typed,String converted) {
        ReadingCorrections existing=find(engine,typed,converted);
        ReadingCorrections result=new ReadingCorrections();
        result.likely.addAll(learning.wholeCorrections(typed));
        result.likely.addAll(existing.likely);

        List<Learning.Word> matches=dictionaryMatches(engine,typed,"");
        if (typed.length()>2 && (typed.endsWith("て") || typed.endsWith("た")))
            matches.addAll(dictionaryMatches(engine,typed.substring(0,typed.length()-1),typed.substring(typed.length()-1)));
        Set<String> seenReadings=new HashSet<>(), seenTexts=new HashSet<>();
        for (Learning.Word word:result.likely) seenTexts.add(word.text);
        for (Learning.Word word:existing.others) seenTexts.add(word.text);
        int count=0;
        for (Learning.Word word:matches) {
            if (!seenTexts.add(word.text) || !seenReadings.add(word.reading)) continue;
            result.likely.add(word);
            if (++count==3) break;
        }
        result.others.addAll(existing.others);
        return result;
    }

    static final class ClauseMatch {
        final int start,end;
        final Learning.Word word;
        final boolean weak;

        ClauseMatch(int start,int end,Learning.Word word) {
            this(start,end,word,false);
        }

        ClauseMatch(int start,int end,Learning.Word word,boolean weak) {
            this.start=start;
            this.end=end;
            this.word=word;
            this.weak=weak;
        }
    }

    static List<ClauseMatch> clauseMatches(Engine engine,String reading) {
        List<ClauseMatch> matches=new ArrayList<>();
        if (reading.length()<=MIN_TAIL || reading.length()>80) return matches;
        for (int start=0;start+MIN_TAIL<=reading.length();start++) {
            int last=Math.min(reading.length(),start+MAX_WORD);
            for (int end=last;end>=start+MIN_TAIL;end--) {
                if (start==0 && end==reading.length()) continue;
                String typed=reading.substring(start,end);
                ReadingCorrections rows=rows(engine,typed,"");
                for (Learning.Word word:rows.likely)
                    matches.add(new ClauseMatch(start,end,word));
                for (Learning.Word word:rows.others)
                    if (onlySmallKanaChanged(typed,word.reading)) matches.add(new ClauseMatch(start,end,word,true));
            }
        }
        return matches;
    }

    private static boolean onlySmallKanaChanged(String typed,String corrected) {
        if (typed.length()!=corrected.length()) return false;
        for (int i=0;i<typed.length();i++) {
            char c=corrected.charAt(i);
            if (typed.charAt(i)!=c && "ぁぃぅぇぉっゃゅょ".indexOf(c)<0) return false;
        }
        return true;
    }

    static ReadingCorrections inClauses(List<ClauseMatch> matches,String reading,String converted,String[] clauses) {
        ReadingCorrections found=new ReadingCorrections();
        if (clauses.length<4 || clauses.length%2!=0) return found;
        Map<Integer,Integer> offsets=new HashMap<>();
        offsets.put(0,0);
        int offset=0, position=0;
        for (int i=0;i<clauses.length;i+=2) {
            int length=Integer.parseInt(clauses[i]);
            String text=clauses[i+1];
            if (length<=0 || !converted.startsWith(text,position)) return found;
            offset+=length;
            position+=text.length();
            offsets.put(offset,position);
        }
        if (offset!=reading.length() || position!=converted.length()) return found;
        Set<String> seen=new HashSet<>();
        seen.add(converted);
        List<ClauseMatch> strong=new ArrayList<>(), aligned=new ArrayList<>();
        for (ClauseMatch match:matches) {
            if (!offsets.containsKey(match.start) || !offsets.containsKey(match.end)) continue;
            aligned.add(match);
            if (!match.weak) strong.add(match);
        }
        if (strong.isEmpty()) return found;
        aligned.sort(Comparator.comparing(match -> match.weak));
        List<ClauseMatch> combined=new ArrayList<>();
        for (ClauseMatch match:aligned) {
            if (combined.stream().noneMatch(part -> part.start<match.end && match.start<part.end))
                combined.add(match);
        }
        if (combined.size()>1) {
            combined.sort(Comparator.comparingInt(match -> match.start));
            found.addClauseCandidate(combined,strong.get(0),reading,converted,offsets,seen);
        }
        for (ClauseMatch match:strong) {
            found.addClauseCandidate(Collections.singletonList(match),match,reading,converted,offsets,seen);
            if (found.likely.size()==MAX_TAILS) break;
        }
        return found;
    }

    private void addClauseCandidate(List<ClauseMatch> parts,ClauseMatch origin,String reading,String converted,
            Map<Integer,Integer> offsets,Set<String> seen) {
        StringBuilder text=new StringBuilder(), corrected=new StringBuilder();
        int previous=0;
        for (ClauseMatch part:parts) {
            text.append(converted,offsets.get(previous),offsets.get(part.start)).append(part.word.text);
            corrected.append(reading,previous,part.start).append(part.word.reading);
            previous=part.end;
        }
        String candidate=text.append(converted,offsets.get(previous),converted.length()).toString();
        if (seen.add(candidate)) likely.add(new Learning.Word(
                corrected.append(reading,previous,reading.length()).toString(),
                candidate,candidate,false,true,origin.word.origin()));
    }

    static ReadingCorrections find(Engine engine,String reading,String converted) {
        ReadingCorrections exact=rows(engine,reading,"");
        if (!exact.likely.isEmpty() || !exact.others.isEmpty()) return exact;
        List<Learning.Word> found=tail(engine,reading);
        if (found.isEmpty()) {
            found=Learning.searchPredictions(reading,converted,
                    (typed,isTail) -> isTail ? tail(engine,typed) : new ArrayList<>());
        }
        exact.likely.addAll(found.subList(0,Math.min(MAX_TAILS,found.size())));
        return exact;
    }

    static ReadingCorrections forClause(Engine engine,String reading) {
        ReadingCorrections exact=rows(engine,reading,"");
        if (!exact.likely.isEmpty() || !exact.others.isEmpty()) return exact;
        for (String suffix:SUFFIXES) {
            int end=reading.length()-suffix.length();
            if (end<MIN_TAIL || !reading.endsWith(suffix)) continue;
            ReadingCorrections found=rows(engine,reading.substring(0,end),suffix);
            if (!found.likely.isEmpty() || !found.others.isEmpty()) return found;
        }
        return exact;
    }

    /** 文節の範囲が読み全体に戻ったときは、範囲を動かす前に出していた文中の補正も出す。 */
    static ReadingCorrections forWhole(Engine engine,String reading,String converted,List<Learning.Word> inClauses) {
        ReadingCorrections found=forClause(engine,reading);
        found.likely.addAll(find(engine,reading,converted).likely);
        found.likely.addAll(inClauses);
        return found;
    }

    private static ReadingCorrections rows(Engine engine,String typed,String suffix) {
        ReadingCorrections result=new ReadingCorrections();
        for (String row:engine.lookup("#reading."+typed)) {
            int first=row.indexOf(SEPARATOR), last=row.lastIndexOf(SEPARATOR);
            if (first<=0 || last<=first+1) continue;
            String reading=row.substring(0,first)+suffix, text=row.substring(first+1,last)+suffix;
            List<Learning.Word> list=row.endsWith("*") ? result.others : result.likely;
            list.add(new Learning.Word(reading,text,text,false,false));
        }
        return result;
    }

    private static List<Learning.Word> tail(Engine engine,String typed) {
        if (typed.length()<MIN_TAIL) return Collections.emptyList();
        List<Learning.Word> whole=rows(engine,typed,"").likely;
        if (!whole.isEmpty()) return whole;
        for (String suffix:SUFFIXES) {
            int end=typed.length()-suffix.length();
            if (end<MIN_TAIL || !typed.endsWith(suffix)) continue;
            List<Learning.Word> found=rows(engine,typed.substring(0,end),suffix).likely;
            if (!found.isEmpty()) return found;
        }
        return Collections.emptyList();
    }

    Map<String,Learning.Word> addTo(List<String> candidates,int likelyAt) {
        Map<String,Learning.Word> offered=new HashMap<>();
        Set<String> seen=new HashSet<>(candidates);
        add(likely,candidates,likelyAt,seen,offered);
        add(others,candidates,candidates.size(),seen,offered);
        return offered;
    }

    private static void add(List<Learning.Word> rows,List<String> candidates,int at,
            Set<String> seen,Map<String,Learning.Word> offered) {
        for (Learning.Word row:rows) {
            if (!seen.add(row.text)) continue;
            candidates.add(at++,row.text);
            offered.put(row.text,row);
        }
    }
}
