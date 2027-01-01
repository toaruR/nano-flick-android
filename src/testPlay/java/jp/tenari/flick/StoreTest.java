package jp.tenari.flick;

import com.android.billingclient.api.BillingClient.BillingResponseCode;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class StoreTest {
    @Test public void retriesTransientAcknowledgmentFailuresWithBackoff() {
        for (int code : new int[] {BillingResponseCode.SERVICE_DISCONNECTED,
                BillingResponseCode.SERVICE_UNAVAILABLE, BillingResponseCode.NETWORK_ERROR,
                BillingResponseCode.ERROR}) {
            assertEquals(2000L, Store.acknowledgmentRetryDelayMs(code, 0));
            assertEquals(4000L, Store.acknowledgmentRetryDelayMs(code, 1));
            assertEquals(8000L, Store.acknowledgmentRetryDelayMs(code, 2));
            assertEquals(16000L, Store.acknowledgmentRetryDelayMs(code, 3));
            assertEquals(0L, Store.acknowledgmentRetryDelayMs(code, 4));
        }
    }

    @Test public void doesNotRetryAfterSuccessOrPermanentFailure() {
        assertEquals(0L, Store.acknowledgmentRetryDelayMs(BillingResponseCode.OK, 0));
        assertEquals(0L, Store.acknowledgmentRetryDelayMs(BillingResponseCode.DEVELOPER_ERROR, 0));
        assertEquals(0L, Store.acknowledgmentRetryDelayMs(BillingResponseCode.ITEM_NOT_OWNED, 0));
    }
}
