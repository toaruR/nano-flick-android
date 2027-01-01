package jp.tenari.flick;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Google Play ビルド向け: 7 日間ローカル体験と Google Play Billing 買い切り購入を扱う。 */
final class Store {
    static final boolean ENABLED = true;
    private static final String PREFS = "entitlement";
    private static final String KEY_TRIAL_START = "trial_start";
    private static final String KEY_PURCHASED = "purchased";
    private static final String KEY_LAST_SEEN = "last_seen";
    private static final int MAX_ACKNOWLEDGMENT_RETRIES = 4;

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Runnable onChanged;
    private final BillingClient client;
    private final Handler acknowledgmentHandler = new Handler(Looper.getMainLooper());
    private final Set<String> acknowledging = new HashSet<>();
    private BillingFlowParams.ProductDetailsParams purchaseDetails;
    private String priceText = "";
    private String statusMessage = "";
    private boolean connecting;
    private boolean busy;
    private boolean buyAfterFetch;
    private boolean stopped;

    static boolean canAdjust(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, 0);
        long now = System.currentTimeMillis();
        long latest = observe(prefs, now);
        return read(prefs).state(now, latest).canAdjust();
    }

    /** 体験の案内に出す、盤面を変形する動画。 */
    static View demo(Context context) {
        return new BoardDemo(context);
    }

    private static Entitlement read(SharedPreferences prefs) {
        long trialStart = prefs.getLong(KEY_TRIAL_START, Entitlement.NONE);
        boolean purchased = prefs.getBoolean(KEY_PURCHASED, false);
        return new Entitlement(trialStart, purchased);
    }

    private static long observe(SharedPreferences prefs, long nowMs) {
        long lastSeen = prefs.getLong(KEY_LAST_SEEN, Entitlement.NONE);
        long latest = Entitlement.latest(nowMs, lastSeen);
        if (latest != lastSeen) prefs.edit().putLong(KEY_LAST_SEEN, latest).apply();
        return latest;
    }

    Store(Activity activity, Runnable onChanged) {
        this.activity = activity;
        this.prefs = activity.getSharedPreferences(PREFS, 0);
        this.onChanged = onChanged;
        this.client = BillingClient.newBuilder(activity.getApplicationContext())
                .setListener(this::onPurchasesUpdated)
                .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                .enableAutoServiceReconnection()
                .build();
    }

    void start() {
        stopped = false;
        if (client.isReady()) {
            queryProduct();
            queryPurchases(false);
            return;
        }
        connect(false);
    }

    void stop() {
        stopped = true;
        buyAfterFetch = false;
        acknowledgmentHandler.removeCallbacksAndMessages(null);
        acknowledging.clear();
        client.endConnection();
    }

    Entitlement.State state() {
        long now = System.currentTimeMillis();
        long latest = observe(prefs, now);
        return read(prefs).state(now, latest);
    }

    int daysLeft() {
        long now = System.currentTimeMillis();
        long latest = observe(prefs, now);
        return read(prefs).daysLeft(now, latest);
    }

    String priceText() {
        return priceText;
    }

    String statusMessage() {
        return statusMessage;
    }

    boolean busy() {
        return busy;
    }

    void startTrial() {
        long now = System.currentTimeMillis();
        long latest = observe(prefs, now);
        Entitlement next = read(prefs).startTrial(latest);
        prefs.edit().putLong(KEY_TRIAL_START, next.trialStartMs).apply();
        statusMessage = "7日間の無料体験を始めました";
        notifyChanged();
    }

    void buy() {
        statusMessage = "";
        if (purchaseDetails != null && client.isReady()) {
            launchBilling();
            return;
        }
        buyAfterFetch = true;
        busy = true;
        notifyChanged();
        if (client.isReady()) queryProduct();
        else connect(false);
    }

    void restore() {
        statusMessage = "";
        busy = true;
        notifyChanged();
        if (client.isReady()) queryPurchases(true);
        else connect(true);
    }

    private void connect(boolean userRestore) {
        if (connecting) return;
        connecting = true;
        client.startConnection(new BillingClientStateListener() {
            @Override public void onBillingSetupFinished(BillingResult result) {
                connecting = false;
                if (stopped) return;
                if (result.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                    queryProduct();
                    queryPurchases(userRestore);
                } else {
                    boolean showError = userRestore || buyAfterFetch;
                    buyAfterFetch = false;
                    busy = false;
                    if (showError) statusMessage = "Google Play に接続できませんでした";
                    notifyChanged();
                }
            }

            @Override public void onBillingServiceDisconnected() {
                connecting = false;
            }
        });
    }

    private void queryProduct() {
        QueryProductDetailsParams params = QueryProductDetailsParams.newBuilder()
                .setProductList(Collections.singletonList(
                        QueryProductDetailsParams.Product.newBuilder()
                                .setProductId(Entitlement.FULL_PRODUCT)
                                .setProductType(BillingClient.ProductType.INAPP)
                                .build()))
                .build();
        client.queryProductDetailsAsync(params, (result, detailsResult) -> activity.runOnUiThread(() -> {
            if (stopped) return;
            purchaseDetails = null;
            priceText = "";
            if (result.getResponseCode() == BillingClient.BillingResponseCode.OK && detailsResult != null) {
                for (ProductDetails item : detailsResult.getProductDetailsList()) {
                    if (!Entitlement.FULL_PRODUCT.equals(item.getProductId())) continue;
                    selectPurchaseOffer(item);
                    break;
                }
            }
            if (buyAfterFetch) {
                buyAfterFetch = false;
                busy = false;
                if (purchaseDetails != null) {
                    launchBilling();
                } else {
                    statusMessage = "Google Play で商品情報を取得できませんでした";
                }
            }
            notifyChanged();
        }));
    }

    private void selectPurchaseOffer(ProductDetails item) {
        List<ProductDetails.OneTimePurchaseOfferDetails> offers = item.getOneTimePurchaseOfferDetailsList();
        if (offers == null) return;
        for (ProductDetails.OneTimePurchaseOfferDetails offer : offers) {
            String token = offer.getOfferToken();
            String price = offer.getFormattedPrice();
            if (offer.getRentalDetails() != null || token == null || token.isEmpty()
                    || price == null || price.isEmpty()) continue;
            purchaseDetails = BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(item)
                    .setOfferToken(token)
                    .build();
            priceText = price;
            return;
        }
    }

    private void queryPurchases(boolean userTriggered) {
        QueryPurchasesParams params = QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.INAPP)
                .build();
        client.queryPurchasesAsync(params, (result, purchases) -> {
            if (stopped) return;
            busy = false;
            if (result.getResponseCode() != BillingClient.BillingResponseCode.OK) {
                // オフラインや通信失敗時は前回のキャッシュを維持し、購入済みユーザーを止めない。
                if (userTriggered) statusMessage = "Google Play に接続できませんでした";
                notifyChanged();
                return;
            }
            boolean owned = false;
            boolean pending = false;
            if (purchases != null) {
                for (Purchase purchase : purchases) {
                    if (!purchase.getProducts().contains(Entitlement.FULL_PRODUCT)) continue;
                    if (purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
                        owned = true;
                        acknowledgeIfNeeded(purchase);
                    } else if (purchase.getPurchaseState() == Purchase.PurchaseState.PENDING) {
                        pending = true;
                    }
                }
            }
            if (owned) {
                savePurchased(true);
                if (userTriggered) statusMessage = "購入を復元しました";
            } else if (pending) {
                statusMessage = "お支払いの確認待ちです。完了すると反映されます";
            } else {
                savePurchased(false);
                if (userTriggered) statusMessage = "購入履歴が見つかりませんでした";
            }
            notifyChanged();
        });
    }

    private void launchBilling() {
        if (stopped || purchaseDetails == null) return;
        BillingFlowParams params = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(Collections.singletonList(purchaseDetails))
                .build();
        BillingResult result = client.launchBillingFlow(activity, params);
        int code = result.getResponseCode();
        if (code == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
            queryPurchases(true);
        } else if (code != BillingClient.BillingResponseCode.OK) {
            statusMessage = "購入画面を開けませんでした（コード: " + code + "）";
            notifyChanged();
        }
    }

    private void onPurchasesUpdated(BillingResult result, List<Purchase> purchases) {
        if (stopped) return;
        busy = false;
        int code = result.getResponseCode();
        if (code == BillingClient.BillingResponseCode.OK && purchases != null) {
            for (Purchase purchase : purchases) {
                if (!purchase.getProducts().contains(Entitlement.FULL_PRODUCT)) continue;
                if (purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
                    acknowledgeIfNeeded(purchase);
                    savePurchased(true);
                    statusMessage = "購入しました";
                } else if (purchase.getPurchaseState() == Purchase.PurchaseState.PENDING) {
                    statusMessage = "お支払いの確認待ちです。完了すると反映されます";
                }
            }
        } else if (code == BillingClient.BillingResponseCode.USER_CANCELED) {
            statusMessage = "";
        } else if (code == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
            queryPurchases(true);
            return;
        } else {
            statusMessage = "購入を完了できませんでした（コード: " + code + "）";
        }
        notifyChanged();
    }

    private void acknowledgeIfNeeded(Purchase purchase) {
        if (purchase.isAcknowledged()) return;
        String token = purchase.getPurchaseToken();
        activity.runOnUiThread(() -> {
            if (!stopped && acknowledging.add(token)) acknowledge(token, 0);
        });
    }

    private void acknowledge(String token, int retryCount) {
        AcknowledgePurchaseParams params = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(token)
                .build();
        client.acknowledgePurchase(params, result -> activity.runOnUiThread(() -> {
            if (stopped) return;
            int code = result.getResponseCode();
            long delayMs = acknowledgmentRetryDelayMs(code, retryCount);
            if (delayMs > 0) {
                acknowledgmentHandler.postDelayed(() -> acknowledge(token, retryCount + 1), delayMs);
                return;
            }
            acknowledging.remove(token);
            if (code != BillingClient.BillingResponseCode.OK) {
                Log.w("Store", "Google Play acknowledgment failed: " + code);
                statusMessage = "購入の確認を Google Play に送れませんでした。アプリを開き直すと再確認します。";
                notifyChanged();
            }
        }));
    }

    static long acknowledgmentRetryDelayMs(int code, int retryCount) {
        if (retryCount >= MAX_ACKNOWLEDGMENT_RETRIES) return 0;
        switch (code) {
            case BillingClient.BillingResponseCode.SERVICE_DISCONNECTED:
            case BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE:
            case BillingClient.BillingResponseCode.NETWORK_ERROR:
            case BillingClient.BillingResponseCode.ERROR:
                return 2000L << retryCount;
            default:
                return 0;
        }
    }

    private void savePurchased(boolean owned) {
        prefs.edit().putBoolean(KEY_PURCHASED, owned).apply();
    }

    private void notifyChanged() {
        activity.runOnUiThread(() -> {
            if (!stopped && !activity.isDestroyed()) onChanged.run();
        });
    }
}
