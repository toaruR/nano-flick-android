package jp.tenari.flick;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 盤面変形を持たない標準矩形の QWERTY キーボード盤面。 */
final class QwertyBoard extends ViewGroup {
    interface Listener {
        void onFeedback(View view);
        void onKey(QwertyLayout.Key key);
        void onSlideCursor(int delta);
        void onEraseStart();
        void onEraseProgress(View key, float startX, float currentX);
        void onEraseEnd(boolean commit);
    }

    private static final int INK = 0xff152a40;
    private static final int BLUE = 0xff145997;
    private static final int FUNCTION = 0xffc2d2e4;
    private static final int PRESSED = 0xff90bde6;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final Listener listener;
    private final List<TextView> views = new ArrayList<>(34);
    private final List<RectF> rects = new ArrayList<>(34);
    private List<QwertyLayout.Key> keys = Collections.emptyList();
    private int activeShift;
    int pictureOpacity;

    private View eraseKey;
    private float eraseStart;
    private float eraseX;

    QwertyBoard(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        this.dp = getResources().getDisplayMetrics().density;
    }

    void render(List<QwertyLayout.Key> nextKeys, int activeShift) {
        boolean structureChanged = keys.size() != nextKeys.size();
        if (!structureChanged) {
            for (int i = 0; i < nextKeys.size(); i++) {
                QwertyLayout.Key a = keys.get(i), b = nextKeys.get(i);
                if (a.col != b.col || a.row != b.row || a.width != b.width) {
                    structureChanged = true;
                    break;
                }
            }
        }
        this.keys = nextKeys;
        this.activeShift = activeShift;
        ensurePool(nextKeys.size());
        for (int i = 0; i < views.size(); i++) {
            TextView view = views.get(i);
            if (i < nextKeys.size()) {
                QwertyLayout.Key key = nextKeys.get(i);
                view.setVisibility(View.VISIBLE);
                view.setText(key.label);
                view.setContentDescription(key.description);
                view.setTextColor(key.kind == QwertyLayout.Kind.ENTER ? -1 : INK);
                view.setTag(key);
            } else {
                view.setVisibility(View.GONE);
                view.setPressed(false);
                view.setTag(null);
            }
        }
        if (structureChanged) requestLayout();
        invalidate();
    }

    void showErase(View key, float start, float x) {
        eraseKey = key;
        eraseStart = start;
        eraseX = x;
        invalidate();
    }

    private void ensurePool(int count) {
        while (views.size() < count) {
            TextView tile = createKeyView();
            views.add(tile);
            rects.add(new RectF());
            addView(tile);
        }
    }

    private TextView createKeyView() {
        TextView view = new TextView(getContext());
        view.setGravity(Gravity.CENTER);
        view.setSingleLine();
        view.setTextColor(INK);
        view.setBackground(null);
        view.setSoundEffectsEnabled(false);
        view.setAutoSizeTextTypeUniformWithConfiguration(10, 18, 1, TypedValue.COMPLEX_UNIT_SP);
        view.setOnTouchListener(new View.OnTouchListener() {
            float downX;
            boolean repeated;
            boolean sliding;
            int cursorSteps;

            final Runnable repeatDelete = new Runnable() {
                @Override public void run() {
                    Object tag = view.getTag();
                    if (!(tag instanceof QwertyLayout.Key)) return;
                    QwertyLayout.Key current = (QwertyLayout.Key) tag;
                    if (current.kind != QwertyLayout.Kind.DELETE || !view.isPressed() || !view.isAttachedToWindow()) return;
                    repeated = true;
                    listener.onKey(current);
                    view.postDelayed(this, 75);
                }
            };

            @Override public boolean onTouch(View v, MotionEvent event) {
                Object tag = view.getTag();
                if (!(tag instanceof QwertyLayout.Key)) return false;
                QwertyLayout.Key key = (QwertyLayout.Key) tag;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getX();
                        repeated = false;
                        sliding = false;
                        cursorSteps = 0;
                        view.setPressed(true);
                        listener.onFeedback(view);
                        if (key.kind == QwertyLayout.Kind.DELETE) view.postDelayed(repeatDelete, 400);
                        invalidate();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (key.kind == QwertyLayout.Kind.DELETE) {
                            float startPx = view.getLeft() + downX;
                            float curPx = view.getLeft() + event.getX();
                            int count = Engine.eraseCount(startPx / dp, curPx / dp);
                            if (!sliding && !repeated && count > 0) {
                                sliding = true;
                                view.removeCallbacks(repeatDelete);
                                listener.onEraseStart();
                            }
                            if (sliding) listener.onEraseProgress(view, startPx, curPx);
                        } else if (key.kind == QwertyLayout.Kind.SPACE) {
                            int steps = (int) ((event.getX() - downX) / (24 * dp));
                            if (steps != cursorSteps) {
                                int delta = steps - cursorSteps;
                                cursorSteps = steps;
                                sliding = true;
                                listener.onSlideCursor(delta);
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                    case MotionEvent.ACTION_UP:
                        view.removeCallbacks(repeatDelete);
                        view.setPressed(false);
                        boolean up = event.getActionMasked() == MotionEvent.ACTION_UP;
                        if (sliding && key.kind == QwertyLayout.Kind.DELETE) {
                            listener.onEraseEnd(up);
                        } else if (!sliding && !repeated && up) {
                            boolean inside = event.getX() >= 0 && event.getX() <= view.getWidth()
                                    && event.getY() >= 0 && event.getY() <= view.getHeight();
                            if (key.kind == QwertyLayout.Kind.TEXT || key.kind == QwertyLayout.Kind.DELETE || inside) {
                                listener.onKey(key);
                            }
                        }
                        invalidate();
                        return true;
                    default:
                        return false;
                }
            }
        });
        return view;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        float colWidth = width / (float) QwertyLayout.COLUMNS;
        float rowHeight = height / (float) QwertyLayout.ROWS;
        float padX = 1.5f * dp;
        float padY = 2.5f * dp;
        for (int i = 0; i < keys.size(); i++) {
            QwertyLayout.Key key = keys.get(i);
            float left = key.col * colWidth + padX;
            float top = key.row * rowHeight + padY;
            float right = (key.col + key.width) * colWidth - padX;
            float bottom = (key.row + 1) * rowHeight - padY;
            rects.get(i).set(left, top, right, bottom);
            int w = Math.max(1, Math.round(right - left));
            int h = Math.max(1, Math.round(bottom - top));
            TextView child = views.get(i);
            child.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            child.layout(Math.round(left), Math.round(top), Math.round(left) + w, Math.round(top) + h);
        }
        invalidate();
    }

    private int fillColor(QwertyLayout.Key key, boolean pressed) {
        if (key.kind == QwertyLayout.Kind.ENTER) return pressed ? PRESSED : BLUE;
        if (pressed || (key.kind == QwertyLayout.Kind.SHIFT && activeShift != 0)) return PRESSED;
        if (key.kind == QwertyLayout.Kind.TEXT || key.kind == QwertyLayout.Kind.SPACE) return -1;
        return FUNCTION;
    }

    private void drawErase(Canvas c) {
        float right = eraseKey.getRight();
        float top = eraseKey.getTop() + 2 * dp;
        float bottom = eraseKey.getBottom() - 2 * dp;
        float center = (eraseKey.getLeft() + right) / 2f;
        float middle = (top + bottom) / 2f;
        float half = 24 * dp;
        float knob = Math.max(half, Math.min(right - half, center + eraseX - eraseStart));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(FUNCTION);
        c.drawRoundRect(0, top, right, bottom, 8 * dp, 8 * dp, paint);
        paint.setColor(PRESSED);
        c.drawRoundRect(knob, top, right, bottom, 8 * dp, 8 * dp, paint);
        paint.setColor(0xff6b7f94);
        float step = Engine.eraseStep(eraseStart / dp) * dp;
        int index = 0;
        for (float tick = center - Engine.ERASE_SLACK * dp; tick > 4 * dp; tick -= step) {
            float length = (index++ % 5 == 4 ? 8 : 4) * dp;
            c.drawRect(tick - .75f * dp, middle - length, tick + .75f * dp, middle + length, paint);
        }
        paint.setColor(BLUE);
        c.drawRoundRect(knob - half, top, knob + half, bottom, 8 * dp, 8 * dp, paint);
        paint.setColor(-1);
        paint.setTextSize(18 * dp);
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText("⌫", knob, middle - (paint.ascent() + paint.descent()) / 2f, paint);
    }

    @Override protected void dispatchDraw(Canvas c) {
        float radius = 5 * dp;
        for (int i = 0; i < keys.size(); i++) {
            QwertyLayout.Key key = keys.get(i);
            TextView child = views.get(i);
            RectF rect = rects.get(i);
            int color = fillColor(key, child.isPressed());
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            if (pictureOpacity > 0 && !child.isPressed() && color != BLUE && color != PRESSED) {
                paint.setAlpha(pictureOpacity * 255 / 100);
            }
            c.drawRoundRect(rect, radius, radius, paint);
            drawChild(c, child, getDrawingTime());
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth((pictureOpacity > 0 ? 1 : 1.5f) * dp);
            paint.setColor(pictureOpacity > 0 ? 0x6697a7b8 : 0xffd9e2ed);
            c.drawRoundRect(rect, radius, radius, paint);
        }
        if (eraseKey != null) drawErase(c);
    }
}
