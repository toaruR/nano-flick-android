package jp.tenari.flick;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** ⌫ を滑らせている間、候補の帯の代わりに出す。消える文字に取り消し線を引く。 */
final class EraseBar extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private String kept="",struck="";

    EraseBar(Context context) {
        super(context);
        dp=getResources().getDisplayMetrics().density;
        paint.setTextSize(20*getResources().getDisplayMetrics().scaledDensity);
        setVisibility(GONE);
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
        paint.setColor(0xff152a40);
        c.drawText(kept,x-keptWidth,base,paint);
        paint.setColor(0xff7a8794);
        c.drawText(struck,x+3*dp,base,paint);
        paint.setColor(0xffd63c32);
        c.drawRect(x+3*dp,middle-dp,x+3*dp+width,middle+dp,paint);
        paint.setColor(0xff145997);
        c.drawRect(x,middle-13*dp,x+2*dp,middle+13*dp,paint);
    }
}
