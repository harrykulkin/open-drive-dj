package dev.opendrivedj.assist;

import org.junit.Test;

import static dev.opendrivedj.TestAssert.assertFalse;
import static dev.opendrivedj.TestAssert.assertTrue;

/**
 * Assist-flavor-only unit tests for {@link BrowserUnmutePolicy}.
 * Kept under src/testAssist so core flavor tests have zero dependency on assist sources.
 */
public final class BrowserUnmutePolicyTest {
    @Test
    public void testRunAll() {
        runAll();
    }

    public static void runAll() {
        assertTrue(BrowserUnmutePolicy.matchesUnmuteLabel("탭하여 음소거 해제", ""), "ko unmute pill");
        assertTrue(BrowserUnmutePolicy.matchesUnmuteLabel("", "Tap to unmute"), "en unmute pill");
        assertFalse(BrowserUnmutePolicy.matchesUnmuteLabel("음소거", ""), "must never match mute");
        assertFalse(BrowserUnmutePolicy.matchesUnmuteLabel("Mute", "Mute"), "must never match en mute");
        assertTrue(BrowserUnmutePolicy.isValidUnmuteBounds(24, 180, 380, 270, 1080, 2340), "valid top-left pill");
        assertFalse(BrowserUnmutePolicy.isValidUnmuteBounds(0, 0, 1080, 2340, 1080, 2340), "reject full-screen wrapper");
    }

    public static void main(String[] args) {
        runAll();
        System.out.println("[PASS] BrowserUnmutePolicyTest");
    }
}
