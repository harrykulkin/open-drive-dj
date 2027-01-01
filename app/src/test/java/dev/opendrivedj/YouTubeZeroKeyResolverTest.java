package dev.opendrivedj;

import dev.opendrivedj.dj.YouTubeZeroKeyResolver;
import dev.opendrivedj.playback.PlaybackRouter;
import org.junit.Test;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class YouTubeZeroKeyResolverTest {
    public static void runAll() {
        extractsVideoRendererOverGenericId();
        fallsBackToGenericVideoId();
        handlesEmptyAndMalformedHtml();
        buildsValidatedWatchUrl();
    }

    @Test
    public void testExtractsVideoRendererOverGenericId() {
        extractsVideoRendererOverGenericId();
    }

    @Test
    public void testFallsBackToGenericVideoId() {
        fallsBackToGenericVideoId();
    }

    @Test
    public void testHandlesEmptyAndMalformedHtml() {
        handlesEmptyAndMalformedHtml();
    }

    @Test
    public void testBuildsValidatedWatchUrl() {
        buildsValidatedWatchUrl();
    }

    public static void extractsVideoRendererOverGenericId() {
        String sample = "<script>var ytInitialData = {"
                + "\"adPreview\":{\"videoId\":\"AD123456789\"},"
                + "\"contents\":{\"videoRenderer\":{\"videoId\":\"BzYnNdJhZQw\",\"title\":\"IU\"}}"
                + "};</script>";
        assertEquals("BzYnNdJhZQw",
                YouTubeZeroKeyResolver.extractFirstVideoId(sample),
                "prefers organic videoRenderer videoId over ad/preview");
    }

    public static void fallsBackToGenericVideoId() {
        String sample = "{\"player\":{\"videoId\":\"EjMTw4xLcBI\"}}";
        assertEquals("EjMTw4xLcBI",
                YouTubeZeroKeyResolver.extractFirstVideoId(sample),
                "falls back to generic videoId when videoRenderer absent");
    }

    public static void handlesEmptyAndMalformedHtml() {
        assertEquals("", YouTubeZeroKeyResolver.extractFirstVideoId(null), "null html");
        assertEquals("", YouTubeZeroKeyResolver.extractFirstVideoId(""), "empty html");
        assertEquals("", YouTubeZeroKeyResolver.extractFirstVideoId("<html><body>no results</body></html>"), "no id");
        assertEquals("", YouTubeZeroKeyResolver.extractFirstVideoId("{\"videoId\":\"too_short\"}"), "invalid length");
    }

    public static void buildsValidatedWatchUrl() {
        String url = YouTubeZeroKeyResolver.buildWatchUrl("BzYnNdJhZQw");
        assertEquals("https://www.youtube.com/watch?v=BzYnNdJhZQw&autoplay=1", url, "autoplay watch url");
        assertTrue(PlaybackRouter.isAllowedWatchUrl(url), "allowed by PlaybackRouter");
        assertEquals("", YouTubeZeroKeyResolver.buildWatchUrl("bad"), "rejects invalid id");
        assertEquals("", YouTubeZeroKeyResolver.buildWatchUrl(null), "rejects null id");
    }
}
