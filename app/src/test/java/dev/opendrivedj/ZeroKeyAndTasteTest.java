package dev.opendrivedj;

import dev.opendrivedj.dj.DjOrchestrator;
import dev.opendrivedj.playback.ActiveTrackContext;
import dev.opendrivedj.playback.PlaybackRouter;
import org.junit.Test;

import java.util.List;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertFalse;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class ZeroKeyAndTasteTest {
    public static void runAll() {
        substitutesTasteForBoilerplateQueries();
        extractsVideoIdAndBuildsZeroKeyUrl();
        preservesVideoIdOnActiveTrackContext();
    }

    @Test
    public void testSubstitutesTasteForBoilerplateQueries() {
        substitutesTasteForBoilerplateQueries();
    }

    @Test
    public void testExtractsVideoIdAndBuildsZeroKeyUrl() {
        extractsVideoIdAndBuildsZeroKeyUrl();
    }

    @Test
    public void testPreservesVideoIdOnActiveTrackContext() {
        preservesVideoIdOnActiveTrackContext();
    }

    public static void substitutesTasteForBoilerplateQueries() {
        assertTrue(DjOrchestrator.isBoilerplateQuery("추천곡"), "ko boilerplate");
        assertTrue(DjOrchestrator.isBoilerplateQuery("trending music"), "en boilerplate");
        assertFalse(DjOrchestrator.isBoilerplateQuery("IU 밤편지"), "specific query not boilerplate");

        assertEquals("DAY6 예뻤어",
                DjOrchestrator.resolveQueryWithTaste("추천곡", List.of("DAY6 예뻤어", "IU 밤편지")),
                "uses top favorite");
        assertEquals("IU 밤편지",
                DjOrchestrator.resolveQueryWithTaste("IU 밤편지", List.of("DAY6 예뻤어")),
                "keeps explicit query");
    }

    public static void extractsVideoIdAndBuildsZeroKeyUrl() {
        assertEquals("BzYnNdJhZQw",
                PlaybackRouter.extractVideoId("https://www.youtube.com/watch?v=BzYnNdJhZQw&autoplay=1"),
                "extracts 11-char videoId");
        assertEquals("", PlaybackRouter.extractVideoId("https://evil.example/watch?v=BzYnNdJhZQw"),
                "rejects non-youtube url");
        String zeroKey = PlaybackRouter.buildZeroKeySearchUrl("IU 밤편지");
        assertTrue(zeroKey.startsWith("https://www.youtube.com/results?search_query="), "zero-key url prefix");
    }

    public static void preservesVideoIdOnActiveTrackContext() {
        ActiveTrackContext base = new ActiveTrackContext("com.brave.browser", "Song", "Artist", 200_000L, 10_000L, true, 0L);
        assertEquals("", base.videoId, "default empty videoId");
        ActiveTrackContext enriched = base.withVideoId("BzYnNdJhZQw");
        assertEquals("BzYnNdJhZQw", enriched.videoId, "withVideoId applied");
        assertEquals("Song", enriched.title, "title preserved");
    }
}
