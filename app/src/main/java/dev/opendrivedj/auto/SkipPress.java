package dev.opendrivedj.auto;

/**
 * Steering-wheel next / previous key discriminator: short press = skip, long press = start/end voice.
 * Uses the phone's own uptime clock rather than potentially frozen car key downTime values.
 * Pure JVM (zero Android imports).
 */
public final class SkipPress {
    public static final int DOWN = 0;
    public static final int UP = 1;
    public static final long LONG_MS = 600L;
    public static final long SHORT_WAIT_MS = 1200L;
    public static final long STALE_MS = 5000L;

    public interface Out {
        void shortPress(boolean next);
        void longPress(boolean next);
        void later(Runnable r, long ms);
        void cancel(Runnable r);
    }

    private final Out out;
    private boolean pressing;
    private boolean pressNext;
    private long pressStart;
    private long lastKeyAt;
    private boolean longSent;
    private boolean decided;
    private Runnable pendingShort;

    public SkipPress(Out out) {
        this.out = out;
    }

    public void onKey(boolean next, int action, int repeat, boolean longFlag, long nowMs) {
        if (pressing && (next != pressNext || nowMs - lastKeyAt > STALE_MS)) {
            endPress();
        }
        lastKeyAt = nowMs;
        if (action == DOWN) {
            if (pressing && decided && repeat == 0 && !longFlag) {
                endPress();
            }
            if (!pressing) {
                startPress(next, nowMs);
                if (repeat == 0 && !longFlag) {
                    final Runnable r = new Runnable() {
                        @Override
                        public void run() {
                            if (pendingShort == this && !decided) {
                                pendingShort = null;
                                decided = true;
                                out.shortPress(pressNext);
                            }
                        }
                    };
                    pendingShort = r;
                    out.later(r, SHORT_WAIT_MS);
                    return;
                }
            }
            if (!longSent && (repeat > 0 || longFlag || (!decided && nowMs - pressStart >= LONG_MS))) {
                doLong();
            }
        } else if (action == UP) {
            if (!pressing) {
                out.shortPress(next);
                return;
            }
            if (!decided) {
                if (nowMs - pressStart >= LONG_MS) {
                    doLong();
                } else {
                    cancelShort();
                    decided = true;
                    out.shortPress(pressNext);
                }
            }
            endPress();
        }
    }

    private void startPress(boolean next, long nowMs) {
        pressing = true;
        pressNext = next;
        pressStart = nowMs;
        decided = false;
        longSent = false;
        cancelShort();
    }

    private void doLong() {
        cancelShort();
        decided = true;
        longSent = true;
        out.longPress(pressNext);
    }

    private void endPress() {
        pressing = false;
        cancelShort();
    }

    private void cancelShort() {
        if (pendingShort != null) {
            out.cancel(pendingShort);
            pendingShort = null;
        }
    }
}
