package jp.tenari.flick;

/**
 * 盤面の調整（変形・背景画像の変更）を使えるかどうかの判定。
 * 入力、変換、ユーザー辞書、学習、保存済みの盤面と画像の表示はこれに関係なく使える。
 */
final class Entitlement {
    static final String FULL_PRODUCT = "jp.tenari.flick.full";
    static final int TRIAL_DAYS = 7;
    static final long DAY_MS = 24L * 60 * 60 * 1000;
    static final long NONE = -1L;

    enum Kind { NOT_STARTED, TRIAL, EXPIRED, PURCHASED }

    static final class State {
        final Kind kind;
        final long trialEndMs;

        State(Kind kind, long trialEndMs) {
            this.kind = kind;
            this.trialEndMs = trialEndMs;
        }

        boolean canAdjust() {
            return kind == Kind.TRIAL || kind == Kind.PURCHASED;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof State)) return false;
            State that = (State) other;
            return kind == that.kind && trialEndMs == that.trialEndMs;
        }

        @Override public int hashCode() {
            return 31 * kind.hashCode() + Long.hashCode(trialEndMs);
        }

        @Override public String toString() {
            return kind + (kind == Kind.TRIAL ? "(" + trialEndMs + ")" : "");
        }
    }

    final long trialStartMs;
    final boolean purchased;

    Entitlement(long trialStartMs, boolean purchased) {
        this.trialStartMs = trialStartMs > 0 ? trialStartMs : NONE;
        this.purchased = purchased;
    }

    static Entitlement initial() {
        return new Entitlement(NONE, false);
    }

    Entitlement startTrial(long nowMs) {
        if (trialStartMs != NONE || nowMs <= 0) return this;
        return new Entitlement(nowMs, purchased);
    }

    Entitlement withPurchased(boolean owned) {
        return new Entitlement(trialStartMs, owned);
    }

    /** lastSeenMs は前に判定した時刻（未記録なら NONE）。時計を戻しても体験は延びない。 */
    State state(long nowMs, long lastSeenMs) {
        if (purchased) return new State(Kind.PURCHASED, NONE);
        if (trialStartMs == NONE) return new State(Kind.NOT_STARTED, NONE);
        long end = trialStartMs + TRIAL_DAYS * DAY_MS;
        return latest(nowMs, lastSeenMs) < end
                ? new State(Kind.TRIAL, end)
                : new State(Kind.EXPIRED, NONE);
    }

    /** 体験の残り日数（端数は切り上げ、体験中でなければ 0）。 */
    int daysLeft(long nowMs, long lastSeenMs) {
        State current = state(nowMs, lastSeenMs);
        if (current.kind != Kind.TRIAL) return 0;
        long remaining = current.trialEndMs - latest(nowMs, lastSeenMs);
        if (remaining <= 0) return 0;
        long days = (remaining + DAY_MS - 1) / DAY_MS;
        return (int) Math.min(TRIAL_DAYS, days);
    }

    static long latest(long nowMs, long lastSeenMs) {
        return lastSeenMs <= 0 ? nowMs : Math.max(nowMs, lastSeenMs);
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof Entitlement)) return false;
        Entitlement that = (Entitlement) other;
        return trialStartMs == that.trialStartMs && purchased == that.purchased;
    }

    @Override public int hashCode() {
        return 31 * Long.hashCode(trialStartMs) + Boolean.hashCode(purchased);
    }
}
