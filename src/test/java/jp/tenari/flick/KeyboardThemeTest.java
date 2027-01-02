package jp.tenari.flick;

import org.junit.Test;
import static org.junit.Assert.*;

public class KeyboardThemeTest {
    private static double channelLuminance(int byteVal) {
        double v = (byteVal & 0xff) / 255.0;
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    private static double luminance(int rgb) {
        return 0.2126 * channelLuminance(rgb >> 16)
                + 0.7152 * channelLuminance(rgb >> 8)
                + 0.0722 * channelLuminance(rgb);
    }

    private static int over(int fgArgb, int bgRgb) {
        double a = ((fgArgb >>> 24) & 0xff) / 255.0;
        int r = (int) Math.round(((fgArgb >> 16) & 0xff) * a + ((bgRgb >> 16) & 0xff) * (1.0 - a));
        int g = (int) Math.round(((fgArgb >> 8) & 0xff) * a + ((bgRgb >> 8) & 0xff) * (1.0 - a));
        int b = (int) Math.round((fgArgb & 0xff) * a + (bgRgb & 0xff) * (1.0 - a));
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }

    private static double contrast(int aRgb, int bRgb) {
        double l1 = luminance(aRgb), l2 = luminance(bRgb);
        return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
    }

    private static double colorDistance(int aRgb, int bRgb) {
        int dr = ((aRgb >> 16) & 0xff) - ((bRgb >> 16) & 0xff);
        int dg = ((aRgb >> 8) & 0xff) - ((bRgb >> 8) & 0xff);
        int db = (aRgb & 0xff) - (bRgb & 0xff);
        return Math.sqrt(dr * dr + dg * dg + db * db);
    }

    @Test public void solidKeysAndBarsMeetWcagAA() {
        for (KeyboardTheme t : new KeyboardTheme[]{KeyboardTheme.LIGHT, KeyboardTheme.DARK}) {
            String tag = t.dark ? "dark" : "light";
            assertTrue(tag + " char key", contrast(t.ink, t.keyChar) >= 4.5);
            assertTrue(tag + " func key", contrast(t.ink, t.keyFunc) >= 4.5);
            assertTrue(tag + " pressed key", contrast(t.ink, t.keyPressed) >= 4.5);
            assertTrue(tag + " commit key", contrast(t.accentText, t.accent) >= 4.5);
            assertTrue(tag + " board ink", contrast(t.ink, t.boardBg) >= 4.5);
            assertTrue(tag + " toolbar icon", contrast(t.accentIcon, t.boardBg) >= 4.5);
            assertTrue(tag + " chip", contrast(t.ink, t.chip) >= 4.5);
            assertTrue(tag + " forget danger", contrast(t.danger, t.chip) >= 4.5);
            assertTrue(tag + " symbol tile", contrast(t.ink, t.symbolTile) >= 4.5);
            assertTrue(tag + " candidate grid", contrast(t.ink, t.candidateGridBg) >= 4.5);
            assertTrue(tag + " slot active", contrast(t.ink, t.slotActive) >= 4.5);
            assertTrue(tag + " slot inactive", contrast(t.inkSecondary, t.slotTrack) >= 3.0);
        }
    }

    @Test public void currentCandidateStandsOutClearly() {
        for (KeyboardTheme t : new KeyboardTheme[]{KeyboardTheme.LIGHT, KeyboardTheme.DARK}) {
            String tag = t.dark ? "dark" : "light";
            // Current candidate text must be AAA (>= 7.0) on its neutral gray pill fill
            assertTrue(tag + " current candidate text contrast",
                    contrast(t.candidateCurrentText, t.candidateCurrentBg) >= 7.0);
            // Neutral gray (low chroma, no strong blue tint)
            int r = (t.candidateCurrentBg >> 16) & 0xff;
            int g = (t.candidateCurrentBg >> 8) & 0xff;
            int b = t.candidateCurrentBg & 0xff;
            int chroma = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
            assertTrue(tag + " current candidate stays neutral gray", chroma <= 20);
            // Current pill fill must be clearly distinct from bar bg and unselected grid tiles
            assertTrue(tag + " current bg vs grid tile",
                    colorDistance(t.candidateCurrentBg, t.candidateGridBg) >= 50.0);
            assertTrue(tag + " current bg vs boardBg",
                    colorDistance(t.candidateCurrentBg, t.boardBg) >= 35.0);
        }
        // In dark mode, current candidate must be brighter than both dark bar and unselected grid tiles
        assertTrue("dark current candidate brighter than grid tile",
                luminance(KeyboardTheme.DARK.candidateCurrentBg) > luminance(KeyboardTheme.DARK.candidateGridBg));
        assertTrue("dark current candidate brighter than board",
                luminance(KeyboardTheme.DARK.candidateCurrentBg) > luminance(KeyboardTheme.DARK.boardBg));
    }

    @Test public void pictureKeysAndBarsStayReadableOverExtremeImages() {
        int[] photos = {0xff000000, 0xff808080, 0xffffffff};
        int[] opacities = {50, 60, 75, 90};
        for (KeyboardTheme t : new KeyboardTheme[]{KeyboardTheme.LIGHT, KeyboardTheme.DARK}) {
            String tag = t.dark ? "dark" : "light";
            for (int photo : photos) {
                int veiled = over(t.pictureVeil, photo);
                int bar = over(t.barScrimOnPicture, veiled);
                assertTrue(tag + " bar scrim photo=" + Integer.toHexString(photo),
                        contrast(t.ink, bar) >= 4.5);
                for (int opacity : opacities) {
                    int charFill = over(t.keyFill(KeyboardTheme.KEY_CHAR, false, false, opacity), veiled);
                    assertTrue(tag + " char opacity=" + opacity + " photo=" + Integer.toHexString(photo),
                            contrast(t.ink, charFill) >= 4.5);
                    int funcFill = over(t.keyFill(KeyboardTheme.KEY_FUNC, false, false, opacity), veiled);
                    assertTrue(tag + " func opacity=" + opacity + " photo=" + Integer.toHexString(photo),
                            contrast(t.ink, funcFill) >= 4.5);
                    int pressedFill = over(t.keyFill(KeyboardTheme.KEY_CHAR, true, false, opacity), veiled);
                    assertTrue(tag + " pressed opacity=" + opacity + " photo=" + Integer.toHexString(photo),
                            contrast(t.ink, pressedFill) >= 4.5);
                }
            }
        }
    }

    @Test public void darkClauseHighlightIsReadableOnDarkAndLightFields() {
        int onDarkField = over(KeyboardTheme.DARK.clauseHighlight, 0xff121212);
        int onLightField = over(KeyboardTheme.DARK.clauseHighlight, 0xffffffff);
        assertTrue("white text on dark field", contrast(0xffffffff, onDarkField) >= 7.0);
        assertTrue("black text on light field", contrast(0xff000000, onLightField) >= 7.0);
    }

    @Test public void flickGuideBlendsMaintainContrast() {
        for (KeyboardTheme t : new KeyboardTheme[]{KeyboardTheme.LIGHT, KeyboardTheme.DARK}) {
            String tag = t.dark ? "dark" : "light";
            int neutral = KeyboardTheme.blend(t.guideKeyBase, t.guideNeutralTarget, 0.45f);
            int selected = KeyboardTheme.blend(t.guideKeyBase, t.guideAccent, 0.32f);
            assertTrue(tag + " guide neutral", contrast(t.ink, neutral) >= 7.0);
            assertTrue(tag + " guide selected", contrast(t.ink, selected) >= 4.5);
        }
    }

    @Test public void helpersClampAndPreserveRgb() {
        assertEquals(50, KeyboardTheme.clampOpacity(0));
        assertEquals(50, KeyboardTheme.clampOpacity(50));
        assertEquals(70, KeyboardTheme.clampOpacity(70));
        assertEquals(90, KeyboardTheme.clampOpacity(100));
        assertEquals(0x80123456, KeyboardTheme.withAlpha(0xff123456, 0x80));
        assertEquals(KeyboardTheme.DARK, KeyboardTheme.of(true));
        assertEquals(KeyboardTheme.LIGHT, KeyboardTheme.of(false));
    }
}
