package jp.tenari.flick;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** キー押下時に四方スワイプ時の文字を十字ポップアップ描画するオーバーレイ。配色の考え方は iOS 版の FlickGuideView.swift と同じ。 */
final class FlickGuideView extends View {
    /** 選択中でないタイルで、キーの地色に重ねる色の割合。白や黒の地が浮くのを和らげる。 */
    private static final float NEUTRAL_BLEND = 0.45f;
    private static final float ACCENT_BLEND = 0.32f;
    private static final int TILE_ALPHA = 0xf2;
    /** 背景画像があるときの、選択中のタイルの不透明度。ほかのタイルは周りのキーと同じ濃さにする。 */
    private static final int SELECTED_ALPHA_ON_PICTURE = 0xd9;
    private static final float RADIUS_DP = 8f;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path holes = new Path();
    private final View covered;
    private final float dp;
    private KeyboardTheme theme;

    private String[] labels;
    private FlickGuide.Layout layout;
    private int activeDirection;
    private int pictureOpacity;
    private float anchorX, anchorY, keyW, keyH, boundsBottom;

    /** covered はガイドの下になるビュー。描くときに {@link #clipOutTiles} を呼び、下の文字が透けて二重に見えないようにする。 */
    FlickGuideView(Context context, View covered) {
        super(context);
        this.covered = covered;
        this.theme = KeyboardTheme.of(context);
        dp = getResources().getDisplayMetrics().density;
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(theme.ink);
    }

    void setTheme(KeyboardTheme theme) {
        this.theme = theme;
        textPaint.setColor(theme.ink);
        invalidate();
    }

    /** 既定の View は AT_MOST で上限いっぱいの高さを取り、入力ビューを画面全体に広げてしまう。盤面の高さが決まるまでは 0 とする。 */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(exactSize(widthSpec), exactSize(heightSpec));
    }

    private static int exactSize(int spec) {
        return MeasureSpec.getMode(spec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(spec) : 0;
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (isShowing()) update();
    }

    void show(String[] labels, int direction, float anchorX, float anchorY, float keyW, float keyH,
            float boundsBottom, int pictureOpacity) {
        this.labels = labels;
        this.activeDirection = direction;
        this.anchorX = anchorX;
        this.anchorY = anchorY;
        this.keyW = keyW;
        this.keyH = keyH;
        this.boundsBottom = boundsBottom;
        this.pictureOpacity = pictureOpacity;
        update();
    }

    void updateDirection(int direction) {
        if (labels == null || activeDirection == direction) return;
        activeDirection = direction;
        update();
    }

    void hide() {
        if (labels == null) return;
        labels = null;
        update();
    }

    boolean isShowing() {
        return labels != null;
    }

    /** タイルの形を canvas の描画範囲から除く。 */
    void clipOutTiles(Canvas canvas) {
        if (!holes.isEmpty()) canvas.clipOutPath(holes);
    }

    private void update() {
        layout = null;
        holes.rewind();
        if (labels != null && getWidth() > 0 && getHeight() > 0) {
            float bottom = boundsBottom > 0 ? Math.min(getHeight(), boundsBottom) : getHeight();
            layout = FlickGuide.layout(
                    labels, anchorX, anchorY, keyW, keyH, 0f, 0f, getWidth(), bottom, dp);
            for (int dir = 0; dir < FlickGuide.DIR_COUNT; dir++) {
                if (layout.tiles[dir] == null) continue;
                setTileRect(layout.tiles[dir], dir == activeDirection);
                holes.addRoundRect(rect, RADIUS_DP * dp, RADIUS_DP * dp, Path.Direction.CW);
            }
        }
        invalidate();
        covered.invalidate();
    }

    private void setTileRect(FlickGuide.Tile tile, boolean selected) {
        float expand = selected ? 2f * dp : 0f;
        rect.set(tile.left - expand, tile.top - expand, tile.right + expand, tile.bottom + expand);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (layout == null) return;
        // 非選択タイルを先に描き、選択中タイルを最後に前面へ描く
        for (int dir = 0; dir < FlickGuide.DIR_COUNT; dir++) {
            FlickGuide.Tile tile = layout.tiles[dir];
            if (dir != activeDirection && tile != null) drawTile(canvas, tile, false);
        }
        if (activeDirection >= 0 && activeDirection < FlickGuide.DIR_COUNT) {
            FlickGuide.Tile selected = layout.tiles[activeDirection];
            if (selected != null) drawTile(canvas, selected, true);
        }
    }

    private void drawTile(Canvas canvas, FlickGuide.Tile tile, boolean selected) {
        float radius = RADIUS_DP * dp;
        boolean onPicture = pictureOpacity > 0;
        setTileRect(tile, selected);

        // 影。写真の上のキーには影がないので、ガイドにも付けない
        if (!onPicture) {
            fillPaint.setColor(theme.guideShadow);
            rect.offset(0, 1.5f * dp);
            canvas.drawRoundRect(rect, radius, radius, fillPaint);
            rect.offset(0, -1.5f * dp);
        }

        // 背景
        if (selected) {
            int base = onPicture ? theme.pictureCharRgb : theme.guideKeyBase;
            fillPaint.setColor(KeyboardTheme.blend(base, theme.guideAccent, ACCENT_BLEND));
            fillPaint.setAlpha(onPicture ? SELECTED_ALPHA_ON_PICTURE : TILE_ALPHA);
        } else if (onPicture) {
            fillPaint.setColor(theme.pictureCharRgb);
            fillPaint.setAlpha(KeyboardTheme.clampOpacity(pictureOpacity) * 255 / 100);
        } else {
            fillPaint.setColor(KeyboardTheme.blend(theme.guideKeyBase, theme.guideNeutralTarget, NEUTRAL_BLEND));
            fillPaint.setAlpha(TILE_ALPHA);
        }
        canvas.drawRoundRect(rect, radius, radius, fillPaint);

        // 枠線
        strokePaint.setStrokeWidth((selected ? 1.25f : onPicture ? 1f : 0.75f) * dp);
        strokePaint.setColor(selected ? theme.guideBorderSelected : onPicture ? theme.guideBorderOnPicture : theme.guideBorder);
        canvas.drawRoundRect(rect, radius, radius, strokePaint);

        // 文字
        textPaint.setColor(theme.ink);
        String text = tile.label;
        float baseSize = text.length() <= 1
                ? (selected ? 23f : 19f) * dp
                : (selected ? 14f : 13f) * dp;
        textPaint.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        textPaint.setTextSize(baseSize);
        float maxWidth = Math.max(4f, rect.width() - 6f * dp);
        float measured = textPaint.measureText(text);
        if (measured > maxWidth) {
            textPaint.setTextSize(Math.max(9f * dp, baseSize * (maxWidth / measured)));
        }
        float baseline = rect.centerY() - (textPaint.ascent() + textPaint.descent()) * 0.5f;
        canvas.drawText(text, rect.centerX(), baseline, textPaint);
    }
}
