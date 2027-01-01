package jp.tenari.flick;

import java.util.Locale;

/**
 * キー押下時に四方スワイプ時の文字を十字配置するための純粋ロジック。
 * 方向インデックスは Engine.direction と同じ: 0=中央, 1=左, 2=上, 3=右, 4=下。
 */
final class FlickGuide {
    static final int DIR_COUNT = 5;
    private static final float MIN_TILE_W_DP = 44f;
    private static final float MAX_TILE_W_DP = 56f;
    private static final float MIN_TILE_H_DP = 40f;
    private static final float MAX_TILE_H_DP = 50f;
    private static final float KEY_W_RATIO = 0.78f;
    private static final float KEY_H_RATIO = 0.82f;
    private static final float GAP_DP = 3f;
    private static final float MARGIN_DP = 4f;

    static final class Tile {
        final float left, top, right, bottom;
        final String label;

        Tile(float left, float top, float right, float bottom, String label) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.label = label;
        }

        float centerX() { return (left + right) * 0.5f; }
        float centerY() { return (top + bottom) * 0.5f; }
        float width() { return right - left; }
        float height() { return bottom - top; }
    }

    static final class Layout {
        final Tile[] tiles;

        Layout(Tile[] tiles) {
            this.tiles = tiles;
        }
    }

    private FlickGuide() {}

    /**
     * 指定キーの 5 方向ラベルを返す。フリック割り当てのないキーは null。
     * 割り当てのない方向は null 要素にする。
     */
    static String[] labels(int mode, int id, int shift) {
        if (id < 0 || id > 12 || mode < 0 || mode >= Engine.KEYS.length) return null;
        String[] result = new String[DIR_COUNT];
        if (id == 12) {
            result[0] = mode == 0 ? "数英" : layoutName(layoutTarget(mode, 0));
            for (int dir = 1; dir <= 3; dir++) {
                int target = layoutTarget(mode, dir);
                if (target != mode) result[dir] = layoutName(target);
            }
            return hasFlick(result) ? result : null;
        }
        String set = Engine.KEYS[mode][id];
        if (set.isEmpty()) {
            if (mode == 0) {
                result[0] = "小゛゜";
                result[1] = "゛";
                result[3] = "゜";
                return result;
            }
            return null;
        }
        if (set.length() <= 1) return null;
        for (int dir = 0; dir < Math.min(DIR_COUNT, set.length()); dir++) {
            char c = set.charAt(dir);
            if (c == ' ') continue;
            String text = String.valueOf(c);
            if (mode == 1 && shift != 0) text = text.toUpperCase(Locale.ROOT);
            result[dir] = text;
        }
        return hasFlick(result) ? result : null;
    }

    static int layoutTarget(int mode, int direction) {
        switch (direction) {
            case 0: return mode == 0 ? 2 : mode == 2 ? 1 : 0;
            case 1: return 2;
            case 2: return 0;
            case 3: return 1;
            default: return mode;
        }
    }

    static String layoutName(int layout) {
        return layout == 0 ? "あいう" : layout == 2 ? "123" : "ABC";
    }

    private static boolean hasFlick(String[] labels) {
        for (int i = 1; i < DIR_COUNT; i++) {
            if (labels[i] != null && !labels[i].isEmpty()) return true;
        }
        return false;
    }

    /**
     * 押下キー中心 (anchorX, anchorY) を基準に、描画領域 [boundsLeft..boundsRight] x [boundsTop..boundsBottom]
     * に収まる十字タイル配置を計算する。
     */
    static Layout layout(
            String[] labels,
            float anchorX,
            float anchorY,
            float keyW,
            float keyH,
            float boundsLeft,
            float boundsTop,
            float boundsRight,
            float boundsBottom,
            float dp) {
        Tile[] tiles = new Tile[DIR_COUNT];
        if (labels == null || labels.length < DIR_COUNT) return new Layout(tiles);
        float boundsW = boundsRight - boundsLeft;
        float boundsH = boundsBottom - boundsTop;
        if (boundsW <= 0 || boundsH <= 0 || dp <= 0) return new Layout(tiles);

        boolean hasLeft = present(labels[1]);
        boolean hasUp = present(labels[2]);
        boolean hasRight = present(labels[3]);
        boolean hasDown = present(labels[4]);

        float gap = GAP_DP * dp;
        float margin = MARGIN_DP * dp;

        float tileW = clamp(keyW * KEY_W_RATIO, MIN_TILE_W_DP * dp, MAX_TILE_W_DP * dp);
        float tileH = clamp(keyH * KEY_H_RATIO, MIN_TILE_H_DP * dp, MAX_TILE_H_DP * dp);

        int cols = 1 + (hasLeft ? 1 : 0) + (hasRight ? 1 : 0);
        int rows = 1 + (hasUp ? 1 : 0) + (hasDown ? 1 : 0);
        float availW = Math.max(1f, boundsW - 2f * margin - (cols - 1) * gap);
        float availH = Math.max(1f, boundsH - 2f * margin - (rows - 1) * gap);
        tileW = Math.min(tileW, availW / cols);
        tileH = Math.min(tileH, availH / rows);

        float stepX = tileW + gap;
        float stepY = tileH + gap;

        float leftReach = hasLeft ? tileW * 1.5f + gap : tileW * 0.5f;
        float rightReach = hasRight ? tileW * 1.5f + gap : tileW * 0.5f;
        float topReach = hasUp ? tileH * 1.5f + gap : tileH * 0.5f;
        float bottomReach = hasDown ? tileH * 1.5f + gap : tileH * 0.5f;

        float minCx = boundsLeft + margin + leftReach;
        float maxCx = boundsRight - margin - rightReach;
        float cx = minCx <= maxCx ? clamp(anchorX, minCx, maxCx) : (boundsLeft + boundsRight) * 0.5f;

        float minCy = boundsTop + margin + topReach;
        float maxCy = boundsBottom - margin - bottomReach;
        float cy = minCy <= maxCy ? clamp(anchorY, minCy, maxCy) : (boundsTop + boundsBottom) * 0.5f;

        float[] ox = {0f, -stepX, 0f, stepX, 0f};
        float[] oy = {0f, 0f, -stepY, 0f, stepY};
        float halfW = tileW * 0.5f;
        float halfH = tileH * 0.5f;
        for (int dir = 0; dir < DIR_COUNT; dir++) {
            if (!present(labels[dir])) continue;
            float tx = cx + ox[dir];
            float ty = cy + oy[dir];
            tiles[dir] = new Tile(tx - halfW, ty - halfH, tx + halfW, ty + halfH, labels[dir]);
        }
        return new Layout(tiles);
    }

    private static boolean present(String s) {
        return s != null && !s.isEmpty();
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
