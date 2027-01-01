package jp.tenari.flick;

import org.junit.Test;
import static org.junit.Assert.*;

public class EntitlementTest {
    private static final long START = 1_800_000_000_000L;

    private static long after(long days, long millis) {
        return START + days * Entitlement.DAY_MS + millis;
    }

    @Test public void notStartedCannotAdjust() {
        Entitlement e = Entitlement.initial();
        Entitlement.State s = e.state(START, Entitlement.NONE);
        assertEquals(Entitlement.Kind.NOT_STARTED, s.kind);
        assertFalse(s.canAdjust());
        assertEquals(0, e.daysLeft(START, Entitlement.NONE));
    }

    @Test public void trialEndsAfterSevenDays() {
        Entitlement trial = Entitlement.initial().startTrial(START);
        long end = after(7, 0);
        Entitlement.State atStart = trial.state(START, Entitlement.NONE);
        assertEquals(new Entitlement.State(Entitlement.Kind.TRIAL, end), atStart);
        assertTrue(atStart.canAdjust());
        assertTrue(trial.state(after(7, -1), Entitlement.NONE).canAdjust());
        Entitlement.State atEnd = trial.state(end, Entitlement.NONE);
        assertEquals(Entitlement.Kind.EXPIRED, atEnd.kind);
        assertFalse(atEnd.canAdjust());
    }

    @Test public void daysLeftRoundsUpAndCapsAtSeven() {
        Entitlement trial = Entitlement.initial().startTrial(START);
        assertEquals(7, trial.daysLeft(START, Entitlement.NONE));
        assertEquals(6, trial.daysLeft(after(1, 0), Entitlement.NONE));
        assertEquals(1, trial.daysLeft(after(7, -1), Entitlement.NONE));
        assertEquals(0, trial.daysLeft(after(7, 0), Entitlement.NONE));
        assertEquals(7, trial.daysLeft(after(-1, 0), Entitlement.NONE));
    }

    @Test public void clockRollbackDoesNotExtendTrial() {
        Entitlement trial = Entitlement.initial().startTrial(START);
        assertEquals(Entitlement.Kind.EXPIRED, trial.state(after(1, 0), after(8, 0)).kind);
        assertEquals(2, trial.daysLeft(after(1, 0), after(5, 0)));
        assertEquals(after(5, 0), Entitlement.latest(after(1, 0), after(5, 0)));
        assertEquals(after(6, 0), Entitlement.latest(after(6, 0), after(5, 0)));
    }

    @Test public void startTrialDoesNotResetExistingStart() {
        Entitlement first = Entitlement.initial().startTrial(START);
        Entitlement second = first.startTrial(after(3, 0));
        assertEquals(START, second.trialStartMs);
    }

    @Test public void purchaseOverridesExpiryAndRefundFallsBackToTrial() {
        Entitlement owned = new Entitlement(Entitlement.NONE, true);
        assertEquals(Entitlement.Kind.PURCHASED, owned.state(START, Entitlement.NONE).kind);
        assertTrue(owned.state(START, Entitlement.NONE).canAdjust());

        Entitlement withTrial = new Entitlement(START, true);
        assertEquals(Entitlement.Kind.PURCHASED, withTrial.state(after(100, 0), after(200, 0)).kind);

        Entitlement refunded = withTrial.withPurchased(false);
        assertEquals(Entitlement.Kind.EXPIRED, refunded.state(after(100, 0), Entitlement.NONE).kind);
        assertFalse(refunded.state(after(100, 0), Entitlement.NONE).canAdjust());
    }

    @Test public void invalidTrialStartTreatedAsNotStarted() {
        Entitlement zero = new Entitlement(0, false);
        assertEquals(Entitlement.NONE, zero.trialStartMs);
        assertEquals(Entitlement.Kind.NOT_STARTED, zero.state(START, Entitlement.NONE).kind);
    }
}
