package jp.tenari.flick;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.io.IOException;

/** 盤面を変形する様子を、音なしで繰り返す。体験を始める前に、何を試せるのかを見せる。 */
final class BoardDemo extends FrameLayout implements TextureView.SurfaceTextureListener {
    private static final int VIDEO_WIDTH = 1080, VIDEO_HEIGHT = 632;

    private final TextureView video;
    private final ImageView still;
    private final TextView mark;
    private final ViewTreeObserver.OnScrollChangedListener onScroll = this::update;
    private MediaPlayer player;
    private Surface surface;
    private boolean prepared, failed;
    /** たたいて選んだ再生か停止。null の間は、端末のアニメーションの設定に合わせる。 */
    private Boolean choice;

    BoardDemo(Context context) {
        super(context);
        float density = getResources().getDisplayMetrics().density;
        video = new TextureView(context);
        video.setSurfaceTextureListener(this);
        addView(video, -1, -1);
        still = new ImageView(context);
        still.setImageResource(R.drawable.board_demo_still);
        still.setScaleType(ImageView.ScaleType.FIT_XY);
        addView(still, -1, -1);
        mark = new TextView(context);
        mark.setText("▶");
        mark.setTextColor(Color.WHITE);
        mark.setTextSize(24);
        mark.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(0x8c000000);
        mark.setBackground(circle);
        mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int size = Math.round(56 * density);
        addView(mark, new LayoutParams(size, size, Gravity.CENTER));
        setContentDescription("盤面の四隅と辺を引いて形を変え、キーを動かす様子。押すと再生と停止を切り替えます");
        setOnClickListener(v -> {
            choice = !wantsPlay();
            failed = false;
            update();
        });
    }

    @Override public CharSequence getAccessibilityClassName() {
        return Button.class.getName();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(width * VIDEO_HEIGHT / VIDEO_WIDTH, MeasureSpec.EXACTLY));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnScrollChangedListener(onScroll);
    }

    @Override protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnScrollChangedListener(onScroll);
        release();
        super.onDetachedFromWindow();
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        post(this::update);
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        // 親のコンストラクターからも呼ばれることがある
        if (video == null) return;
        if (visibility == VISIBLE) update();
        else release();
    }

    @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (video == null) return;
        if (isShown()) update();
        else release();
    }

    private boolean wantsPlay() {
        return choice != null ? choice : ValueAnimator.areAnimatorsEnabled();
    }

    private boolean onScreen() {
        return isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown()
                && getGlobalVisibleRect(new Rect());
    }

    private void update() {
        boolean wants = wantsPlay();
        mark.setVisibility(wants && !failed ? GONE : VISIBLE);
        boolean plays = wants && onScreen();
        if (plays && player == null && !failed) open();
        if (!prepared) return;
        if (plays) {
            if (!player.isPlaying()) player.start();
        } else if (player.isPlaying()) {
            player.pause();
        }
    }

    private void open() {
        if (!video.isAvailable()) return;
        MediaPlayer next = new MediaPlayer();
        player = next;
        try (AssetFileDescriptor file = getResources().openRawResourceFd(R.raw.board_demo)) {
            next.setDataSource(file.getFileDescriptor(), file.getStartOffset(), file.getLength());
            surface = new Surface(video.getSurfaceTexture());
            next.setSurface(surface);
            next.setLooping(true);
            next.setVolume(0, 0);
            next.setOnPreparedListener(ready -> {
                if (player != ready) return;
                prepared = true;
                update();
            });
            next.setOnInfoListener((source, what, extra) -> {
                if (player == source && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) still.setVisibility(GONE);
                return false;
            });
            next.setOnErrorListener((source, what, extra) -> {
                if (player == source) fail();
                return true;
            });
            next.prepareAsync();
        } catch (IOException | RuntimeException e) {
            fail();
        }
    }

    /** 再生できない端末では静止画を出したままにし、たたくまで試し直さない。 */
    private void fail() {
        release();
        failed = true;
        mark.setVisibility(VISIBLE);
    }

    private void release() {
        prepared = false;
        still.setVisibility(VISIBLE);
        if (player != null) player.release();
        player = null;
        if (surface != null) surface.release();
        surface = null;
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        update();
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {}

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        release();
        return true;
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
}
