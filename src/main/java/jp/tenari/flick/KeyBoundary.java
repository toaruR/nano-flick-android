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

    private static boolean kanaKey(int key) {
        return key>=0 && key<11 && !Engine.KEYS[0][key].isEmpty();
    }
}
