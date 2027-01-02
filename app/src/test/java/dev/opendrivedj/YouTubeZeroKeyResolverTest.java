package dev.opendrivedj;

import dev.opendrivedj.dj.DjQueue;
import dev.opendrivedj.dj.YouTubeZeroKeyResolver;
import dev.opendrivedj.playback.PlaybackRouter;
import org.junit.Test;

import java.util.List;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class YouTubeZeroKeyResolverTest {
    public static void runAll() {
        extractsVideoRendererOverGenericId();
        fallsBackToGenericVideoId();
        handlesEmptyAndMalformedHtml();
        buildsValidatedWatchUrl();
        extractsVideoRendererFromLargeHtmlQuickly();
        prefersSingleOverCompilationWhenRequested();
        extractsMultipleFilteredUniqueVideoItemsForQueue();
        extractsRadioMixItemsFromInnertubeNextJson();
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

    @Test
    public void testExtractsVideoRendererFromLargeHtmlQuickly() {
        extractsVideoRendererFromLargeHtmlQuickly();
    }

    @Test
    public void testPrefersSingleOverCompilationWhenRequested() {
        prefersSingleOverCompilationWhenRequested();
    }

    @Test
    public void testExtractsMultipleFilteredUniqueVideoItemsForQueue() {
        extractsMultipleFilteredUniqueVideoItemsForQueue();
    }

    @Test
    public void testExtractsRadioMixItemsFromInnertubeNextJson() {
        extractsRadioMixItemsFromInnertubeNextJson();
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
        assertEquals("https://www.youtube.com/watch?v=BzYnNdJhZQw&list=RDBzYnNdJhZQw&autoplay=1", url, "radio autoplay watch url");
        assertTrue(PlaybackRouter.isAllowedWatchUrl(url), "allowed by PlaybackRouter");
        assertEquals("BzYnNdJhZQw", PlaybackRouter.extractVideoId(url), "extracts videoId from radio url");
        assertEquals("", YouTubeZeroKeyResolver.buildWatchUrl("bad"), "rejects invalid id");
        assertEquals("", YouTubeZeroKeyResolver.buildWatchUrl(null), "rejects null id");
    }

    public static void extractsVideoRendererFromLargeHtmlQuickly() {
        StringBuilder sb = new StringBuilder(1_000_000);
        for (int i = 0; i < 900_000 / 10; i++) {
            sb.append("0123456789");
        }
        sb.append("\"videoRenderer\":{\"videoId\":\"DRdAgeHuL_g\",\"title\":\"drive\"}");
        long t0 = System.nanoTime();
        String id = YouTubeZeroKeyResolver.extractFirstVideoId(sb.toString());
        long dtMs = (System.nanoTime() - t0) / 1_000_000L;
        assertEquals("DRdAgeHuL_g", id, "finds videoRenderer near 900KB");
        assertTrue(dtMs < 1000L, "extraction completes quickly (" + dtMs + "ms)");
    }

    public static void prefersSingleOverCompilationWhenRequested() {
        String html = "<script>var ytInitialData = {"
                + "\"a\":{\"videoRenderer\":{\"videoId\":\"COMP0000001\",\"title\":{\"runs\":[{\"text\":\"올페스 - 머무르 7곡 꿈꾸던 어른이 되었나요? 26분\"}]}}},"
                + "\"b\":{\"videoRenderer\":{\"videoId\":\"SHORT000001\",\"title\":{\"runs\":[{\"text\":\"올페스 #shorts\"}]}}},"
                + "\"c\":{\"videoRenderer\":{\"videoId\":\"SINGLE00001\",\"title\":{\"runs\":[{\"text\":\"올페스 - 머무르 (Official Audio)\"}]}}}"
                + "};</script>";
        assertEquals("SINGLE00001",
                YouTubeZeroKeyResolver.extractFirstVideoId(html, true),
                "skips compilation and shorts to pick single");
        assertEquals("COMP0000001",
                YouTubeZeroKeyResolver.extractFirstVideoId(html, false),
                "preserves first videoRenderer when compilation allowed");

        String onlyComp = "{\"a\":{\"videoRenderer\":{\"videoId\":\"COMP0000001\",\"title\":{\"runs\":[{\"text\":\"올페스 7곡 26분\"}]}}}}";
        assertEquals("COMP0000001",
                YouTubeZeroKeyResolver.extractFirstVideoId(onlyComp, true),
                "falls back to compilation when no single exists");
    }

    public static void extractsMultipleFilteredUniqueVideoItemsForQueue() {
        String html = "<script>var ytInitialData = {"
                + "\"a\":{\"videoRenderer\":{\"videoId\":\"COMP0000001\",\"title\":{\"runs\":[{\"text\":\"머무르 모음 7곡 26분\"}]}}},"
                + "\"b\":{\"videoRenderer\":{\"videoId\":\"SHORT000001\",\"title\":{\"runs\":[{\"text\":\"머무르 #shorts\"}]}}},"
                + "\"c\":{\"videoRenderer\":{\"videoId\":\"TEAS0000001\",\"title\":{\"runs\":[{\"text\":\"머무르 MV Teaser\"}]}}},"
                + "\"d\":{\"videoRenderer\":{\"videoId\":\"SING0000001\",\"title\":{\"runs\":[{\"text\":\"MEOMURU (머무르) - 꿈꾸던 어른이 되었나요?\"}]}}},"
                + "\"e\":{\"videoRenderer\":{\"videoId\":\"SING0000001\",\"title\":{\"runs\":[{\"text\":\"MEOMURU (머무르) - 꿈꾸던 어른이 되었나요? dup\"}]}}},"
                + "\"f\":{\"videoRenderer\":{\"videoId\":\"SING0000002\",\"title\":{\"runs\":[{\"text\":\"meomuru (머무르) - 꿈꾸던 어른이 되었나요?\"}]}}},"
                + "\"g\":{\"videoRenderer\":{\"videoId\":\"SING0000003\",\"title\":{\"runs\":[{\"text\":\"머무르 - 밤의 조각\"}]}}},"
                + "\"h\":{\"videoRenderer\":{\"videoId\":\"SING0000004\",\"title\":{\"runs\":[{\"text\":\"머무르 - 달빛 아래\"}]}}},"
                + "\"i\":{\"videoRenderer\":{\"videoId\":\"SING0000005\",\"title\":{\"runs\":[{\"text\":\"머무르 - 지나가는 바람\"}]}}}"
                + "};</script>";

        List<DjQueue.Item> singleFirst = YouTubeZeroKeyResolver.extractVideoItems(html, 8, true);
        assertEquals(5, singleFirst.size(), "4 unique singles + 1 deferred compilation");
        assertEquals("SING0000001", singleFirst.get(0).videoId, "first single");
        assertEquals("SING0000003", singleFirst.get(1).videoId, "second unique single (dup title skipped)");
        assertEquals("SING0000004", singleFirst.get(2).videoId, "third single");
        assertEquals("SING0000005", singleFirst.get(3).videoId, "fourth single");
        assertEquals("COMP0000001", singleFirst.get(4).videoId, "compilation deferred to end");

        DjQueue q = new DjQueue();
        q.replaceWithFiltered(singleFirst, "머무르");
        assertEquals("SING0000001", q.next().videoId, "plays first single");
        assertTrue(q.hasNext(), "queue has remaining tracks after starting first song");
        assertEquals(4, q.size(), "4 upcoming tracks remain in DjQueue");

        List<DjQueue.Item> compAllowed = YouTubeZeroKeyResolver.extractVideoItems(html, 3, false);
        assertEquals(3, compAllowed.size(), "capped at maxItems=3");
        assertEquals("COMP0000001", compAllowed.get(0).videoId, "compilation kept first when requested");
        assertEquals("SING0000001", compAllowed.get(1).videoId, "single follows");
        assertEquals("SING0000003", compAllowed.get(2).videoId, "dup id/title skipped");

        assertEquals(0, YouTubeZeroKeyResolver.extractVideoItems("", 8, true).size(), "empty html");
        assertEquals(0, YouTubeZeroKeyResolver.extractVideoItems(html, 0, true).size(), "zero maxItems");
    }

    public static void extractsRadioMixItemsFromInnertubeNextJson() {
        String json = "{\"contents\":{\"playlist\":{\"contents\":["
                + "{\"playlistPanelVideoRenderer\":{\"title\":{\"simpleText\":\"머무르 - 꿈꾸던 어른이 되었나요?\"},"
                + "\"shortBylineText\":{\"runs\":[{\"text\":\"NN Music\"}]},\"selected\":true,\"videoId\":\"uQ_f4Jswwrk\"}},"
                + "{\"playlistPanelVideoRenderer\":{\"title\":{\"simpleText\":\"너드커넥션 - 좋은 밤 좋은 꿈\"},"
                + "\"shortBylineText\":{\"runs\":[{\"text\":\"웅키\"}]},\"selected\":false,\"videoId\":\"mTonMiKVZRw\"}},"
                + "{\"playlistPanelVideoRenderer\":{\"title\":{\"runs\":[{\"text\":\"한로로 - 사랑하게 될 거야\"}]},"
                + "\"shortBylineText\":{\"runs\":[{\"text\":\"슬랴+\"}]},\"selected\":false,\"videoId\":\"eKtSbXHaqLM\"}},"
                + "{\"playlistPanelVideoRenderer\":{\"title\":{\"simpleText\":\"추천 #shorts\"},"
                + "\"shortBylineText\":{\"runs\":[{\"text\":\"Shorts\"}]},\"selected\":false,\"videoId\":\"SHORT000001\"}},"
                + "{\"playlistPanelVideoRenderer\":{\"title\":{\"simpleText\":\"감성 발라드 모음 10곡 40분\"},"
                + "\"shortBylineText\":{\"runs\":[{\"text\":\"Playlist\"}]},\"selected\":false,\"videoId\":\"COMP0000001\"}},"
                + "{\"playlistPanelVideoRenderer\":{\"title\":{\"simpleText\":\"너드커넥션 - 좋은 밤 좋은 꿈\"},"
                + "\"shortBylineText\":{\"runs\":[{\"text\":\"dup\"}]},\"selected\":false,\"videoId\":\"DUP00000001\"}},"
                + "{\"playlistPanelVideoRenderer\":{\"title\":{\"simpleText\":\"AKMU - 오랜 날 오랜 밤\"},"
                + "\"shortBylineText\":{\"runs\":[{\"text\":\"웅키\"}]},\"selected\":false,\"videoId\":\"9ALfmVkvWmk\"}}"
                + "]}}}";

        List<DjQueue.Item> mix = YouTubeZeroKeyResolver.extractRadioMixItems(json, "uQ_f4Jswwrk", 5);
        assertEquals(4, mix.size(), "3 unique singles + 1 deferred compilation (seed/selected/shorts/dup skipped)");
        assertEquals("mTonMiKVZRw", mix.get(0).videoId, "first mix track");
        assertEquals("웅키", mix.get(0).channelTitle, "artist extracted from shortBylineText");
        assertEquals("eKtSbXHaqLM", mix.get(1).videoId, "runs title supported");
        assertEquals("9ALfmVkvWmk", mix.get(2).videoId, "third unique single");
        assertEquals("COMP0000001", mix.get(3).videoId, "compilation deferred");
        assertTrue(mix.get(0).watchUrl.contains("&list=RDmTonMiKVZRw&autoplay=1"), "mix item keeps RD autoplay url");

        assertEquals(0, YouTubeZeroKeyResolver.extractRadioMixItems("", "uQ_f4Jswwrk", 5).size(), "empty json");
        assertEquals(0, YouTubeZeroKeyResolver.extractRadioMixItems(json, "uQ_f4Jswwrk", 0).size(), "zero max");
    }
}
