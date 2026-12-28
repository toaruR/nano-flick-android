package jp.tenari.flick;

// Normalized 3 x 3 control grid. The four patches share their boundary lines.
final class Mesh {
    final float[] p=new float[18];

    Mesh() { reset(); }

    void reset() {
        for (int i=0;i<9;i++) {
            p[2*i]=(i%3)*.5f;
            p[2*i+1]=(i/3)*.5f;
        }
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
            if (p[b]-p[a]<.21f || p[c]-p[d]<.21f ||
                p[d+1]-p[a+1]<.21f || p[c+1]-p[b+1]<.21f ||
                cross(a,b,c)<.07f || cross(b,c,d)<.07f ||
                cross(c,d,a)<.07f || cross(d,a,b)<.07f) return false;
        }
        // Reject local folds introduced by the curved interpolation.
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

    void move(int index,float x,float y) {
        int i=index*2;
        float oldX=p[i],oldY=p[i+1];
        p[i]=Math.max(0,Math.min(1,x));
        p[i+1]=Math.max(0,Math.min(1,y));
        if (!valid()) { p[i]=oldX; p[i+1]=oldY; }
    }
}
