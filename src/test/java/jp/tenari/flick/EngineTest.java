package jp.tenari.flick;

import java.io.File;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import static org.junit.Assert.*;

public class EngineTest {
    static Engine e;
    static File indexFile;
    @BeforeClass public static void load() throws Exception {
        BlockDictionary dict=BlockDictionary.open(Paths.get("build/dictionary/words.mmap"));
        e=new Engine(dict);
        indexFile=new File("build/tmp/test-reading-index",ReadingIndex.FILE_NAME);
        e.buildAndAttachReadingIndex(new File("build/model/lexicon.dict"),indexFile);
    }
    @AfterClass public static void close() throws Exception {
        if (e!=null) e.close();
    }
    @Before public void reset() { e.clear(); }

    @Test public void conversionOffersDictionaryCorrectionsForOmittedMarks() {
        Learning learning=new Learning();
        assertConversionCorrection(learning,"つくつて","つくって","作って");
        assertConversionCorrection(learning,"かつこう","がっこう","学校");
        assertTrue(ReadingCorrections.forConversion(e,learning,"ぱつこう","ぱつこう").likely.stream()
                .noneMatch(word -> word.text.equals("学校")));
    }

    @Test public void conversionOffersLongLearnedCorrectionAndKeepsItsSource() {
        Learning learning=new Learning();
        String typed="ちゆつはちやつふす", reading="ちゅっぱちゃっぷす", text="チュッパチャップス";
        assertTrue(learning.wholeCorrections(typed).isEmpty());
        learning.commit(reading,text,text,true,false,Collections.emptyList());
        Learning.Word corrected=assertConversionCorrection(learning,typed,reading,text);
        assertNotNull(learning.learnedWord(text,corrected));
    }

    @Test public void compactReadingIndexMatchesBundledCorrectionsTable() throws Exception {
        Path correctionsPath=Paths.get("../src-ios/Dictionaries/lookup/corrections.tsv.gz");
        Map<String,List<String>> expected=new LinkedHashMap<>();
        try (java.io.BufferedReader reader=new java.io.BufferedReader(new java.io.InputStreamReader(
                new java.util.zip.GZIPInputStream(Files.newInputStream(correctionsPath)),
                java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line=reader.readLine())!=null) {
                String[] parts=line.split("\t",-1);
                expected.computeIfAbsent(parts[0],k -> new ArrayList<>())
                        .add(parts[1]+"\t"+parts[2]+"\t"+parts[3]);
            }
        }
        int checked=0;
        int i=0;
        for (Map.Entry<String,List<String>> entry:expected.entrySet()) {
            // Check every 100th entry (~946 entries) plus key edge cases.
            if (i++%100!=0 && !entry.getKey().equals("あいびーしーしー") && !entry.getKey().equals("きよう")) continue;
            ReadingCorrections got=e.readingCorrections(entry.getKey(),"");
            List<String> actual=new ArrayList<>();
            for (Learning.Word w:got.likely) actual.add(w.reading+"\t"+w.text+"\t");
            for (Learning.Word w:got.others) actual.add(w.reading+"\t"+w.text+"\t*");
            assertEquals("Mismatch for "+entry.getKey(),entry.getValue(),actual);
            checked++;
        }
        assertTrue("Expected >900 checked entries, got "+checked,checked>900);
        // Compact sizes check
        long wordsSize=Files.size(Paths.get("build/dictionary/words.mmap"));
        long idxSize=indexFile.length();
        assertTrue("words.mmap too large: "+wordsSize,wordsSize<4_000_000L);
        assertTrue("reading-base-v1.idx too large: "+idxSize,idxSize<4_000_000L);
    }

    private Learning.Word assertConversionCorrection(Learning learning,String typed,String reading,String text) {
        List<String> choices=new ArrayList<>(Arrays.asList("通常候補",typed));
        Learning.Word corrected=ReadingCorrections.forConversion(e,learning,typed,choices.get(0))
                .addTo(choices,1).get(text);
        assertNotNull(choices.toString(),corrected);
        assertEquals(reading,corrected.reading);
        assertEquals("通常候補",choices.get(0));
        assertTrue(choices.contains(typed));
        return corrected;
    }

    @Test public void flick() {
        int[][] pts={{4,3},{-20,1},{0,-20},{20,-2},{1,20}};
        for(int i=0;i<5;i++) assertEquals(i,Engine.direction(pts[i][0],pts[i][1],16));
        for(String[] layout:Engine.KEYS) assertEquals(12,layout.length);
    }

    @Test public void boundaryWeightsUseTheStandardKeyWidthAndHeight() {
        KeyBoundary right=KeyBoundary.neighbor(0,.388f,.125f);
        assertEquals(1,right.key);
        assertEquals(.175f,right.weight,.0001f);
        KeyBoundary below=KeyBoundary.neighbor(0,.30f,.235f);
        assertEquals(3,below.key);
        assertEquals(right.weight,below.weight,.0001f);
        assertEquals(0,KeyBoundary.neighbor(1,.4f,.125f).key);
        assertEquals(5,KeyBoundary.neighbor(4,.596f,.375f).key);
        assertNull(KeyBoundary.neighbor(0,.30f,.125f));
        assertNull(KeyBoundary.neighbor(0,.205f,.125f)); // 数英キー
        assertNull(KeyBoundary.neighbor(6,.30f,.745f)); // 小゛゜
        assertNull(KeyBoundary.neighbor(10,.595f,.875f)); // 句読点キー
        assertNull(KeyBoundary.neighbor(11,.605f,.875f));
    }

    @Test public void alternateReadingsUseOneReplacementAndFollowEdits() {
        e.insert('に');
        e.insert('の','ほ',.3f);
        e.insert('ん','ら',.1f);
        assertEquals("にのん",e.reading.toString());
        assertEquals(Arrays.asList("にほん","にのら"),e.alternateReadings());
        assertTrue(e.lookup(e.alternateReadings().get(0)).contains("日本"));
        e.cursor=2;
        e.delete();
        e.insert('ほ','の',.25f);
        e.mark(false);
        assertEquals("にぼん",e.reading.toString());
        assertEquals(Collections.singletonList("にぼら"),e.alternateReadings());
        e.clear();
        assertTrue(e.alternateReadings().isEmpty());
    }

    @Test public void skewedOutlinesUseTheVisibleBoundary() {
        KeyBoundary.Outline left=new KeyBoundary.Outline(4,100,102,new float[]{
                0,0,10, .25f,100,10, .5f,120,110, .75f,20,110, 1,0,10
        });
        KeyBoundary.Outline right=new KeyBoundary.Outline(5,100,102,new float[]{
                0,100,10, .25f,200,10, .5f,220,110, .75f,120,110, 1,100,10
        });
        KeyBoundary.Outline[] outlines={left,right};
        assertEquals(5,KeyBoundary.neighbor(left,outlines,105,60).key);
        assertNull(KeyBoundary.neighbor(left,outlines,55,60));
        assertNull(KeyBoundary.neighbor(left,outlines,100,105));
    }

    @Test public void transformedWeightsFollowTheActualKeySize() {
        KeyBoundary.Outline left=rectangle(4,0,0,100,80);
        KeyBoundary.Outline right=rectangle(5,100,0,200,80);
        KeyBoundary.Outline wideLeft=rectangle(4,0,0,200,160);
        KeyBoundary.Outline wideRight=rectangle(5,200,0,400,160);
        KeyBoundary small=KeyBoundary.neighbor(left,new KeyBoundary.Outline[]{left,right},94,40);
        KeyBoundary large=KeyBoundary.neighbor(wideLeft,new KeyBoundary.Outline[]{wideLeft,wideRight},188,80);
        assertEquals(.175f,small.weight,.0001f);
        assertEquals(small.weight,large.weight,.0001f);
    }

    @Test public void individuallyMovedKeysRequireProximityToBothOutlines() {
        KeyBoundary.Outline pressed=rectangle(4,0,0,100,80);
        KeyBoundary.Outline acrossGap=rectangle(7,104,2,174,78);
        assertEquals(7,KeyBoundary.neighbor(pressed,new KeyBoundary.Outline[]{pressed,acrossGap},96,40).key);
        assertNull(KeyBoundary.neighbor(pressed,new KeyBoundary.Outline[]{pressed,acrossGap},94,40));

        KeyBoundary.Outline slightOverlap=rectangle(7,96,2,146,78);
        assertEquals(7,KeyBoundary.neighbor(pressed,new KeyBoundary.Outline[]{pressed,slightOverlap},98,40).key);
        assertEquals(4,KeyBoundary.neighbor(slightOverlap,new KeyBoundary.Outline[]{pressed,slightOverlap},98,40).key);
        KeyBoundary.Outline deepOverlap=rectangle(7,60,2,140,78);
        assertNull(KeyBoundary.neighbor(pressed,new KeyBoundary.Outline[]{pressed,deepOverlap},98,40));
    }

    private static KeyBoundary.Outline rectangle(int key,float left,float top,float right,float bottom) {
        return new KeyBoundary.Outline(key,right-left,bottom-top,new float[]{
                0,left,top, .25f,right,top, .5f,right,bottom, .75f,left,bottom, 1,left,top
        });
    }

    @Test public void alternateReadingsAreLimitedToThree() {
        for (int i=1;i<=4;i++) e.insert('あ','か',i*.05f);
        assertEquals(Arrays.asList("あああか","ああかあ","あかああ"),e.alternateReadings());
    }
    @Test public void edit() {
        e.insert('は'); e.modify(); e.modify(); e.insert('つ'); e.modify();
        assertEquals("ぱっ",e.reading.toString());
        e.cursor=1; e.delete(); e.insert('か'); e.modify();
        assertEquals("がっ",e.reading.toString());
    }
    @Test public void marks() {
        String[][] cases={{"うかつっはぱがあ","ゔがづづばばがあ"},{"はばへぱか","ぱぱぺぱか"}};
        for (int m=0;m<2;m++) for (int i=0;i<cases[m][0].length();i++) {
            e.clear();
            e.insert(cases[m][0].charAt(i));
            e.mark(m==1);
            assertEquals(cases[m][1].substring(i,i+1),e.reading.toString());
        }
    }
    @Test public void eraseRange() {
        float[][] cases={{350,350,0},{350,331,0},{350,330,1},{350,318,2},{350,0,28},{350,400,0},{220,192,2}};
        for (float[] c:cases) assertEquals((int)c[2],Engine.eraseCount(c[0],c[1]));
        assertEquals(5,Engine.eraseStep(30),0);
        String text="金曜に\n会う👍";
        int[] starts={8,6,5,4,3,2,1,0,0};
        for (int i=0;i<starts.length;i++) assertEquals(starts[i],Engine.eraseStart(text,i));
        assertEquals(0,Engine.eraseStart("",3));
        assertEquals(1,Engine.eraseStart("家👨‍👩‍👧",1));
    }
    @Test public void dictionary() {
        assertTrue(e.lookup("にほん").contains("日本"));
        assertTrue(e.lookup("きょう").contains("今日"));
        assertTrue(e.lookup("#emoji").size()>100);
        assertTrue(e.lookup("#faces").size()>100);
        assertTrue(e.lookup("unknown").isEmpty());
    }

    @Test public void monthCandidatesWorkWithAndWithoutTheModel() {
        for (char c:"12がつ".toCharArray()) e.insert(c);
        String reading=e.reading.toString();
        List<String> fallback=e.candidates(reading,Collections.emptyMap());
        assertEquals(Arrays.asList("12月","十二月"),fallback.subList(0,2));
        List<String> merged=Engine.merge(reading,Collections.emptyMap(),new String[]{"十二月"},fallback);
        assertEquals(Arrays.asList("12月","十二月"),merged.subList(0,2));
        assertTrue(e.candidates("12月",Collections.emptyMap()).contains("十二月"));
        assertFalse(e.candidates("13がつ",Collections.emptyMap()).contains("十三月"));
        assertEquals("ABC",Engine.merge("ABC",Collections.emptyMap(),new String[]{"ABC社"},
                Collections.singletonList("ABC")).get(0));
    }

    @Test public void bundledReadingCorrectionsKeepTheOriginalFirstCandidate() {
        ReadingCorrections found=ReadingCorrections.find(e,"がつこう","月光");
        List<String> choices=new ArrayList<>(Arrays.asList("月光","がつこう","ガツコウ"));
        Map<String,Learning.Word> added=found.addTo(choices,1);
        assertEquals(Arrays.asList("月光","学校","がつこう","ガツコウ"),choices);
        assertEquals("がっこう",added.get("学校").reading);
        assertFalse(e.lookup("がつこう").contains("学校"));
        assertTrue(ReadingCorrections.find(e,"てんふら","てんふら").likely.stream()
                .anyMatch(w -> w.text.equals("天ぷら") && w.reading.equals("てんぷら")));
        assertTrue(ReadingCorrections.find(e,"こんにちわ","こんにちわ").likely.isEmpty());
    }

    @Test public void normalReadingsKeepTheirConversionsAheadOfCorrections() {
        ReadingCorrections found=ReadingCorrections.find(e,"きよう","器用");
        List<String> choices=new ArrayList<>(Arrays.asList("器用","起用","きよう"));
        assertTrue(found.likely.isEmpty());
        Map<String,Learning.Word> added=found.addTo(choices,1);
        assertEquals(Arrays.asList("器用","起用","きよう","今日"),choices.subList(0,4));
        assertEquals("きょう",added.get("今日").reading);
        assertTrue(ReadingCorrections.find(e,"これはきよう","これは器用").likely.isEmpty());

        List<String> converted=new ArrayList<>(Arrays.asList("月光","学校","がつこう"));
        added=ReadingCorrections.find(e,"がつこう","月光").addTo(converted,1);
        assertEquals(Arrays.asList("月光","学校","がつこう"),converted);
        assertTrue(added.isEmpty());
    }

    @Test public void readingCorrectionsKeepParticlesAndTheBeginningOfTheSentence() {
        List<Learning.Word> found=ReadingCorrections.find(e,"がつこうに","月光に").likely;
        assertEquals("学校に",found.get(0).text);
        assertEquals("がっこうに",found.get(0).reading);
        found=ReadingCorrections.find(e,"これはがつこうから","これは月光から").likely;
        assertEquals("これは学校から",found.get(0).text);
        assertEquals("これはがっこうから",found.get(0).reading);
        assertTrue(ReadingCorrections.find(e,"がっこう","学校").likely.isEmpty());
        assertTrue(ReadingCorrections.find(e,"","").likely.isEmpty());
    }

    @Test public void readingCorrectionAcrossClauseBoundariesKeepsTheRestOfTheSentence() {
        String reading="きょうはがつこうにいく", converted="今日は月光に行く";
        List<ReadingCorrections.ClauseMatch> matches=ReadingCorrections.clauseMatches(e,reading);
        String[] segments={"3","今日","1","は","2","月","2","光","1","に","2","行く"};
        ReadingCorrections found=ReadingCorrections.inClauses(matches,reading,converted,segments);
        List<String> choices=new ArrayList<>(Arrays.asList(converted,reading));
        Map<String,Learning.Word> added=found.addTo(choices,1);
        assertEquals(Arrays.asList(converted,"今日は学校に行く",reading),choices);
        assertEquals("きょうはがっこうにいく",added.get("今日は学校に行く").reading);

        String[] noBoundary={"3","今日","3","は月","3","光に","2","行く"};
        assertTrue(ReadingCorrections.inClauses(matches,reading,converted,noBoundary).likely.isEmpty());
    }

    @Test public void dictionaryCorrectionInTheMiddleDoesNotRequireLearning() {
        String reading="こどもをたつこする", converted="子供を達子する";
        String[] segments={"3","子供","1","を","2","達","1","子","2","する"};
        ReadingCorrections found=ReadingCorrections.inClauses(
                ReadingCorrections.clauseMatches(e,reading),reading,converted,segments);
        List<String> candidates=new ArrayList<>(Collections.singletonList(converted));
        Map<String,Learning.Word> offered=found.addTo(candidates,1);
        assertEquals("子供を抱っこする",candidates.get(1));
        assertEquals("こどもをだっこする",offered.get("子供を抱っこする").reading);
    }

    @Test public void focusedClauseOffersTheCorrectionWithItsParticle() {
        List<String> choices=new ArrayList<>(Arrays.asList("起用は","器用は"));
        ReadingCorrections focused=ReadingCorrections.forClause(e,"きようは");
        Map<String,Learning.Word> added=focused.addTo(choices,1);
        assertEquals("起用は",choices.get(0));
        assertEquals("きょうは",added.get("今日は").reading);
        assertTrue(ReadingCorrections.find(e,"きようは","起用は").likely.isEmpty());
    }

    @Test public void twoAlignedMarkCorrectionsCanBeCombined() {
        String reading="きようはたつこ", converted="器用は達子";
        String[] parts={"3","器用","1","は","2","達","1","子"};
        ReadingCorrections found=ReadingCorrections.inClauses(
                ReadingCorrections.clauseMatches(e,reading),reading,converted,parts);
        List<String> candidates=new ArrayList<>(Collections.singletonList(converted));
        found.addTo(candidates,1);
        assertEquals("今日は抱っこ",candidates.get(1));
        assertFalse(candidates.contains("きろうは抱っこ"));
        assertFalse(candidates.contains("にようは抱っこ"));

        // 文節の範囲を縮めてから全体に戻しても、同じ補正を出す
        List<String> whole=new ArrayList<>(Collections.singletonList("器用は立つ子"));
        Map<String,Learning.Word> offered=ReadingCorrections.forWhole(e,reading,converted,found.likely).addTo(whole,1);
        assertTrue(whole.contains("今日は抱っこ"));
        assertEquals("きょうはだっこ",offered.get("今日は抱っこ").reading);
        assertFalse(ReadingCorrections.forClause(e,reading).likely.stream().anyMatch(w -> w.text.equals("今日は抱っこ")));
    }

    @Test public void panelsHaveSeparateEmojiAndFaceCategories() {
        assertTrue(e.lookup("#emoji.0").contains("😀"));
        assertTrue(e.lookup("#emoji.9").contains("🏁"));
        assertFalse(e.lookup("#emoji.9").contains("😀"));
        List<String> smiles=e.lookup("#face.にこにこ");
        List<String> greetings=e.lookup("#face.ばいばい");
        assertFalse(smiles.isEmpty());
        assertFalse(greetings.isEmpty());
        assertNotEquals(smiles,greetings);
        assertTrue(e.lookup("#face.かおもじ").size()>100);
    }
    @Test public void lettersInTheReadingStayAsTyped() {
        assertEquals(Arrays.asList("今日はABCを","きょうはABCを","今日はabcを"),
                Engine.keepLiterals("きょうはABCを",new String[]{"今日はabcを","今日はABCを","きょうはABCを"}));
        assertEquals(Arrays.asList("ごご3じ","午後三時"),Engine.keepLiterals("ごご3じ",new String[]{"午後三時"}));
        assertEquals(Arrays.asList("1と2","2と1"),Engine.keepLiterals("1と2",new String[]{"2と1","1と2"}));
        assertEquals(Arrays.asList("今日は、","きょうは、"),
                Engine.keepLiterals("きょうは、",new String[]{"今日は、","きょうは、"}));
        assertEquals("今日はABC",Engine.merge("きょうはABC",Collections.emptyMap(),
                new String[]{"今日はabc","今日はABC"},Collections.emptyList()).get(0));
    }
    @Test public void memory() {
        assertEquals("今日",e.candidates("きょう",Collections.emptyMap()).get(0));
        List<String> items=e.candidates("きょう",Collections.singletonMap("きょう","きょう"));
        assertEquals("きょう",items.get(0));
        assertTrue(items.contains("キョウ"));
        assertEquals(1,Collections.frequency(items,"きょう"));
    }

    @Test public void predictionUsesUnmodifiedKanaButLeavesFullReadingsToConversion() {
        assertEquals(1,Learning.match("だっ","だっこ"));
        assertEquals(2,Learning.match("たつこ","だっこ"));
        assertEquals(2,Learning.match("はひ","ぱぴぷ"));
        assertEquals(0,Learning.match("だっこ","だっこ"));
        assertEquals(0,Learning.match("だつこ","たっこ"));
        assertEquals(0,Learning.match("","だっこ"));
        assertEquals("おはよう",Learning.withoutMarks("おはよう。\n"));
    }
}
