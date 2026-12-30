package jp.tenari.flick;

// Normalized 3 x 3 control grid. The four patches share their boundary lines.
final class Mesh {
    private static final float MIN_CONTROL_SPAN=.18f;
    private static final float MIN_CONTROL_CROSS=.045f;
    final float[] p=new float[18];

    Mesh() { reset(); }

    void reset() {
        for (int i=0;i<9;i++) {
            p[2*i]=(i%3)*.5f;
            p[2*i+1]=(i/3)*.5f;
        }
    }

    boolean isDefault() {
        for (int i=0;i<9;i++) {
            if (p[2*i]!=(i%3)*.5f || p[2*i+1]!=(i/3)*.5f) return false;
        }
        return true;
    }

    float at(float x,float y,int axis) {
        return curve(curve(p[axis],p[axis+2],p[axis+4],x),
                curve(p[axis+6],p[axis+8],p[axis+10],x),
                curve(p[axis+12],p[axis+14],p[axis+16],x),y);
    }

    // Two quadratic segments with the same tangent at the middle handle.
    private static float curve(float a,float b,float c,float t) {
        float l=b-a,r=c-b;
        float tangent=l*r<=0 ? 0 : 2*l*r/(l+r);
        float u=2*t-1;
        return b+u*tangent+u*u*(u<0 ? tangent-l : r-tangent);
    }

    boolean valid() {
        for (float v:p) if (!(v>=0 && v<=1)) return false;
        for (int i=0;i<6;i++) {
            if (i%3==2) continue;
            int a=i*2,b=a+2,c=a+8,d=a+6;
            if (p[b]-p[a]<MIN_CONTROL_SPAN || p[c]-p[d]<MIN_CONTROL_SPAN ||
                p[d+1]-p[a+1]<MIN_CONTROL_SPAN || p[c+1]-p[b+1]<MIN_CONTROL_SPAN ||
                cross(a,b,c)<MIN_CONTROL_CROSS || cross(b,c,d)<MIN_CONTROL_CROSS ||
                cross(c,d,a)<MIN_CONTROL_CROSS || cross(d,a,b)<MIN_CONTROL_CROSS) return false;
        }
        // Check that the interpolated surface stays unfolded and retains local width, height, and area.
        for (int j=0;j<=16;j++) for (int i=0;i<=20;i++) {
            float x=i/20f,y=j/16f;
            float dx=i==20 ? -.001f : .001f, dy=j==16 ? -.001f : .001f;
            float a=at(x,y,0),b=at(x,y,1);
            float xx=(at(x+dx,y,0)-a)/dx,xy=(at(x,y+dy,0)-a)/dy;
            float yx=(at(x+dx,y,1)-b)/dx,yy=(at(x,y+dy,1)-b)/dy;
            if (xx<.14f || yy<.14f || xx*yy-xy*yx<.09f) return false;
        }
        return true;
    }

    private float cross(int a,int b,int c) {
        return (p[b]-p[a])*(p[c+1]-p[a+1])-(p[b+1]-p[a+1])*(p[c]-p[a]);
    }

    static boolean isCorner(int index) {
        return index==0 || index==2 || index==6 || index==8;
    }

    void move(int index,float x,float y) {
        int i=index*2;
        float oldX=p[i],oldY=p[i+1];
        x=Math.max(0,Math.min(1,x));
        y=Math.max(0,Math.min(1,y));
        if (!Float.isFinite(x) || !Float.isFinite(y) || (x==oldX && y==oldY)) return;
        if (isCorner(index)) {
            moveCorner(index,x,y);
        } else {
            p[i]=x;
            p[i+1]=y;
            if (!valid()) { p[i]=oldX; p[i+1]=oldY; }
        }
    }

    private void moveCorner(int index,float x,float y) {
        float[] original=p.clone();
        int corner=2*index;
        int horizontal=index<3 ? 2 : 14;
        int vertical=index%3==0 ? 6 : 10;
        float dx=x-original[corner],dy=y-original[corner+1];
        applyCorner(original,corner,horizontal,vertical,dx,dy);
        if (valid()) return;

        float low=0,high=1;
        for (int step=0;step<12;step++) {
            float mid=(low+high)*.5f;
            applyCorner(original,corner,horizontal,vertical,dx*mid,dy*mid);
            if (valid()) low=mid;
            else high=mid;
        }
        applyCorner(original,corner,horizontal,vertical,dx*low,dy*low);
    }

    private void applyCorner(float[] original,int corner,int horizontal,int vertical,float dx,float dy) {
        p[corner]=original[corner]+dx;
        p[corner+1]=original[corner+1]+dy;
        // Preserve each edge handle's offset from the midpoint of its two corners.
        p[horizontal]=original[horizontal]+dx*.5f;
        p[horizontal+1]=original[horizontal+1]+dy*.5f;
        p[vertical]=original[vertical]+dx*.5f;
        p[vertical+1]=original[vertical+1]+dy*.5f;
    }

    /** 縁まで移動し、すでに縁に付いている向きでは、反対側を寄せる。 */
    float[] moveAll(float[] original,float x,float y,float left,float top,float right,float bottom) {
        float roomX=Math.max(0,x>0 ? 1-right : left), roomY=Math.max(0,y>0 ? 1-bottom : top);
        float moveX=Math.copySign(Math.min(roomX,Math.abs(x)),x);
        float moveY=Math.copySign(Math.min(roomY,Math.abs(y)),y);
        float squeezeX=roomX<.02f ? Math.min(.75f,Math.abs(x)) : 0;
        float squeezeY=roomY<.02f ? Math.min(.75f,Math.abs(y)) : 0;
        float anchorX=x>0 ? 1 : 0, anchorY=y>0 ? 1 : 0;
        float amount=1;
        applyMove(original,moveX,moveY,anchorX,anchorY,squeezeX,squeezeY);
        if (!valid()) {
            float low=0,high=1;
            for (int i=0;i<12;i++) {
                float mid=(low+high)*.5f;
                applyMove(original,moveX,moveY,anchorX,anchorY,squeezeX*mid,squeezeY*mid);
                if (valid()) low=mid;
                else high=mid;
            }
            amount=low;
            applyMove(original,moveX,moveY,anchorX,anchorY,squeezeX*amount,squeezeY*amount);
        }
        if (!valid()) {
            System.arraycopy(original,0,p,0,p.length);
            return new float[]{1,1};
        }
        return new float[]{1-squeezeX*amount,1-squeezeY*amount};
    }

    private void applyMove(float[] original,float moveX,float moveY,float anchorX,float anchorY,
            float squeezeX,float squeezeY) {
        for (int i=0;i<p.length;i+=2) {
            p[i]=(original[i]+moveX)*(1-squeezeX)+anchorX*squeezeX;
            p[i+1]=(original[i+1]+moveY)*(1-squeezeY)+anchorY*squeezeY;
        }
    }
}
