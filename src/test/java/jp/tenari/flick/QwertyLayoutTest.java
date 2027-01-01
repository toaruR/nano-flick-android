package jp.tenari.flick;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class QwertyLayoutTest {
    @Test public void alphaRowsCoverAlphabetAndShiftCase() {
        List<QwertyLayout.Key> lower = QwertyLayout.keys(false, false, 0, false);
        assertEquals(34, lower.size());
        QwertyLayout.Key space = findByKind(lower, QwertyLayout.Kind.SPACE), at = null, dot = null;
        for (QwertyLayout.Key k : lower) {
            if (k.text.equals("@")) at = k;
            if (k.text.equals(".")) dot = k;
        }
        assertNotNull(at);
        assertEquals(QwertyLayout.Kind.TEXT, at.kind);
        assertEquals(3f, space.width, 0f);
        assertEquals(space.col + space.width, at.col, 0f);
        assertEquals(at.col + at.width, dot.col, 0f);
        assertEquals("qwertyuiopasdfghjklzxcvbnm", lettersOf(lower));
        assertEquals("⇧", findByKind(lower, QwertyLayout.Kind.SHIFT).label);
        assertEquals("あいう", findByKind(lower, QwertyLayout.Kind.KANA).label);
        assertEquals("123", findByKind(lower, QwertyLayout.Kind.MODE).label);
        assertEquals("空白", findByKind(lower, QwertyLayout.Kind.SPACE).label);
        assertEquals("改行", findByKind(lower, QwertyLayout.Kind.ENTER).label);
        assertBounds(lower);

        List<QwertyLayout.Key> upper = QwertyLayout.keys(false, false, 1, false);
        assertEquals("QWERTYUIOPASDFGHJKLZXCVBNM", lettersOf(upper));
        assertEquals("⇧", findByKind(upper, QwertyLayout.Kind.SHIFT).label);

        List<QwertyLayout.Key> locked = QwertyLayout.keys(false, false, 2, true);
        assertEquals("QWERTYUIOPASDFGHJKLZXCVBNM", lettersOf(locked));
        assertEquals("⇪", findByKind(locked, QwertyLayout.Kind.SHIFT).label);
        assertEquals("変換", findByKind(locked, QwertyLayout.Kind.SPACE).label);
        assertEquals("確定", findByKind(locked, QwertyLayout.Kind.ENTER).label);
    }

    @Test public void numberAndShiftModesCoverDigitsAndAllAsciiSymbols() {
        List<QwertyLayout.Key> numbers = QwertyLayout.keys(true, false, 0, false);
        List<QwertyLayout.Key> symbols = QwertyLayout.keys(true, true, 0, false);
        assertEquals(34, numbers.size());
        assertEquals(34, symbols.size());
        assertEquals(4f, findByKind(numbers, QwertyLayout.Kind.SPACE).width, 0f);
        assertEquals(4f, findByKind(symbols, QwertyLayout.Kind.SPACE).width, 0f);
        assertEquals("#+=", findByKind(numbers, QwertyLayout.Kind.SHIFT).label);
        assertEquals("123", findByKind(symbols, QwertyLayout.Kind.SHIFT).label);
        assertEquals("あいう", findByKind(numbers, QwertyLayout.Kind.KANA).label);
        assertEquals("ABC", findByKind(numbers, QwertyLayout.Kind.MODE).label);
        assertEquals("ABC", findByKind(symbols, QwertyLayout.Kind.MODE).label);
        assertBounds(numbers);
        assertBounds(symbols);

        Set<String> chars = new HashSet<>();
        for (QwertyLayout.Key k : numbers) if (k.kind == QwertyLayout.Kind.TEXT) chars.add(k.text);
        for (QwertyLayout.Key k : symbols) if (k.kind == QwertyLayout.Kind.TEXT) chars.add(k.text);

        for (char c = '0'; c <= '9'; c++) {
            assertTrue("missing digit: " + c, chars.contains(String.valueOf(c)));
        }
        String asciiSymbols = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~";
        for (int i = 0; i < asciiSymbols.length(); i++) {
            String s = asciiSymbols.substring(i, i + 1);
            assertTrue("missing symbol: " + s, chars.contains(s));
        }
    }

    private static String lettersOf(List<QwertyLayout.Key> keys) {
        StringBuilder sb = new StringBuilder();
        for (QwertyLayout.Key k : keys) {
            if (k.kind == QwertyLayout.Kind.TEXT && k.text.length() == 1 && Character.isLetter(k.text.charAt(0))) {
                sb.append(k.text);
            }
        }
        return sb.toString();
    }

    private static QwertyLayout.Key findByKind(List<QwertyLayout.Key> keys, QwertyLayout.Kind kind) {
        for (QwertyLayout.Key k : keys) if (k.kind == kind) return k;
        fail("kind not found: " + kind);
        return null;
    }

    private static void assertBounds(List<QwertyLayout.Key> keys) {
        float row3Width = 0f;
        for (QwertyLayout.Key k : keys) {
            assertTrue(k.row >= 0 && k.row < QwertyLayout.ROWS);
            assertTrue(k.col >= 0f && k.col + k.width <= QwertyLayout.COLUMNS + 1e-5f);
            assertTrue(k.width > 0f);
            if (k.row == 3) row3Width += k.width;
        }
        assertEquals(QwertyLayout.COLUMNS, row3Width, 1e-5f);
    }
}
