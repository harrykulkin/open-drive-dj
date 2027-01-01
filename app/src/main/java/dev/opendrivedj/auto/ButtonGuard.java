package dev.opendrivedj.auto;

/**
 * Rate-limits reclaiming steering-wheel media buttons from other audio apps.
 * Never reclaims during an active voice conversation, at most once per {@link #MIN_GAP_MS},
 * and at most {@link #BURST} times per {@link #BURST_WINDOW_MS}.
 * Pure JVM (zero Android imports).
 */
public final class ButtonGuard {
    public static final long MIN_GAP_MS = 4000L;
    public static final int BURST = 6;
    public static final long BURST_WINDOW_MS = 120_000L;

    private final long[] recent = new long[BURST];
    private int next;
    private int count;

    public boolean mayClaim(long nowMs, boolean conversationActive) {
        if (conversationActive) {
            return false;
        }
        if (count > 0) {
            long last = recent[(next + BURST - 1) % BURST];
            if (nowMs - last < MIN_GAP_MS) {
                return false;
            }
        }
        if (count == BURST) {
            long oldest = recent[next];
            if (nowMs - oldest < BURST_WINDOW_MS) {
                return false;
            }
        }
        return true;
    }

    public void claimed(long nowMs) {
        recent[next] = nowMs;
        next = (next + 1) % BURST;
        if (count < BURST) {
            count++;
        }
    }
}
