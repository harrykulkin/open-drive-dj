package dev.opendrivedj;

import dev.opendrivedj.playback.PlaybackSkipPolicy;
import org.junit.Test;

import static dev.opendrivedj.TestAssert.assertEquals;

public final class PlaybackSkipPolicyTest {
    public static void runAll() {
        forwardUsesNativeNextWhenSupported();
        forwardFallsBackToQueueOrNoneWithoutRelaunch();
        backwardUsesNativePrevWhenSupported();
        backwardBraveUnderThreeSecondsUsesQueuePrev();
        backwardBraveOverThreeSecondsSeeksZero();
        backwardWhenPausedUsesQueuePrevOrNone();
    }

    @Test
    public void testForwardUsesNativeNextWhenSupported() {
        forwardUsesNativeNextWhenSupported();
    }

    @Test
    public void testForwardFallsBackToQueueOrNoneWithoutRelaunch() {
        forwardFallsBackToQueueOrNoneWithoutRelaunch();
    }

    @Test
    public void testBackwardUsesNativePrevWhenSupported() {
        backwardUsesNativePrevWhenSupported();
    }

    @Test
    public void testBackwardBraveUnderThreeSecondsUsesQueuePrev() {
        backwardBraveUnderThreeSecondsUsesQueuePrev();
    }

    @Test
    public void testBackwardBraveOverThreeSecondsSeeksZero() {
        backwardBraveOverThreeSecondsSeeksZero();
    }

    @Test
    public void testBackwardWhenPausedUsesQueuePrevOrNone() {
        backwardWhenPausedUsesQueuePrevOrNone();
    }

    public static void forwardUsesNativeNextWhenSupported() {
        assertEquals(
                PlaybackSkipPolicy.Action.NATIVE_NEXT,
                PlaybackSkipPolicy.resolve(true, true, true, 5000L, true, true, true),
                "playing with ACTION_SKIP_TO_NEXT uses native next");
    }

    public static void forwardFallsBackToQueueOrNoneWithoutRelaunch() {
        assertEquals(
                PlaybackSkipPolicy.Action.QUEUE_NEXT,
                PlaybackSkipPolicy.resolve(true, false, false, 5000L, true, true, false),
                "Brave forward with queue uses QUEUE_NEXT");
        assertEquals(
                PlaybackSkipPolicy.Action.NONE,
                PlaybackSkipPolicy.resolve(true, false, false, 5000L, true, false, true),
                "Brave forward with empty queue returns NONE (no relaunchLast)");
        assertEquals(
                PlaybackSkipPolicy.Action.NONE,
                PlaybackSkipPolicy.resolve(false, true, true, 0L, true, false, false),
                "paused forward with empty queue returns NONE");
        assertEquals(
                PlaybackSkipPolicy.Action.NATIVE_NEXT,
                PlaybackSkipPolicy.resolve(true, false, false, 5000L, true, false, false, true),
                "Brave forward with empty queue falls back to native next recommendation");
        assertEquals(
                PlaybackSkipPolicy.Action.QUEUE_NEXT,
                PlaybackSkipPolicy.resolve(true, false, false, 5000L, true, true, false, true),
                "Brave forward with queued items still prefers QUEUE_NEXT over fallback");
        assertEquals(
                PlaybackSkipPolicy.Action.QUEUE_NEXT,
                PlaybackSkipPolicy.resolve(true, true, false, 5000L, true, true, false, true, true),
                "Brave forward prefers QUEUE_NEXT even when ACTION_SKIP_TO_NEXT bit is set");
        assertEquals(
                PlaybackSkipPolicy.Action.NATIVE_NEXT,
                PlaybackSkipPolicy.resolve(true, true, false, 5000L, true, true, false, true, false),
                "non-Brave forward still prefers NATIVE_NEXT when ACTION_SKIP_TO_NEXT is set");
    }

    public static void backwardUsesNativePrevWhenSupported() {
        assertEquals(
                PlaybackSkipPolicy.Action.NATIVE_PREV,
                PlaybackSkipPolicy.resolve(true, true, true, 15000L, false, true, true),
                "playing with ACTION_SKIP_TO_PREVIOUS uses native prev");
    }

    public static void backwardBraveUnderThreeSecondsUsesQueuePrev() {
        assertEquals(
                PlaybackSkipPolicy.Action.QUEUE_PREV,
                PlaybackSkipPolicy.resolve(true, false, false, 3000L, false, false, true),
                "<= 3s with queue history uses QUEUE_PREV");
        assertEquals(
                PlaybackSkipPolicy.Action.SEEK_TO_ZERO,
                PlaybackSkipPolicy.resolve(true, false, false, 1000L, false, false, false),
                "<= 3s without queue history seeks to 0");
    }

    public static void backwardBraveOverThreeSecondsSeeksZero() {
        assertEquals(
                PlaybackSkipPolicy.Action.SEEK_TO_ZERO,
                PlaybackSkipPolicy.resolve(true, false, false, 3001L, false, false, true),
                "> 3s seeks to 0 even when queue history exists");
        assertEquals(
                PlaybackSkipPolicy.Action.SEEK_TO_ZERO,
                PlaybackSkipPolicy.resolve(true, false, false, 60000L, false, false, true),
                "60s seeks to 0");
    }

    public static void backwardWhenPausedUsesQueuePrevOrNone() {
        assertEquals(
                PlaybackSkipPolicy.Action.QUEUE_PREV,
                PlaybackSkipPolicy.resolve(false, false, false, 10000L, false, false, true),
                "paused with history uses QUEUE_PREV");
        assertEquals(
                PlaybackSkipPolicy.Action.NONE,
                PlaybackSkipPolicy.resolve(false, false, false, 10000L, false, false, false),
                "paused without history returns NONE");
    }
}
