package jp.tenari.flick;

import java.util.*;

/** 打った読みの訂正候補。かなの入力と先頭の変換はそのまま使う。 */
final class ReadingCorrections {
    private static final char SEPARATOR='\u001f';
    private static final int MIN_TAIL=3, MAX_TAILS=2;
    private static final List<String> SUFFIXES=new ArrayList<>(Learning.PARTICLES);
    static { SUFFIXES.sort(Comparator.comparingInt(String::length).reversed()); }

    final List<Learning.Word> likely=new ArrayList<>(), others=new ArrayList<>();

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
