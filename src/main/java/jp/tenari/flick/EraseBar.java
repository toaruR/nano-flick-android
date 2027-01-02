package jp.tenari.flick;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** ⌫ を滑らせている間、候補の帯の代わりに出す。消える文字に取り消し線を引く。 */
final class EraseBar extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private KeyboardTheme theme;
    private String kept="",struck="";

    EraseBar(Context context) {
        super(context);
        theme=KeyboardTheme.of(context);
        dp=getResources().getDisplayMetrics().density;
        paint.setTextSize(20*getResources().getDisplayMetrics().scaledDensity);
        setVisibility(GONE);
    }

    void setTheme(KeyboardTheme theme) {
        this.theme=theme;
        invalidate();
    }

    void show(String kept,String struck) {
        this.kept=kept.replace('\n','⏎');
        this.struck=struck.replace('\n','⏎');
        setContentDescription("削除する範囲、"+struck);
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float margin=16*dp,keptWidth=paint.measureText(kept),width=paint.measureText(struck);
        // 入りきらなければ末尾を右端に合わせる。消す範囲が長いときは、その始まりを見せる
        float x=Math.min(margin+keptWidth,Math.max(margin+60*dp,getWidth()-margin-width));
        float middle=getHeight()/2f,base=middle-(paint.ascent()+paint.descent())/2;
        paint.setColor(theme.ink);
        c.drawText(kept,x-keptWidth,base,paint);
        paint.setColor(theme.inkSecondary);
        c.drawText(struck,x+3*dp,base,paint);
        paint.setColor(theme.danger);
        c.drawRect(x+3*dp,middle-dp,x+3*dp+width,middle+dp,paint);
        paint.setColor(theme.accentIcon);
        c.drawRect(x,middle-13*dp,x+2*dp,middle+13*dp,paint);
    }
}
