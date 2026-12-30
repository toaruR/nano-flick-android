package jp.tenari.flick;

import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.Arrays;

final class Board extends ViewGroup {
    static final int SLOT_COUNT=3;
    final Mesh mesh=new Mesh();
    private final SharedPreferences prefs;
    private final Region clip=new Region();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final Path[] paths=new Path[21];
    private final Region[] hits=new Region[21];
    private final int[] colors=new int[21];
    boolean shaping,individual;
    int heightPercent=100;
    int pictureOpacity;
    private final Matrix transform=new Matrix();
    private final float[] dx=new float[21],dy=new float[21],scale=new float[21];
    private float startX,startY;
    private int selected=-1;
    private String prefix;
    private final ArrayDeque<Shape> undo=new ArrayDeque<>();
    private Shape beforeChange;
    private RectF movingBounds;
    private Runnable undoChanged;

    private static final class Shape {
        final float[] points, dx, dy, scale;
        final int height;

        Shape(Board board) {
            points=board.mesh.p.clone();
            dx=board.dx.clone();
            dy=board.dy.clone();
            scale=board.scale.clone();
            height=board.heightPercent;
        }

        boolean matches(Board board) {
            return height==board.heightPercent && Arrays.equals(points,board.mesh.p) &&
                    Arrays.equals(dx,board.dx) && Arrays.equals(dy,board.dy) && Arrays.equals(scale,board.scale);
        }
    }

    void startAdjusting(Runnable changed) {
        undoChanged=changed;
        shaping=true;
        invalidate();
    }

    void beginChange() { beforeChange=new Shape(this); }

    void endChange(boolean cancelled) {
        Shape previous=beforeChange;
        beforeChange=null;
        movingBounds=null;
        if (previous==null || previous.matches(this)) return;
        if (cancelled) restore(previous);
        else undo.addLast(previous);
        if (undoChanged!=null) undoChanged.run();
    }

    boolean canUndo() { return !undo.isEmpty(); }

    void undo() {
        if (!canUndo()) return;
        restore(undo.removeLast());
        if (undoChanged!=null) undoChanged.run();
    }

    private void restore(Shape shape) {
        System.arraycopy(shape.points,0,mesh.p,0,mesh.p.length);
        System.arraycopy(shape.dx,0,dx,0,dx.length);
        System.arraycopy(shape.dy,0,dy,0,dy.length);
        System.arraycopy(shape.scale,0,scale,0,scale.length);
        heightPercent=shape.height;
        requestLayout();
    }

    void beginMove() {
        beginChange();
        movingBounds=new RectF();
        RectF bounds=new RectF();
        for (Path path:paths) {
            path.computeBounds(bounds,true);
            movingBounds.union(bounds);
        }
        for (int y=0;y<=12;y++) for (int x=0;x<=12;x++) {
            float u=x/12f,v=y/12f;
            movingBounds.union(mesh.at(u,v,0)*getWidth(),mesh.at(u,v,1)*getHeight());
        }
    }

    void moveFromStart(float x,float y) {
        int width=getWidth(), height=getHeight();
        if (beforeChange==null || movingBounds==null || width==0 || height==0) return;
        float[] factor=mesh.moveAll(beforeChange.points,x/width,y/height,
                movingBounds.left/width,movingBounds.top/height,movingBounds.right/width,movingBounds.bottom/height);
        for (int i=0;i<dx.length;i++) {
            dx[i]=beforeChange.dx[i]*factor[0];
            dy[i]=beforeChange.dy[i]*factor[1];
        }
        requestLayout();
    }

    void resetShape() {
        beginChange();
        if (!individual) {
            mesh.reset();
            heightPercent=100;
        } else if (selected>=0) {
            dx[selected]=dy[selected]=0;
            scale[selected]=1;
        } else {
            Arrays.fill(dx,0);
            Arrays.fill(dy,0);
            Arrays.fill(scale,1);
        }
        requestLayout();
        endChange(false);
    }

    void resize(float delta) {
        if (selected<0) return;
        beginChange();
        scale[selected]=Math.max(.6f,Math.min(1.6f,scale[selected]+delta));
        requestLayout();
        endChange(false);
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
        undo.clear();
        beforeChange=null;
        movingBounds=null;
        undoChanged=null;
        prefix=prefix(slot(),getResources().getConfiguration().orientation==2);
        heightPercent=prefs.getInt(prefix+"board.height.percent",100);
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

    int slot() {
        return Math.max(0,Math.min(SLOT_COUNT-1,prefs.getInt("board.slot",0)));
    }

    private static String prefix(int slot,boolean landscape) {
        return (slot==0 ? "" : "slot"+slot+".")+(landscape ? "land." : "");
    }

    void selectSlot(int next) {
        int current=slot();
        if (next==current || next<0 || next>=SLOT_COUNT) return;
        SharedPreferences.Editor edit=prefs.edit();
        String initialized="board.slot."+next;
        if (next>0 && !prefs.getBoolean(initialized,false)) {
            for (boolean landscape:new boolean[]{false,true}) {
                String from=prefix(current,landscape), to=prefix(next,landscape);
                edit.putInt(to+"board.height.percent",prefs.getInt(from+"board.height.percent",100));
                for (int i=0;i<21;i++) {
                    for (String key:new String[]{"x"+i,"y"+i,"s"+i}) {
                        if (prefs.contains(from+key)) edit.putFloat(to+key,prefs.getFloat(from+key,0));
                    }
                }
                for (int i=0;i<18;i++) {
                    String key="mesh"+i;
                    if (prefs.contains(from+key)) edit.putFloat(to+key,prefs.getFloat(from+key,0));
                }
            }
            edit.putBoolean(initialized,true);
        }
        edit.putInt("board.slot",next).apply();
        reload();
    }

    void save() {
        SharedPreferences.Editor edit=prefs.edit();
        edit.putInt(prefix+"board.height.percent",heightPercent);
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
            if (pictureOpacity>0 && !key.isPressed() && i!=selected && colors[i]!=0xff145997)
                paint.setAlpha(pictureOpacity*255/100);
            c.drawPath(paths[i],paint);
            c.save();
            c.clipPath(paths[i]);
            drawChild(c,key,getDrawingTime());
            c.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth((pictureOpacity>0 ? 1 : 3)*dp);
            paint.setColor(pictureOpacity>0 ? 0x6697a7b8 : 0xffd9e2ed);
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
                    beginChange();
                    startX=x-dx[selected]*getWidth();
                    startY=y-dy[selected]*getHeight();
                }
                invalidate();
            } else if (selected>=0 && (action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_UP)) {
                dx[selected]=(x-startX)/getWidth();
                dy[selected]=(y-startY)/getHeight();
                requestLayout();
            }
            if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL)
                endChange(action==MotionEvent.ACTION_CANCEL);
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
                if (drag>=0) beginChange();
            } else if ((action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_UP) && drag>=0) {
                mesh.move(drag,x/getWidth(),y/getHeight());
                requestLayout();
            }
            if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) {
                endChange(action==MotionEvent.ACTION_CANCEL);
                drag=-1;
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
