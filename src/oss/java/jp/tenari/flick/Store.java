package jp.tenari.flick;

import android.app.Activity;
import android.content.Context;
import android.view.View;

/** OSS ビルド向け: 課金とロックを持たず、全機能をそのまま開放する。 */
final class Store {
    static final boolean ENABLED = false;

    static boolean canAdjust(Context context) {
        return true;
    }

    /** 体験の案内がないので、見せる動画もない。 */
    static View demo(Context context) {
        return null;
    }

    Store(Activity activity, Runnable onChanged) {}

    void start() {}

    void stop() {}

    Entitlement.State state() {
        return new Entitlement.State(Entitlement.Kind.PURCHASED, Entitlement.NONE);
    }

    int daysLeft() {
        return 0;
    }

    String priceText() {
        return "";
    }

    String statusMessage() {
        return "";
    }

    boolean busy() {
        return false;
    }

    void startTrial() {}

    void buy() {}

    void restore() {}
}
