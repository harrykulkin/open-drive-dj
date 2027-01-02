package dev.opendrivedj;

import dev.opendrivedj.overlay.LyricsTrackerState;
import org.junit.Test;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertFalse;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class LyricsTrackerStateTest {
    public static void runAll() {
        staleCallbackDiscardedWithoutLocking();
        refreshUnlocksInFlightFetch();
        setActiveVideoIdBumpsGenAndResetsMeta();
        abruptTitleChangeInvalidatesVideoId();
        playUrlTransitionGracePreventsSelfInvalidation();
        minorTitleSuffixChangeKeepsVideoId();
        compilationEnricherWaitsUpTo1500ms();
        compilationEnricherStopsWaitingWhenEnrichedOrChaptersPresent();
        fetchStallTimeoutUnlocksAndDiscardsLateCallback();
        isCurrentFetchReflectsLatestGeneration();
    }

    @Test
    public void testStaleCallbackDiscardedWithoutLocking() {
        staleCallbackDiscardedWithoutLocking();
    }

    @Test
    public void testRefreshUnlocksInFlightFetch() {
        refreshUnlocksInFlightFetch();
    }

    @Test
    public void testSetActiveVideoIdBumpsGenAndResetsMeta() {
        setActiveVideoIdBumpsGenAndResetsMeta();
    }

    @Test
    public void testAbruptTitleChangeInvalidatesVideoId() {
        abruptTitleChangeInvalidatesVideoId();
    }

    @Test
    public void testPlayUrlTransitionGracePreventsSelfInvalidation() {
        playUrlTransitionGracePreventsSelfInvalidation();
    }

    @Test
    public void testMinorTitleSuffixChangeKeepsVideoId() {
        minorTitleSuffixChangeKeepsVideoId();
    }

    @Test
    public void testCompilationEnricherWaitsUpTo1500ms() {
        compilationEnricherWaitsUpTo1500ms();
    }

    @Test
    public void testCompilationEnricherStopsWaitingWhenEnrichedOrChaptersPresent() {
        compilationEnricherStopsWaitingWhenEnrichedOrChaptersPresent();
    }

    @Test
    public void testFetchStallTimeoutUnlocksAndDiscardsLateCallback() {
        fetchStallTimeoutUnlocksAndDiscardsLateCallback();
    }

    @Test
    public void testIsCurrentFetchReflectsLatestGeneration() {
        isCurrentFetchReflectsLatestGeneration();
    }

    public static void fetchStallTimeoutUnlocksAndDiscardsLateCallback() {
        LyricsTrackerState s = new LyricsTrackerState();
        int gen1 = s.beginFetch("아일릿 - Magnetic + Cherish||vid1", 1_000L);
        assertTrue(s.isFetching(), "fetching started");
        assertFalse(s.resetIfFetchStalled(15_999L), "not stalled before 15s");
        assertTrue(s.isFetching(), "still fetching at +14.999s");

        assertTrue(s.resetIfFetchStalled(16_000L), "stalled at +15s");
        assertFalse(s.isFetching(), "fetching released after stall timeout");
        assertFalse(s.isCurrentFetch(gen1), "stalled gen1 no longer current");
        assertFalse(s.completeFetch(gen1), "late callback after stall discarded");
    }

    public static void isCurrentFetchReflectsLatestGeneration() {
        LyricsTrackerState s = new LyricsTrackerState();
        int gen1 = s.beginFetch("trackA||vid1", 100L);
        assertTrue(s.isCurrentFetch(gen1), "gen1 is current");
        int gen2 = s.beginFetch("trackB||vid2", 200L);
        assertFalse(s.isCurrentFetch(gen1), "gen1 superseded");
        assertTrue(s.isCurrentFetch(gen2), "gen2 is current");
    }

    public static void staleCallbackDiscardedWithoutLocking() {
        LyricsTrackerState s = new LyricsTrackerState();
        int gen1 = s.beginFetch("songA||vid1");
        assertTrue(s.isFetching(), "fetching after beginFetch");

        int gen2 = s.beginFetch("songB||vid2");
        assertTrue(gen2 > gen1, "fetchGen increments on new fetch");
        assertTrue(s.isFetching(), "still fetching gen2");

        // Stale gen1 finishes: must be discarded AND must NOT clear gen2 fetching flag
        assertFalse(s.completeFetch(gen1), "stale gen1 discarded");
        assertTrue(s.isFetching(), "gen2 remains fetching");

        // Current gen2 finishes: applied and fetching released
        assertTrue(s.completeFetch(gen2), "gen2 accepted");
        assertFalse(s.isFetching(), "fetching released after gen2");
    }

    public static void refreshUnlocksInFlightFetch() {
        LyricsTrackerState s = new LyricsTrackerState();
        int gen1 = s.beginFetch("songA||vid1");
        assertTrue(s.isFetching(), "fetching started");

        s.refresh();
        assertFalse(s.isFetching(), "refresh clears fetching lock");
        assertEquals("", s.getActiveTrackKey(), "refresh clears track key");
        assertFalse(s.completeFetch(gen1), "old callback discarded after refresh");
        assertFalse(s.isFetching(), "fetching stays false after discarded callback");
    }

    public static void setActiveVideoIdBumpsGenAndResetsMeta() {
        LyricsTrackerState s = new LyricsTrackerState();
        s.setActiveVideoId("vid00000001");
        s.markEnriched("vid00000001");
        s.markCommentFetched("vid00000001");
        int gen1 = s.beginFetch("track1||vid00000001");

        assertTrue(s.setActiveVideoId("vid00000002"), "video change returns true");
        assertEquals("vid00000002", s.getActiveVideoId(), "activeVideoId updated");
        assertEquals("", s.getEnrichedVideoId(), "enrichedVideoId reset");
        assertEquals("", s.getCommentFetchedVideoId(), "commentFetchedVideoId reset");
        assertEquals("", s.getActiveTrackKey(), "activeTrackKey reset");
        assertFalse(s.isFetching(), "fetching reset");
        assertFalse(s.completeFetch(gen1), "previous gen invalidated");
    }

    public static void abruptTitleChangeInvalidatesVideoId() {
        LyricsTrackerState s = new LyricsTrackerState();
        s.setActiveVideoId("vid00000001");
        s.markEnriched("vid00000001");
        assertFalse(s.observeRawTitle("IU - Through the Night (Official MV)", "vid00000001"),
                "first observation does not invalidate");

        assertTrue(s.observeRawTitle("Metallica - Master of Puppets", "vid00000001"),
                "abrupt title change invalidates stale videoId");
        assertEquals("", s.getActiveVideoId(), "activeVideoId cleared");
        assertEquals("", s.getEnrichedVideoId(), "enrichedVideoId cleared");
        assertTrue(s.isInvalidatedVideoId("vid00000001"), "invalidated id remembered");
        assertFalse(s.isInvalidatedVideoId("vid00000002"), "new id not invalidated");
    }

    public static void playUrlTransitionGracePreventsSelfInvalidation() {
        LyricsTrackerState s = new LyricsTrackerState();
        s.setActiveVideoId("vid00000001");
        assertFalse(s.observeRawTitle("IU - Through the Night", "vid00000001"),
                "initial Song A");

        // playUrl switches to vidB while MediaSession still reports Song A
        assertTrue(s.setActiveVideoId("vid00000002", "IU - Through the Night"),
                "switches to vidB with previousTitle guard");
        assertFalse(s.observeRawTitle("IU - Through the Night", "vid00000002"),
                "lingering Song A ignored during transition");
        assertEquals("", s.getLastRawTitle(), "lastRawTitle not polluted by lingering Song A");
        assertFalse(s.observeRawTitle("IU - Through the Night - YouTube", "vid00000002"),
                "lingering Song A with suffix also ignored");

        // Player finishes switching to Song B: must NOT self-invalidate vidB
        assertFalse(s.observeRawTitle("Metallica - Master of Puppets", "vid00000002"),
                "arrival of Song B does not invalidate vidB");
        assertEquals("vid00000002", s.getActiveVideoId(), "vidB remains active");
        assertFalse(s.isInvalidatedVideoId("vid00000002"), "vidB not invalidated");
        assertEquals("Metallica - Master of Puppets", s.getLastRawTitle(), "lastRawTitle updated to Song B");

        // Subsequent manual switch to Song C inside player MUST invalidate vidB
        assertTrue(s.observeRawTitle("NewJeans - Hype Boy", "vid00000002"),
                "later abrupt change to Song C invalidates vidB");
        assertTrue(s.isInvalidatedVideoId("vid00000002"), "vidB invalidated on manual skip");

        // Same videoId re-launch with previousTitle still clears lastRawTitle and protects transition
        s.setActiveVideoId("vid00000003");
        assertFalse(s.setActiveVideoId("vid00000003", "NewJeans - Hype Boy"),
                "same videoId returns false");
        assertEquals("", s.getLastRawTitle(), "same videoId guard resets lastRawTitle");
        assertFalse(s.observeRawTitle("NewJeans - Hype Boy", "vid00000003"),
                "lingering title ignored on same videoId re-launch");
        assertFalse(s.observeRawTitle("Daft Punk - Get Lucky", "vid00000003"),
                "new title accepted without self-invalidation");
        assertEquals("vid00000003", s.getActiveVideoId(), "vid00000003 stays active");
    }

    public static void minorTitleSuffixChangeKeepsVideoId() {
        LyricsTrackerState s = new LyricsTrackerState();
        s.setActiveVideoId("vid00000001");
        assertFalse(s.observeRawTitle("IU - Through the Night", "vid00000001"),
                "initial title");
        assertFalse(s.observeRawTitle("IU - Through the Night - YouTube", "vid00000001"),
                "suffix change should not invalidate");
        assertEquals("vid00000001", s.getActiveVideoId(), "videoId kept");
    }

    public static void compilationEnricherWaitsUpTo1500ms() {
        LyricsTrackerState s = new LyricsTrackerState();
        s.setActiveVideoId("comp0000001");
        assertTrue(s.shouldWaitForCompilationEnricher(true, true, "comp0000001", false, 1000L),
                "starts waiting at 1000ms");
        assertTrue(s.shouldWaitForCompilationEnricher(true, true, "comp0000001", false, 2000L),
                "still waiting at +1000ms");
        assertTrue(s.shouldWaitForCompilationEnricher(true, true, "comp0000001", false, 2499L),
                "still waiting at +1499ms");
        assertFalse(s.shouldWaitForCompilationEnricher(true, true, "comp0000001", false, 2500L),
                "stops waiting at +1500ms");
    }

    public static void compilationEnricherStopsWaitingWhenEnrichedOrChaptersPresent() {
        LyricsTrackerState s = new LyricsTrackerState();
        s.setActiveVideoId("comp0000002");
        assertTrue(s.shouldWaitForCompilationEnricher(true, true, "comp0000002", false, 100L),
                "initially waits");
        s.markEnriched("comp0000002");
        assertFalse(s.shouldWaitForCompilationEnricher(true, true, "comp0000002", false, 200L),
                "stops waiting once enriched");

        LyricsTrackerState s2 = new LyricsTrackerState();
        assertFalse(s2.shouldWaitForCompilationEnricher(true, false, "comp0000003", false, 100L),
                "does not wait without YT key");
        assertFalse(s2.shouldWaitForCompilationEnricher(true, true, "comp0000003", true, 100L),
                "does not wait when chapters already exist");
        assertFalse(s2.shouldWaitForCompilationEnricher(false, true, "single00001", false, 100L),
                "does not wait for non-compilation title");
    }
}
