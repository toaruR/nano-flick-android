package jp.tenari.flick;

/** 隣り合うかなキーの境界付近だけ、打鍵の別候補を残す。 */
final class KeyBoundary {
    static final float MARGIN=.12f;
    private static final float MAX_WEIGHT=.35f;

    final int key;
    final float weight;

    private KeyBoundary(int key,float weight) {
        this.key=key;
        this.weight=weight;
    }

    static KeyBoundary neighbor(int key,float x,float y) {
        if (!kanaKey(key)) return null;
        // 盤面の5列のうち、かなキーは中央の3列に並ぶ。
        int col=key%3,row=key/3;
        float across=x*5-(col+1),down=y*4-row;
        KeyBoundary best=null;
        if (col>0) best=closer(best,key-1,across);
        if (col<2) best=closer(best,key+1,1-across);
        best=closer(best,key-3,down);
        return closer(best,key+3,1-down);
    }

    private static KeyBoundary closer(KeyBoundary best,int key,float distance) {
        if (!kanaKey(key) || distance>=MARGIN) return best;
        float weight=MAX_WEIGHT*(1-Math.max(0,distance)/MARGIN);
        return best==null || weight>best.weight ? new KeyBoundary(key,weight) : best;
    }

    static boolean kanaKey(int key) {
        return key>=0 && key<11 && !Engine.KEYS[0][key].isEmpty();
    }

    /** 描画済みの輪郭を、変形後のキー幅と高さを単位にして持つ。 */
    static final class Outline {
        final int key;
        private final float width,height;
        private final float[] points;

        Outline(int key,float width,float height,float[] approximation) {
            this.key=key;
            this.width=width;
            this.height=height;
            points=new float[approximation.length/3*2];
            for (int at=0;at<points.length;at+=2) {
                int source=at/2*3;
                points[at]=approximation[source+1]/width;
                points[at+1]=approximation[source+2]/height;
            }
        }

        float distance(float x,float y) {
            x/=width;
            y/=height;
            float best=Float.POSITIVE_INFINITY;
            int last=points.length-2;
            for (int at=0;at<points.length;at+=2) {
                float ax=points[last], ay=points[last+1];
                float dx=points[at]-ax, dy=points[at+1]-ay;
                float length=dx*dx+dy*dy;
                if (length>0) {
                    float t=Math.max(0,Math.min(1,((x-ax)*dx+(y-ay)*dy)/length));
                    float ex=x-(ax+t*dx), ey=y-(ay+t*dy);
                    best=Math.min(best,ex*ex+ey*ey);
                }
                last=at;
            }
            return (float)Math.sqrt(best);
        }
    }

    static KeyBoundary neighbor(Outline pressed,Outline[] outlines,float x,float y) {
        if (pressed==null) return null;
        float distance=pressed.distance(x,y);
        if (distance>=MARGIN) return null;
        KeyBoundary best=null;
        for (Outline neighbor:outlines) {
            if (neighbor==null || neighbor==pressed) continue;
            // 隙間や重なりがあっても、双方の輪郭に近い位置だけを曖昧とする。
            float relativeDistance=Math.max(distance,neighbor.distance(x,y));
            best=closer(best,neighbor.key,relativeDistance);
        }
        return best;
    }
}
