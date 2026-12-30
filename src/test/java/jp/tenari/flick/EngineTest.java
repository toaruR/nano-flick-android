package jp.tenari.flick;

import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import static org.junit.Assert.*;

public class EngineTest {
    static Engine e;
    @BeforeClass public static void load() throws Exception {
        e=new Engine(ByteBuffer.wrap(Files.readAllBytes(Paths.get("build/dictionary/words.mmap"))));
    }
    @Before public void reset() { e.clear(); }

    @Test public void flick() {
        int[][] pts={{4,3},{-20,1},{0,-20},{20,-2},{1,20}};
        for(int i=0;i<5;i++) assertEquals(i,Engine.direction(pts[i][0],pts[i][1],16));
        for(String[] layout:Engine.KEYS) assertEquals(12,layout.length);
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
