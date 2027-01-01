package jp.tenari.flick;

import org.junit.Test;
import static org.junit.Assert.*;

public class FlickGuideTest {
    @Test public void kanaKeyReturnsFiveDirections() {
        String[] a = FlickGuide.labels(0, 0, 0);
        assertArrayEquals(new String[]{"あ", "い", "う", "え", "お"}, a);

        String[] ya = FlickGuide.labels(0, 7, 0);
        assertArrayEquals(new String[]{"や", "「", "ゆ", "」", "よ"}, ya);

        String[] punct = FlickGuide.labels(0, 11, 0);
        assertArrayEquals(new String[]{"、", "。", "？", "！", "…"}, punct);
    }

    @Test public void modifyKanaKeyReturnsCenterLeftRightOnly() {
        String[] mod = FlickGuide.labels(0, 9, 0);
        assertArrayEquals(new String[]{"小゛゜", "゛", null, "゜", null}, mod);
    }

    @Test public void abcKeyRespectsShiftAndOmitsEmptyDirections() {
        String[] lower = FlickGuide.labels(1, 1, 0);
        assertArrayEquals(new String[]{"a", "b", "c", null, null}, lower);

        String[] upper = FlickGuide.labels(1, 1, 1);
        assertArrayEquals(new String[]{"A", "B", "C", null, null}, upper);

        String[] locked = FlickGuide.labels(1, 6, 2);
        assertArrayEquals(new String[]{"P", "Q", "R", "S", null}, locked);

        // 英字配列の a/A キーにはフリック割り当てがない
        assertNull(FlickGuide.labels(1, 9, 0));
    }

    @Test public void numberKeyAndLayoutSwitchKeyLabels() {
        String[] num = FlickGuide.labels(2, 0, 0);
        assertArrayEquals(new String[]{"1", "☆", "♪", "→", null}, num);

        // かな配列の「数英」キー: 左=123, 右=ABC（上は現在のかななので非表示）
        assertArrayEquals(new String[]{"数英", "123", null, "ABC", null}, FlickGuide.labels(0, 12, 0));
        // 数字配列の切替キー: 上=あいう, 右=ABC（左は現在の数字なので非表示）
        assertArrayEquals(new String[]{"ABC", null, "あいう", "ABC", null}, FlickGuide.labels(2, 12, 0));
        // 英字配列の切替キー: 左=123, 上=あいう（右は現在の英字なので非表示）
        assertArrayEquals(new String[]{"あいう", "123", "あいう", null, null}, FlickGuide.labels(1, 12, 0));
    }

    @Test public void nonFlickKeysReturnNull() {
        for (int id = 13; id <= 20; id++) {
            assertNull("id=" + id, FlickGuide.labels(0, id, 0));
        }
    }

    @Test public void centerKeyLayoutPreservesCrossGeometry() {
        String[] labels = FlickGuide.labels(0, 4, 0); // なにぬねの
        FlickGuide.Layout layout = FlickGuide.layout(labels, 200f, 150f, 72f, 60f, 0f, 0f, 400f, 300f, 1f);
        for (int d = 0; d < 5; d++) assertNotNull(layout.tiles[d]);

        FlickGuide.Tile c = layout.tiles[0];
        FlickGuide.Tile l = layout.tiles[1];
        FlickGuide.Tile u = layout.tiles[2];
        FlickGuide.Tile r = layout.tiles[3];
        FlickGuide.Tile dn = layout.tiles[4];

        assertEquals(200f, c.centerX(), 0.01f);
        assertEquals(150f, c.centerY(), 0.01f);
        assertTrue(l.right < c.left);
        assertTrue(r.left > c.right);
        assertTrue(u.bottom < c.top);
        assertTrue(dn.top > c.bottom);
        assertEquals(c.centerY(), l.centerY(), 0.01f);
        assertEquals(c.centerY(), r.centerY(), 0.01f);
        assertEquals(c.centerX(), u.centerX(), 0.01f);
        assertEquals(c.centerX(), dn.centerX(), 0.01f);
    }

    @Test public void edgeKeysClampInsideBoundsWithoutOverlap() {
        String[] labels = FlickGuide.labels(0, 10, 0); // わをんー〜 (最下段)
        FlickGuide.Layout bottom = FlickGuide.layout(labels, 200f, 260f, 72f, 60f, 0f, 0f, 400f, 286f, 1f);
        for (FlickGuide.Tile tile : bottom.tiles) {
            assertNotNull(tile);
            assertTrue("left>=0", tile.left >= 0f);
            assertTrue("top>=0", tile.top >= 0f);
            assertTrue("right<=400", tile.right <= 400f);
            assertTrue("bottom<=286", tile.bottom <= 286f);
        }
        assertTrue(bottom.tiles[4].top > bottom.tiles[0].bottom);

        // 最左列の「数英」キー（左に 123 がある）
        String[] sw = FlickGuide.labels(0, 12, 0);
        FlickGuide.Layout leftEdge = FlickGuide.layout(sw, 36f, 76f, 72f, 60f, 0f, 0f, 400f, 286f, 1f);
        assertNotNull(leftEdge.tiles[0]);
        assertNotNull(leftEdge.tiles[1]);
        assertNull(leftEdge.tiles[2]);
        assertNotNull(leftEdge.tiles[3]);
        assertNull(leftEdge.tiles[4]);
        assertTrue("clamped left", leftEdge.tiles[1].left >= 3.9f);
        assertTrue("no overlap", leftEdge.tiles[1].right < leftEdge.tiles[0].left);
    }

    @Test public void compactBoundsShrinkTilesToFit() {
        String[] labels = FlickGuide.labels(0, 0, 0);
        FlickGuide.Layout tight = FlickGuide.layout(labels, 100f, 60f, 72f, 60f, 0f, 0f, 150f, 110f, 1f);
        for (FlickGuide.Tile tile : tight.tiles) {
            assertNotNull(tile);
            assertTrue(tile.left >= 0f);
            assertTrue(tile.top >= 0f);
            assertTrue(tile.right <= 150f);
            assertTrue(tile.bottom <= 110f);
            assertTrue(tile.width() > 0f);
            assertTrue(tile.height() > 0f);
        }
        assertTrue(tight.tiles[1].right < tight.tiles[0].left);
        assertTrue(tight.tiles[2].bottom < tight.tiles[0].top);
    }
}
