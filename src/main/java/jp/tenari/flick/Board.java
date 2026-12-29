package jp.tenari.flick;

import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.TextView;

final class Board extends ViewGroup {
    final Mesh mesh=new Mesh();
    private final SharedPreferences prefs;
    private final Region clip=new Region();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final Path[] paths=new Path[21];
    private final Region[] hits=new Region[21];
    private final int[] colors=new int[21];
    boolean shaping,individual;
    private final Matrix transform=new Matrix();
    private final float[] dx=new float[21],dy=new float[21],scale=new float[21];
    private float startX,startY;
    private int selected=-1;
    private String prefix;

    void resetShape() {
        mesh.reset();
        java.util.Arrays.fill(dx,0);
        java.util.Arrays.fill(dy,0);
        java.util.Arrays.fill(scale,1);
        requestLayout();
    }

    void resize(float delta) {
        if (selected<0) return;
        scale[selected]=Math.max(.6f,Math.min(1.6f,scale[selected]+delta));
        requestLayout();
    }

    void toggleMode() {
        individual=!individual;
        selected=-1;
        invalidate();
    }
    private int drag=-1;
    private View target;
    private View eraseKey;
    private float eraseStart,eraseX;

    /** ⌫ の段に目盛りを重ね、つまみを指に合わせる。key が null なら消す。 */
    void showErase(View key,float start,float x) {
        eraseKey=key;
        eraseStart=start;
        eraseX=x;
        invalidate();
    }

    private void drawErase(Canvas c) {
        float right=eraseKey.getRight(),top=eraseKey.getTop()+2*dp,bottom=eraseKey.getBottom()-2*dp;
        float center=(eraseKey.getLeft()+right)/2,middle=(top+bottom)/2,half=24*dp;
        float knob=Math.max(half,Math.min(right-half,center+eraseX-eraseStart));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffc2d2e4);
        c.drawRoundRect(0,top,right,bottom,8*dp,8*dp,paint);
        paint.setColor(0xff90bde6);
        c.drawRoundRect(knob,top,right,bottom,8*dp,8*dp,paint);
        // つまみが目盛りに届くと 1 文字増える
        paint.setColor(0xff6b7f94);
        float step=Engine.eraseStep(eraseStart/dp)*dp;
        int index=0;
        for (float tick=center-Engine.ERASE_SLACK*dp;tick>4*dp;tick-=step) {
            float length=(index++%5==4 ? 8 : 4)*dp;
            c.drawRect(tick-.75f*dp,middle-length,tick+.75f*dp,middle+length,paint);
        }
        paint.setColor(0xff145997);
        c.drawRoundRect(knob-half,top,knob+half,bottom,8*dp,8*dp,paint);
        paint.setColor(-1);
        paint.setTextSize(18*dp);
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText("⌫",knob,middle-(paint.ascent()+paint.descent())/2,paint);
    }

    Board(Context context) {
        super(context);
        this.prefs=context.getSharedPreferences("settings",0);
        dp=getResources().getDisplayMetrics().density;
        reload();
    }

    void reload() {
        prefix=getResources().getConfiguration().orientation==2 ? "land." : "";
        individual=false;
        selected=-1;
        for (int i=0;i<21;i++) {
            dx[i]=prefs.getFloat(prefix+"x"+i,0);
            dy[i]=prefs.getFloat(prefix+"y"+i,0);
            scale[i]=prefs.getFloat(prefix+"s"+i,1);
        }
        mesh.reset();
        for (int i=0;i<18;i++) mesh.p[i]=prefs.getFloat(prefix+"mesh"+i,mesh.p[i]);
        if (!mesh.valid()) mesh.reset();
        shaping=false;
        requestLayout();
    }

    void save() {
        SharedPreferences.Editor edit=prefs.edit();
        for (int i=0;i<18;i++) edit.putFloat(prefix+"mesh"+i,mesh.p[i]);
        for (int i=0;i<21;i++) {
            edit.putFloat(prefix+"x"+i,dx[i]);
            edit.putFloat(prefix+"y"+i,dy[i]);
            edit.putFloat(prefix+"s"+i,scale[i]);
        }
        edit.apply();
        reload();
    }

    void add(TextView key,int color) {
        int i=getChildCount();
        paths[i]=new Path();
        hits[i]=new Region();
        colors[i]=color;
        key.setBackground(null);
        key.setAutoSizeTextTypeUniformWithConfiguration(9,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        addView(key);
    }

    @Override protected void onMeasure(int width,int height) {
        setMeasuredDimension(MeasureSpec.getSize(width),MeasureSpec.getSize(height));
    }

    @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
        clip.set(0,0,getWidth(),getHeight());
        int index=0;
        for (int row=0;row<4;row++) {
            for (int col=0;col<10;) {
                int step=row==2 && col>=8 ? 1 : 2;
                float y=row*.25f;
                Path path=paths[index];
                path.rewind();
                float left=col/10f,right=(col+step)/10f;
                point(path,left,y,true);
                for (int j=1;j<=8;j++) point(path,left+step*j/80f,y,false);
                for (int j=1;j<=8;j++) point(path,right,y+j/32f,false);
                for (int j=1;j<=8;j++) point(path,right-step*j/80f,y+.25f,false);
                for (int j=1;j<=8;j++) point(path,left,y+.25f-j/32f,false);
                path.close();
                float x=(col+step*.5f)/10;
                int cx=px(x,y+.125f),cy=py(x,y+.125f);
                int tx=Math.max(0,Math.min(getWidth(),cx+Math.round(dx[index]*getWidth())));
                int ty=Math.max(0,Math.min(getHeight(),cy+Math.round(dy[index]*getHeight())));
                transform.setScale(scale[index],scale[index],cx,cy);
                transform.postTranslate(tx-cx,ty-cy);
                path.transform(transform);
                hits[index].setPath(path,clip);
                cx=tx;
                cy=ty;
                int w=Math.max(1,px((col+step)/10f,y+.125f)-px(col/10f,y+.125f));
                int h=Math.max(1,py(x,y+.25f)-py(x,y));
                w=Math.round(w*scale[index]);
                h=Math.round(h*scale[index]);
                View key=getChildAt(index++);
                key.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
                key.layout(cx-w/2,cy-h/2,cx-w/2+w,cy-h/2+h);
                col+=step;
            }
        }
        invalidate();
    }

    private int px(float x,float y) { return Math.round(mesh.at(x,y,0)*getWidth()); }
    private int py(float x,float y) { return Math.round(mesh.at(x,y,1)*getHeight()); }
    private void point(Path p,float x,float y,boolean start) {
        if (start) p.moveTo(px(x,y),py(x,y)); else p.lineTo(px(x,y),py(x,y));
    }

    @Override protected void dispatchDraw(Canvas c) {
        for (int i=0;i<getChildCount();i++) {
            View key=getChildAt(i);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(i==selected ? 0xff68c4ea : key.isPressed()?0xff90bde6:colors[i]);
            c.drawPath(paths[i],paint);
            c.save();
            c.clipPath(paths[i]);
            drawChild(c,key,getDrawingTime());
            c.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3*dp);
            paint.setColor(0xffd9e2ed);
            c.drawPath(paths[i],paint);
        }
        if (eraseKey!=null) drawErase(c);
        if (shaping && !individual) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xdd006abe);
            for (int i=0;i<18;i+=2)
                c.drawCircle(mesh.p[i]*getWidth(),mesh.p[i+1]*getHeight(),14*dp,paint);
        }
    }

    private int hit(float x,float y) {
        for (int i=getChildCount()-1;i>=0;i--)
            if (hits[i].contains((int)x,(int)y)) return i;
        return -1;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        float x=e.getX(),y=e.getY();
        int action=e.getActionMasked();
        if (shaping && individual) {
            if (action==MotionEvent.ACTION_DOWN) {
                selected=hit(x,y);
                if (selected>=0) {
                    startX=x-dx[selected]*getWidth();
                    startY=y-dy[selected]*getHeight();
                }
                invalidate();
            } else if (selected>=0 && (action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_UP)) {
                dx[selected]=(x-startX)/getWidth();
                dy[selected]=(y-startY)/getHeight();
                requestLayout();
            }
            return true;
        }
        if (shaping) {
            if (action==MotionEvent.ACTION_DOWN) {
                double best=40*dp;
                drag=-1;
                for (int i=0;i<18;i+=2) {
                    double dist=Math.hypot(x-mesh.p[i]*getWidth(),y-mesh.p[i+1]*getHeight());
                    if (dist<best) { best=dist; drag=i/2; }
                }
            } else if ((action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_UP) && drag>=0) {
                mesh.move(drag,x/getWidth(),y/getHeight());
                requestLayout();
            }
            return true;
        }
        if (action==MotionEvent.ACTION_DOWN) {
            int index=hit(x,y);
            target=index<0 ? null : getChildAt(index);
        }
        if (target!=null) {
            target.dispatchTouchEvent(e);
            if (action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_UP) target=null;
            invalidate();
        }
        return true;
    }
}
