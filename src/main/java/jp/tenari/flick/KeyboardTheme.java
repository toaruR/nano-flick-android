package jp.tenari.flick;

import android.content.Context;
import android.content.res.Configuration;

/**
 * キーボード本体の配色定義。
 * ダークモードは iOS 版の落ち着いたダークトーンを基準にし、
 * 変換候補のカレント表示は背景・非選択タイルと明確に見分けられる配色にする。
 */
final class KeyboardTheme {
    static final int KEY_CHAR = 0;
    static final int KEY_FUNC = 1;
    static final int KEY_COMMIT = 2;

    static final KeyboardTheme LIGHT = new KeyboardTheme(
            false,
            0xffd9e2ed, // boardBg
            0xffffffff, // keyChar
            0xffc2d2e4, // keyFunc
            0xff90bde6, // keyPressed
            0xff68c4ea, // keySelected
            0xffd9e2ed, // keyBorder
            0x6697a7b8, // keyBorderOnPicture
            0xff152a40, // ink
            0xff5a6878, // inkSecondary
            0xff145997, // accent
            0xffffffff, // accentText
            0xff145997, // accentIcon
            0xdd006abe, // handleFill
            0xffc93329, // danger (WCAG AA >= 4.5 on chip)
            0xffeef4fb, // chip
            0xffd0d5df, // slotTrack
            0xffbcc1ca, // slotActive
            0xffc4ccd6, // candidateCurrentBg (calm neutral gray pill, no blue)
            0xff152a40, // candidateCurrentText
            0xffeef4fb, // candidateGridBg
            0xffeaf1f9, // symbolTile
            0xffc2d2e4, // eraseTrack
            0xff90bde6, // eraseChosen
            0xff6b7f94, // eraseTick
            0xffffffff, // guideKeyBase
            0xffc2d2e4, // guideNeutralTarget
            0xff145997, // guideAccent
            0xffb6c5d6, // guideBorder
            0x6697a7b8, // guideBorderOnPicture
            0x8c145997, // guideBorderSelected
            0x1f000000, // guideShadow
            0x3dffffff, // pictureVeil (white 1.0, alpha 0.24)
            0x99ffffff, // barScrimOnPicture
            0xffffffff, // pictureCharRgb
            0xffdae5f0, // pictureFuncRgb (WCAG AA >= 4.5 with ink over black photo at 50%)
            0xff90bde6, // picturePressed
            0xffd3e8ff  // clauseHighlight
    );

    static final KeyboardTheme DARK = new KeyboardTheme(
            true,
            0xff161618, // boardBg
            0xff2c2c2e, // keyChar (iOS elevated secondarySystemGroupedBackground)
            0xff3a3a3c, // keyFunc (iOS systemGray4)
            0xff4f4f54, // keyPressed (iOS systemGray3+)
            0xff2a6fc2, // keySelected
            0xff161618, // keyBorder
            0x666e6e73, // keyBorderOnPicture
            0xffffffff, // ink (iOS dark label)
            0xff98989f, // inkSecondary (iOS secondaryLabel)
            0xff0e70d4, // accent (iOS dark systemBlue, WCAG AA >= 4.5 with white)
            0xffffffff, // accentText
            0xff58a6ff, // accentIcon
            0xdd3b99fc, // handleFill
            0xffff8078, // danger (iOS dark systemRed, WCAG AA >= 4.5 on chip)
            0xff3a3a3c, // chip
            0xff262629, // slotTrack
            0xff48484a, // slotActive
            0xff4c4c52, // candidateCurrentBg (calm neutral gray pill, lighter than dark bar & grid tiles)
            0xffffffff, // candidateCurrentText
            0xff2c2c2e, // candidateGridBg
            0xff2c2c2e, // symbolTile
            0xff2c2c2e, // eraseTrack
            0xff1f4d7a, // eraseChosen
            0xff8e8e93, // eraseTick
            0xff2c2c2e, // guideKeyBase
            0xff48484a, // guideNeutralTarget (iOS KeyColors.pressed)
            0xff0a84ff, // guideAccent (iOS dark tintColor)
            0xff545458, // guideBorder
            0x668e8e93, // guideBorderOnPicture
            0xaa58a6ff, // guideBorderSelected
            0x55000000, // guideShadow
            0x4d141414, // pictureVeil (iOS BoardImageTone.veil dark: white 0.08, alpha 0.30)
            0x99292929, // barScrimOnPicture (iOS colorBars dark: white 0.16, alpha 0.60)
            0xff292929, // pictureCharRgb (iOS BoardImageTone.key .character dark: white 0.16)
            0xff333333, // pictureFuncRgb (iOS BoardImageTone.key .function dark: white 0.20)
            0xeb616161, // picturePressed (iOS BoardImageTone.key .pressed dark: white 0.38, alpha 0.92)
            0x663b82f6  // clauseHighlight (translucent blue, readable on both dark & light EditText)
    );

    final boolean dark;
    final int boardBg;
    final int keyChar;
    final int keyFunc;
    final int keyPressed;
    final int keySelected;
    final int keyBorder;
    final int keyBorderOnPicture;
    final int ink;
    final int inkSecondary;
    final int accent;
    final int accentText;
    final int accentIcon;
    final int handleFill;
    final int danger;
    final int chip;
    final int slotTrack;
    final int slotActive;
    final int candidateCurrentBg;
    final int candidateCurrentText;
    final int candidateGridBg;
    final int symbolTile;
    final int eraseTrack;
    final int eraseChosen;
    final int eraseTick;
    final int guideKeyBase;
    final int guideNeutralTarget;
    final int guideAccent;
    final int guideBorder;
    final int guideBorderOnPicture;
    final int guideBorderSelected;
    final int guideShadow;
    final int pictureVeil;
    final int barScrimOnPicture;
    final int pictureCharRgb;
    final int pictureFuncRgb;
    final int picturePressed;
    final int clauseHighlight;

    private KeyboardTheme(
            boolean dark,
            int boardBg, int keyChar, int keyFunc, int keyPressed, int keySelected,
            int keyBorder, int keyBorderOnPicture,
            int ink, int inkSecondary,
            int accent, int accentText, int accentIcon, int handleFill, int danger,
            int chip, int slotTrack, int slotActive,
            int candidateCurrentBg, int candidateCurrentText,
            int candidateGridBg, int symbolTile,
            int eraseTrack, int eraseChosen, int eraseTick,
            int guideKeyBase, int guideNeutralTarget, int guideAccent,
            int guideBorder, int guideBorderOnPicture, int guideBorderSelected, int guideShadow,
            int pictureVeil, int barScrimOnPicture, int pictureCharRgb, int pictureFuncRgb, int picturePressed,
            int clauseHighlight) {
        this.dark = dark;
        this.boardBg = boardBg;
        this.keyChar = keyChar;
        this.keyFunc = keyFunc;
        this.keyPressed = keyPressed;
        this.keySelected = keySelected;
        this.keyBorder = keyBorder;
        this.keyBorderOnPicture = keyBorderOnPicture;
        this.ink = ink;
        this.inkSecondary = inkSecondary;
        this.accent = accent;
        this.accentText = accentText;
        this.accentIcon = accentIcon;
        this.handleFill = handleFill;
        this.danger = danger;
        this.chip = chip;
        this.slotTrack = slotTrack;
        this.slotActive = slotActive;
        this.candidateCurrentBg = candidateCurrentBg;
        this.candidateCurrentText = candidateCurrentText;
        this.candidateGridBg = candidateGridBg;
        this.symbolTile = symbolTile;
        this.eraseTrack = eraseTrack;
        this.eraseChosen = eraseChosen;
        this.eraseTick = eraseTick;
        this.guideKeyBase = guideKeyBase;
        this.guideNeutralTarget = guideNeutralTarget;
        this.guideAccent = guideAccent;
        this.guideBorder = guideBorder;
        this.guideBorderOnPicture = guideBorderOnPicture;
        this.guideBorderSelected = guideBorderSelected;
        this.guideShadow = guideShadow;
        this.pictureVeil = pictureVeil;
        this.barScrimOnPicture = barScrimOnPicture;
        this.pictureCharRgb = pictureCharRgb;
        this.pictureFuncRgb = pictureFuncRgb;
        this.picturePressed = picturePressed;
        this.clauseHighlight = clauseHighlight;
    }

    static boolean isDark(Configuration config) {
        return config != null && (config.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    static boolean isDark(Context context) {
        return context != null && isDark(context.getResources().getConfiguration());
    }

    static KeyboardTheme of(boolean dark) {
        return dark ? DARK : LIGHT;
    }

    static KeyboardTheme of(Context context) {
        return of(isDark(context));
    }

    int keyColor(int kind) {
        if (kind == KEY_COMMIT) return accent;
        if (kind == KEY_CHAR) return keyChar;
        return keyFunc;
    }

    int keyTextColor(int kind) {
        return kind == KEY_COMMIT ? accentText : ink;
    }

    /** 背景画像あり/なし・押下・選択状態に応じたキー塗りつぶし色。 */
    int keyFill(int kind, boolean pressed, boolean selected, int pictureOpacity) {
        if (selected) return keySelected;
        if (pictureOpacity > 0) {
            if (pressed) return picturePressed;
            if (kind == KEY_COMMIT) return accent;
            int clamped = clampOpacity(pictureOpacity);
            int rgb = kind == KEY_CHAR ? pictureCharRgb : pictureFuncRgb;
            return withAlpha(rgb, clamped * 255 / 100);
        }
        if (pressed) return keyPressed;
        return keyColor(kind);
    }

    static int clampOpacity(int percent) {
        return Math.max(50, Math.min(90, percent));
    }

    static int withAlpha(int argb, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (argb & 0x00ffffff);
    }

    /** base に color を amount の割合で重ねた不透明色。 */
    static int blend(int base, int color, float amount) {
        int result = 0xff;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int from = base >> shift & 0xff, to = color >> shift & 0xff;
            result = result << 8 | Math.round(from + (to - from) * amount);
        }
        return result;
    }
}
