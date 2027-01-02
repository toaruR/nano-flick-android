package jp.tenari.flick;

import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.Arrays;

final class Board extends ViewGroup {
    static final int SLOT_COUNT=3;
    private static final int EDGE_SAMPLES=8;
    private static final int OUTLINE_POINTS=4*EDGE_SAMPLES;
    private static final int CORNER_TRIM_DP=8;
    private static final int SHARP_CORNER_TRIM_DP=20;
    private static final int HANDLE_RADIUS_DP=14;
    final Mesh mesh=new Mesh();
    private final SharedPreferences prefs;
    private final Region clip=new Region();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final Path[] paths=new Path[21];
    private final float[] outlineX=new float[OUTLINE_POINTS],outlineY=new float[OUTLINE_POINTS];
    private final float[] beforeCorner=new float[4],afterCorner=new float[4];
    private final Region[] hits=new Region[21];
    private final KeyBoundary.Outline[] touchOutlines=new KeyBoundary.Outline[21];
    private final int[] keyKinds=new int[21];
    private final int[] keyIds=new int[21];
    private KeyboardTheme theme;
    boolean shaping,individual;
    int heightPercent=100;
    int pictureOpacity;
    private final Matrix transform=new Matrix();
    private final float[] dx=new float[21],dy=new float[21],scale=new float[21];
    KeyBoundary touchNeighbor;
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

    void resetAllAndSave() {
        mesh.reset();
        heightPercent=100;
        Arrays.fill(dx,0);
        Arrays.fill(dy,0);
        Arrays.fill(scale,1);
        save();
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
        paint.setColor(theme.eraseTrack);
        c.drawRoundRect(0,top,right,bottom,8*dp,8*dp,paint);
        paint.setColor(theme.eraseChosen);
        c.drawRoundRect(knob,top,right,bottom,8*dp,8*dp,paint);
        // つまみが目盛りに届くと 1 文字増える
        paint.setColor(theme.eraseTick);
        float step=Engine.eraseStep(eraseStart/dp)*dp;
        int index=0;
        for (float tick=center-Engine.ERASE_SLACK*dp;tick>4*dp;tick-=step) {
            float length=(index++%5==4 ? 8 : 4)*dp;
            c.drawRect(tick-.75f*dp,middle-length,tick+.75f*dp,middle+length,paint);
        }
        paint.setColor(theme.accent);
        c.drawRoundRect(knob-half,top,knob+half,bottom,8*dp,8*dp,paint);
        paint.setColor(theme.accentText);
        paint.setTextSize(18*dp);
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText("⌫",knob,middle-(paint.ascent()+paint.descent())/2,paint);
    }

    Board(Context context) {
        super(context);
        this.prefs=context.getSharedPreferences("settings",0);
        this.theme=KeyboardTheme.of(context);
        dp=getResources().getDisplayMetrics().density;
        reload();
    }

    void setTheme(KeyboardTheme theme) {
        this.theme=theme;
        invalidate();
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
        if (next==slot() || next<0 || next>=SLOT_COUNT) return;
        prefs.edit().putInt("board.slot",next).apply();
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

    void add(TextView key,int kind,int id) {
        int i=getChildCount();
        paths[i]=new Path();
        hits[i]=new Region();
        keyKinds[i]=kind;
        keyIds[i]=id;
        key.setBackground(null);
        key.setAutoSizeTextTypeUniformWithConfiguration(9,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        addView(key);
    }

    @Override protected void onMeasure(int width,int height) {
        setMeasuredDimension(MeasureSpec.getSize(width),MeasureSpec.getSize(height));
    }

    @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
        clip.set(0,0,getWidth(),getHeight());
        boolean defaultLayout=usesDefaultLayout();
        int index=0;
        for (int row=0;row<4;row++) {
            for (int col=0;col<10;) {
                int step=row==2 && col>=8 ? 1 : 2;
                float y=row*.25f;
                Path path=paths[index];
                float left=col/10f,right=(col+step)/10f;
                for (int j=0;j<EDGE_SAMPLES;j++) {
                    float across=step*j/(10f*EDGE_SAMPLES),down=j/(4f*EDGE_SAMPLES);
                    sample(j,left+across,y);
                    sample(EDGE_SAMPLES+j,right,y+down);
                    sample(2*EDGE_SAMPLES+j,right-across,y+.25f);
                    sample(3*EDGE_SAMPLES+j,left,y+.25f-down);
                }
                traceOutline(path,dp/scale[index]);
                float x=(col+step*.5f)/10;
                int cx=px(x,y+.125f),cy=py(x,y+.125f);
                int tx=Math.max(0,Math.min(getWidth(),cx+Math.round(dx[index]*getWidth())));
                int ty=Math.max(0,Math.min(getHeight(),cy+Math.round(dy[index]*getHeight())));
                transform.setScale(scale[index],scale[index],cx,cy);
                transform.postTranslate(tx-cx,ty-cy);
                path.transform(transform);
                hits[index].setPath(path,clip);
                touchOutlines[index]=null;
                if (!defaultLayout && KeyBoundary.kanaKey(keyIds[index]) && !hits[index].isEmpty()) {
                    float keyWidth=scaledMidpointSpan(1,3,scale[index]);
                    float keyHeight=scaledMidpointSpan(0,2,scale[index]);
                    if (keyWidth>0 && keyHeight>0)
                        touchOutlines[index]=new KeyBoundary.Outline(keyIds[index],keyWidth,keyHeight,
                                path.approximate(.5f));
                }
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

    private float scaledMidpointSpan(int side,int opposite,float size) {
        int a=side*EDGE_SAMPLES+EDGE_SAMPLES/2,b=opposite*EDGE_SAMPLES+EDGE_SAMPLES/2;
        return size*(float)Math.hypot(outlineX[a]-outlineX[b],outlineY[a]-outlineY[b]);
    }

    private void sample(int index,float x,float y) {
        outlineX[index]=mesh.at(x,y,0)*getWidth();
        outlineY[index]=mesh.at(x,y,1)*getHeight();
    }

    /** 時計回りの輪郭で、鋭い凸角ほど辺に沿って長く丸める。 */
    static float cornerTrimDp(double previousX,double previousY,double nextX,double nextY) {
        double cross=previousX*nextY-previousY*nextX;
        double dot=previousX*nextX+previousY*nextY;
        if (cross==0) return 0;
        if (cross>0 || dot<=0) return CORNER_TRIM_DP;
        double angle=Math.toDegrees(Math.atan2(-cross,dot));
        double strength=Math.min(1,(90-angle)/50);
        return (float)(CORNER_TRIM_DP+(SHARP_CORNER_TRIM_DP-CORNER_TRIM_DP)*strength);
    }

    private void traceOutline(Path path,float pixelsPerDp) {
        for (int corner=0;corner<4;corner++) {
            int i=corner*EDGE_SAMPLES;
            int previous=(i+OUTLINE_POINTS-1)%OUTLINE_POINTS,next=i+1;
            float trim=pixelsPerDp*cornerTrimDp(outlineX[previous]-outlineX[i],outlineY[previous]-outlineY[i],
                    outlineX[next]-outlineX[i],outlineY[next]-outlineY[i]);
            beforeCorner[corner]=trim>0 ? trimAlong(i,-1,trim) : 0;
            afterCorner[corner]=trim>0 ? trimAlong(i,1,trim) : 0;
        }
        path.rewind();
        for (int corner=0;corner<4;corner++) {
            int i=corner*EDGE_SAMPLES;
            float entry=i-beforeCorner[corner],exit=i+afterCorner[corner];
            float x=outlineAt(outlineX,entry),y=outlineAt(outlineY,entry);
            if (corner==0) path.moveTo(x,y); else path.lineTo(x,y);
            if (exit>i) {
                float endX=outlineAt(outlineX,exit),endY=outlineAt(outlineY,exit);
                path.cubicTo((x+outlineX[i])*.5f,(y+outlineY[i])*.5f,
                        (endX+outlineX[i])*.5f,(endY+outlineY[i])*.5f,endX,endY);
            }
            float edgeEnd=i+EDGE_SAMPLES-beforeCorner[(corner+1)%4];
            for (int j=(int)exit+1;j<edgeEnd;j++) path.lineTo(outlineX[j],outlineY[j]);
        }
        path.close();
    }

    /** 曲がった辺に沿って進み、隣の角の丸みと重ならない位置で止める。 */
    private float trimAlong(int corner,int direction,float remaining) {
        int previous=corner;
        for (int step=1;step<=EDGE_SAMPLES/2;step++) {
            int next=(corner+direction*step+OUTLINE_POINTS)%OUTLINE_POINTS;
            float length=(float)Math.hypot(outlineX[next]-outlineX[previous],outlineY[next]-outlineY[previous]);
            if (length>0 && remaining<=length) return step-1+remaining/length;
            remaining-=length;
            previous=next;
        }
        return EDGE_SAMPLES/2;
    }

    private static float outlineAt(float[] points,float index) {
        int low=(int)Math.floor(index);
        int wrapped=(low+OUTLINE_POINTS)%OUTLINE_POINTS;
        return points[wrapped]+(index-low)*(points[(wrapped+1)%OUTLINE_POINTS]-points[wrapped]);
    }

    @Override protected void dispatchDraw(Canvas c) {
        for (int i=0;i<getChildCount();i++) {
            View key=getChildAt(i);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(theme.keyFill(keyKinds[i],key.isPressed(),i==selected,pictureOpacity));
            c.drawPath(paths[i],paint);
            c.save();
            c.clipPath(paths[i]);
            drawChild(c,key,getDrawingTime());
            c.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth((pictureOpacity>0 ? 1 : 3)*dp);
            paint.setColor(pictureOpacity>0 ? theme.keyBorderOnPicture : theme.keyBorder);
            c.drawPath(paths[i],paint);
        }
        if (eraseKey!=null) drawErase(c);
        if (shaping && !individual) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(theme.handleFill);
            for (int i=0;i<18;i+=2)
                c.drawCircle(mesh.p[i]*getWidth(),mesh.p[i+1]*getHeight(),HANDLE_RADIUS_DP*dp,paint);
        }
    }

    private int hit(float x,float y) {
        for (int i=getChildCount()-1;i>=0;i--)
            if (hits[i].contains((int)x,(int)y)) return i;
        return -1;
    }

    /** 変形後を含むキーの描画矩形 (Board 内座標)。 */
    void keyBounds(View key,RectF out) {
        int index=indexOfChild(key);
        if (index>=0 && paths[index]!=null && !paths[index].isEmpty()) {
            paths[index].computeBounds(out,true);
            if (!out.isEmpty()) return;
        }
        out.set(key.getLeft(),key.getTop(),key.getRight(),key.getBottom());
    }

    private boolean usesDefaultLayout() {
        if (heightPercent!=100 || !mesh.isDefault()) return false;
        for (int i=0;i<dx.length;i++) {
            if (dx[i]!=0 || dy[i]!=0 || scale[i]!=1) return false;
        }
        return true;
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
                double bestCorner=HANDLE_RADIUS_DP*dp;
                int corner=-1;
                drag=-1;
                for (int i=0;i<18;i+=2) {
                    double dist=Math.hypot(x-mesh.p[i]*getWidth(),y-mesh.p[i+1]*getHeight());
                    if (dist<best) { best=dist; drag=i/2; }
                    if (Mesh.isCorner(i/2) && dist<=bestCorner) { bestCorner=dist; corner=i/2; }
                }
                if (corner>=0) drag=corner;
                if (drag>=0) {
                    beginChange();
                    startX=x;
                    startY=y;
                }
            } else if ((action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_UP) &&
                    drag>=0 && beforeChange!=null) {
                mesh.move(drag,beforeChange.points[2*drag]+(x-startX)/getWidth(),
                        beforeChange.points[2*drag+1]+(y-startY)/getHeight());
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
            touchNeighbor=null;
            if (index>=0) {
                touchNeighbor=usesDefaultLayout()
                        ? KeyBoundary.neighbor(keyIds[index],x/getWidth(),y/getHeight())
                        : KeyBoundary.neighbor(touchOutlines[index],touchOutlines,x,y);
            }
        }
        if (target!=null) {
            target.dispatchTouchEvent(e);
            if (action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_UP) {
                target=null;
                touchNeighbor=null;
            }
            invalidate();
        }
        return true;
    }
}
