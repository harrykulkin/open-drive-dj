package dev.opendrivedj;

import dev.opendrivedj.auto.ButtonGuard;
import org.junit.Test;

import static dev.opendrivedj.TestAssert.assertFalse;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class ButtonGuardTest {
    @Test
    public void testRunAll() {
        runAll();
    }

    public static void runAll() {
        assertTrue(new ButtonGuard().mayClaim(1_000L, false), "first claim allowed");
        assertFalse(new ButtonGuard().mayClaim(1_000L, true), "blocked during conversation");

        ButtonGuard g = new ButtonGuard();
        g.claimed(10_000L);
        assertFalse(g.mayClaim(10_000L + ButtonGuard.MIN_GAP_MS - 1, false), "blocked within min gap");
        assertTrue(g.mayClaim(10_000L + ButtonGuard.MIN_GAP_MS, false), "allowed after min gap");

        ButtonGuard burst = new ButtonGuard();
        long t = 0L;
        for (int i = 0; i < ButtonGuard.BURST; i++) {
            assertTrue(burst.mayClaim(t, false), "burst claim " + i);
            burst.claimed(t);
            t += ButtonGuard.MIN_GAP_MS;
        }
        assertFalse(burst.mayClaim(t, false), "tug-of-war capped at burst");
        assertTrue(burst.mayClaim(ButtonGuard.BURST_WINDOW_MS, false), "allowed after window passes");
    }
}
