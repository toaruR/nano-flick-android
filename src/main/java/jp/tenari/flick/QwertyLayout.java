package jp.tenari.flick;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** QWERTY 配列（英字 / 数字・記号 × シフト）のキー定義。 */
final class QwertyLayout {
    static final int COLUMNS = 10;
    static final int ROWS = 4;

    enum Kind {
        TEXT, SHIFT, DELETE, KANA, MODE, SPACE, ENTER
    }

    static final class Key {
        final float col;
        final float width;
        final int row;
        final String label;
        final String text;
        final String description;
        final Kind kind;

        Key(float col, int row, float width, String label, String text, String description, Kind kind) {
            this.col = col;
            this.row = row;
            this.width = width;
            this.label = label;
            this.text = text;
            this.description = description;
            this.kind = kind;
        }
    }

    private static final String[][] ALPHA_ROWS = {
        {"q","w","e","r","t","y","u","i","o","p"},
        {"a","s","d","f","g","h","j","k","l"},
        {"z","x","c","v","b","n","m"}
    };

    private static final String[][] NUMBER_ROWS = {
        {"1","2","3","4","5","6","7","8","9","0"},
        {"-","/",":",";","(",")","$","&","@","\""},
        {".",",","?","!","'","_","+"}
    };

    private static final String[][] SYMBOL_ROWS = {
        {"[","]","{","}","#","%","^","*","+","="},
        {"_","\\","|","~","<",">","¥","€","£","°"},
        {".",",","?","!","'","`","/"}
    };

    private QwertyLayout() {}

    static List<Key> keys(boolean numberMode, boolean numberShift, int alphaShift, boolean composing) {
        String[][] rows = !numberMode ? ALPHA_ROWS : (numberShift ? SYMBOL_ROWS : NUMBER_ROWS);
        boolean upper = !numberMode && alphaShift != 0;
        List<Key> out = new ArrayList<>(35);

        for (int i = 0; i < rows[0].length; i++) {
            String value = upper ? rows[0][i].toUpperCase(Locale.ROOT) : rows[0][i];
            out.add(new Key(i, 0, 1f, value, value, value, Kind.TEXT));
        }

        float row1Offset = numberMode ? 0f : 0.5f;
        for (int i = 0; i < rows[1].length; i++) {
            String value = upper ? rows[1][i].toUpperCase(Locale.ROOT) : rows[1][i];
            out.add(new Key(row1Offset + i, 1, 1f, value, value, value, Kind.TEXT));
        }

        String shiftLabel = !numberMode ? (alphaShift == 2 ? "⇪" : "⇧") : (numberShift ? "123" : "#+=");
        String shiftDesc = !numberMode ? (alphaShift == 2 ? "大文字固定" : "大文字") : (numberShift ? "数字に戻す" : "記号を切り替え");
        out.add(new Key(0f, 2, 1.5f, shiftLabel, "", shiftDesc, Kind.SHIFT));

        for (int i = 0; i < rows[2].length; i++) {
            String value = upper ? rows[2][i].toUpperCase(Locale.ROOT) : rows[2][i];
            out.add(new Key(1.5f + i, 2, 1f, value, value, value, Kind.TEXT));
        }
        out.add(new Key(8.5f, 2, 1.5f, "⌫", "", "削除", Kind.DELETE));

        out.add(new Key(0f, 3, 1.5f, "あいう", "", "かな", Kind.KANA));
        out.add(new Key(1.5f, 3, 1.5f, numberMode ? "ABC" : "123", "", numberMode ? "英字" : "数字と記号", Kind.MODE));
        // 数字と記号の配列は上の段に「@」があるので、その分も空白に使う
        out.add(new Key(3f, 3, numberMode ? 4f : 3f, composing ? "変換" : "空白", " ", composing ? "変換" : "空白", Kind.SPACE));
        if (!numberMode) out.add(new Key(6f, 3, 1f, "@", "@", "@", Kind.TEXT));
        out.add(new Key(7f, 3, 1f, ".", ".", ".", Kind.TEXT));
        out.add(new Key(8f, 3, 2f, composing ? "確定" : "改行", "", composing ? "確定" : "改行", Kind.ENTER));
        return out;
    }
}
