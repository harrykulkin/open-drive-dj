package dev.opendrivedj;

import dev.opendrivedj.lyrics.LrclibLyrics;
import dev.opendrivedj.lyrics.SponsorBlockClient;
import dev.opendrivedj.lyrics.SyncTimeline;
import dev.opendrivedj.lyrics.YouTubeCaptionSync;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class SyncPipelineTest {
    public static void runAll() {
        cacheKeyPrefersVideoIdElseComposite();
        syncRecordSerializationPreservesAnchors();
        studioDurationMatchWithinTwoSeconds();
        sponsorBlockParsingAndOffTopicAccumulation();
        ccToLrclibMedianOffsetInference();
        ccFormat3XmlAndConsensusClusteringForRepeatedChorus();
        captionTrackSelectionPrefersLanguageAndManual();
        oneTapSnapComputesExactOffset();
        windowIndexMatchesCurrentLine();
    }

    @Test
    public void testCacheKeyPrefersVideoIdElseComposite() {
        cacheKeyPrefersVideoIdElseComposite();
    }

    @Test
    public void testSyncRecordSerializationPreservesAnchors() {
        syncRecordSerializationPreservesAnchors();
    }

    @Test
    public void testStudioDurationMatchWithinTwoSeconds() {
        studioDurationMatchWithinTwoSeconds();
    }

    @Test
    public void testSponsorBlockParsingAndOffTopicAccumulation() {
        sponsorBlockParsingAndOffTopicAccumulation();
    }

    @Test
    public void testCcToLrclibMedianOffsetInference() {
        ccToLrclibMedianOffsetInference();
    }

    @Test
    public void testCcFormat3XmlAndConsensusClusteringForRepeatedChorus() {
        ccFormat3XmlAndConsensusClusteringForRepeatedChorus();
    }

    @Test
    public void testCaptionTrackSelectionPrefersLanguageAndManual() {
        captionTrackSelectionPrefersLanguageAndManual();
    }

    @Test
    public void testOneTapSnapComputesExactOffset() {
        oneTapSnapComputesExactOffset();
    }

    @Test
    public void testWindowIndexMatchesCurrentLine() {
        windowIndexMatchesCurrentLine();
    }

    public static void cacheKeyPrefersVideoIdElseComposite() {
        assertEquals(
                "vid:dQw4w9WgXcQ",
                SyncTimeline.buildCacheKey("dQw4w9WgXcQ", "IU", "Through the Night", 253_000L),
                "valid 11-char videoId takes priority");

        assertEquals(
                "meta:iu|throughthenight|255",
                SyncTimeline.buildCacheKey("", "IU", "Through the Night", 253_000L),
                "falls back to normalized artist|title|durationBucket (5s)");

        assertEquals(
                "meta:아이유|밤편지|255",
                SyncTimeline.buildCacheKey("short", "아이유", "밤편지", 254_000L),
                "invalid videoId falls back to composite Hangul key");

        assertEquals(
                "",
                SyncTimeline.buildCacheKey("", "Artist", "", 200_000L),
                "missing title produces empty key");
    }

    public static void syncRecordSerializationPreservesAnchors() {
        List<SyncTimeline.Anchor> anchors = Arrays.asList(
                new SyncTimeline.Anchor(10_000L, 25_000L),
                new SyncTimeline.Anchor(60_000L, 75_500L));
        SyncTimeline.SyncRecord original = new SyncTimeline.SyncRecord(
                -15_000L, anchors, 1_700_000_000_000L, SyncTimeline.SOURCE_MANUAL);
        String encoded = original.serialize();
        SyncTimeline.SyncRecord decoded = SyncTimeline.SyncRecord.deserialize(encoded);

        assertTrue(decoded != null, "deserialized record must not be null");
        assertEquals(-15_000L, decoded.offsetMs, "offset preserved");
        assertEquals(1_700_000_000_000L, decoded.updatedAtMs, "timestamp preserved");
        assertEquals(SyncTimeline.SOURCE_MANUAL, decoded.source, "source preserved");
        assertEquals(2, decoded.anchors.size(), "anchors count preserved");
        assertEquals(10_000L, decoded.anchors.get(0).studioMs, "anchor0 studioMs");
        assertEquals(25_000L, decoded.anchors.get(0).videoMs, "anchor0 videoMs");
        assertEquals(-15_500L, decoded.anchors.get(1).offsetMs(), "anchor1 derived offset");
    }

    public static void studioDurationMatchWithinTwoSeconds() {
        assertTrue(SyncTimeline.isStudioDurationMatch(210_000L, 210_000L), "exact match");
        assertTrue(SyncTimeline.isStudioDurationMatch(212_000L, 210_000L), "+2000ms boundary");
        assertTrue(SyncTimeline.isStudioDurationMatch(208_000L, 210_000L), "-2000ms boundary");
        assertTrue(!SyncTimeline.isStudioDurationMatch(212_001L, 210_000L), "+2001ms exceeds tolerance");
        assertTrue(!SyncTimeline.isStudioDurationMatch(0L, 210_000L), "unknown video duration");
        assertTrue(!SyncTimeline.isStudioDurationMatch(210_000L, 0L), "unknown lrclib duration");
    }

    public static void sponsorBlockParsingAndOffTopicAccumulation() {
        String json = "[{\"category\":\"music_offtopic\",\"segment\":[0,15.5]},"
                + "{\"category\":\"music_offtopic\",\"segment\":[10,18.0]},"
                + "{\"category\":\"music_offtopic\",\"segment\":[60,75]}]";
        List<SyncTimeline.OffTopicSegment> segs = SponsorBlockClient.parseSkipSegmentsJson(json);
        assertEquals(2, segs.size(), "overlapping intro segments merged");
        assertEquals(0L, segs.get(0).startMs, "merged intro start");
        assertEquals(18_000L, segs.get(0).endMs, "merged intro end");
        assertEquals(60_000L, segs.get(1).startMs, "skit start");
        assertEquals(75_000L, segs.get(1).endMs, "skit end");

        // Inside intro [0, 18s]: music stays at 0
        assertEquals(0L, SyncTimeline.effectiveSyncedPosMs(10_000L, 0L, segs), "inside intro");
        // After intro at 28s: 28 - 18 = 10s
        assertEquals(10_000L, SyncTimeline.effectiveSyncedPosMs(28_000L, 0L, segs), "after intro");
        // Inside mid-song skit [60, 75s] at 65s: 65 - 18 - 5 = 42s
        assertEquals(42_000L, SyncTimeline.effectiveSyncedPosMs(65_000L, 0L, segs), "inside mid-song skit");
        // After mid-song skit at 85s: 85 - 18 - 15 = 52s
        assertEquals(52_000L, SyncTimeline.effectiveSyncedPosMs(85_000L, 0L, segs), "after mid-song skit");
        // Manual offset stacks cleanly on top of music elapsed time
        assertEquals(50_000L, SyncTimeline.effectiveSyncedPosMs(85_000L, -2_000L, segs), "with manual offset");
        // Empty / invalid JSON returns empty list safely
        assertEquals(0, SponsorBlockClient.parseSkipSegmentsJson("").size(), "empty JSON");
        assertEquals(0, SponsorBlockClient.parseSkipSegmentsJson("{\"error\":404}").size(), "non-array JSON");
    }

    public static void ccToLrclibMedianOffsetInference() {
        String watchHtml = "var ytInitialPlayerResponse = {\"captions\":{\"playerCaptionsTracklistRenderer\":"
                + "{\"captionTracks\":[{\"baseUrl\":\"https:\\/\\/www.youtube.com\\/api\\/timedtext?v=abc\\u0026lang=en\"}]}}};";
        assertEquals(
                "https://www.youtube.com/api/timedtext?v=abc&lang=en",
                YouTubeCaptionSync.extractCaptionBaseUrl(watchHtml),
                "unescapes captionTracks baseUrl");

        String xml = "<transcript>"
                + "<text start=\"25.0\" dur=\"3.0\">We were &amp; young in the summer night</text>"
                + "<text start=\"35.2\" dur=\"3.0\">Running down the highway lights</text>"
                + "<text start=\"46.0\" dur=\"3.0\">Never gonna fade away tonight</text>"
                + "<text start=\"80.0\" dur=\"3.0\">completely unrelated intro chatter</text>"
                + "</transcript>";
        List<YouTubeCaptionSync.CaptionCue> cues = YouTubeCaptionSync.parseTimedTextXml(xml);
        assertEquals(4, cues.size(), "parsed 4 XML cues");

        List<LrclibLyrics.Line> lyrics = Arrays.asList(
                new LrclibLyrics.Line(10_000L, "We were young in the summer night"),
                new LrclibLyrics.Line(20_000L, "Running down the highway lights"),
                new LrclibLyrics.Line(31_000L, "Never gonna fade away tonight"));

        YouTubeCaptionSync.OffsetEstimate est = YouTubeCaptionSync.estimateMedianOffset(cues, lyrics);
        assertTrue(est.matched, "should match 3 lyric lines");
        assertEquals(3, est.anchorCount, "matched anchor count");
        // Samples: (10000-25000)=-15000, (20000-35200)=-15200, (31000-46000)=-15000 -> median = -15000
        assertEquals(-15_000L, est.offsetMs, "median offset is -15000ms");

        // JSON3 format parsing check
        String json3 = "{\"events\":[{\"tStartMs\":12500,\"segs\":[{\"utf8\":\"Hello world tonight\"}]},"
                + "{\"tStartMs\":15000,\"segs\":[{\"utf8\":\"[Music]\"}]}]}";
        List<YouTubeCaptionSync.CaptionCue> jsonCues = YouTubeCaptionSync.parseTimedTextJson3(json3);
        assertEquals(1, jsonCues.size(), "skips [Music] tag in json3");
        assertEquals(12_500L, jsonCues.get(0).startMs, "json3 tStartMs");

        // Fallback when insufficient matches
        YouTubeCaptionSync.OffsetEstimate miss = YouTubeCaptionSync.estimateMedianOffset(
                Collections.singletonList(new YouTubeCaptionSync.CaptionCue(5_000L, "no match here")),
                lyrics);
        assertTrue(!miss.matched, "insufficient matches returns none");
        assertEquals(0L, miss.offsetMs, "fallback offset is 0");
    }

    public static void ccFormat3XmlAndConsensusClusteringForRepeatedChorus() {
        // Real-world YouTube Innertube ANDROID timedtext format="3" (<p t="..."> with <s> spans)
        String srv3 = "<?xml version=\"1.0\" encoding=\"utf-8\" ?><timedtext format=\"3\"><body>"
                + "<p t=\"7205\" d=\"1500\">[환호]</p>"
                + "<p t=\"18340\" d=\"1500\">[음악]</p>"
                + "<p t=\"22640\" d=\"3000\"><s>손끝 약속은</s><s t=\"500\"> 안 했지만 [음악]</s></p>"
                + "<p t=\"52680\" d=\"2500\">친절은 범죄야 상냥하게</p>"
                + "<p t=\"64680\" d=\"2000\">새게 손가락</p>"
                + "<p t=\"79250\" d=\"2000\">[음악] 제포하겠어</p>"
                + "<p t=\"116200\" d=\"2500\">습관성 친절은 [음악] 범죄야</p>"
                + "<p t=\"153400\" d=\"1500\">약속은</p>"
                + "</body></timedtext>";
        List<YouTubeCaptionSync.CaptionCue> cues = YouTubeCaptionSync.parseTimedTextXml(srv3);
        assertEquals(6, cues.size(), "format-3 <p t=...> parsed and pure [환호]/[음악] skipped");
        assertEquals(22_640L, cues.get(0).startMs, "first lyric cue timestamp in ms");

        List<LrclibLyrics.Line> lyrics = Arrays.asList(
                new LrclibLyrics.Line(13_170L, "새끼 손가락 건 약속은 안 했지만"),
                new LrclibLyrics.Line(42_740L, "말했지 습관성 친절은 범죄야"),
                new LrclibLyrics.Line(56_000L, "새끼 손가락 건 약속은 안 했지만"),
                new LrclibLyrics.Line(70_590L, "체포하겠어"),
                new LrclibLyrics.Line(107_060L, "말했지 습관성 친절은 범죄야"));

        YouTubeCaptionSync.OffsetEstimate est = YouTubeCaptionSync.estimateMedianOffset(cues, lyrics);
        assertTrue(est.matched, "consensus clustering must match repeated-chorus live video");
        assertTrue(est.anchorCount >= 4, "expected >=4 inlier anchors, got " + est.anchorCount);
        assertTrue(est.offsetMs >= -10_500L && est.offsetMs <= -8_500L,
                "expected ~-9.5s offset (not chorus outlier -51.5s), got " + est.offsetMs);
    }

    public static void captionTrackSelectionPrefersLanguageAndManual() {
        String json = "{\"captions\":{\"playerCaptionsTracklistRenderer\":{\"captionTracks\":["
                + "{\"baseUrl\":\"https://yt/en-asr\",\"languageCode\":\"en\",\"kind\":\"asr\"},"
                + "{\"baseUrl\":\"https://yt/ko-asr\",\"languageCode\":\"ko\",\"kind\":\"asr\"},"
                + "{\"baseUrl\":\"https://yt/ko-manual\",\"languageCode\":\"ko\"}"
                + "]}}}";
        assertEquals("https://yt/ko-manual",
                YouTubeCaptionSync.extractCaptionBaseUrl(json, "ko"),
                "prefers manual ko track over ko-asr and en-asr");
        assertEquals("https://yt/en-asr",
                YouTubeCaptionSync.extractCaptionBaseUrl(json, "en"),
                "prefers matching language track when requested");
    }

    public static void oneTapSnapComputesExactOffset() {
        long baseMusicPosMs = 25_000L;
        long tappedLineTimeMs = 10_000L;
        long offset = SyncTimeline.computeSnapOffsetMs(baseMusicPosMs, tappedLineTimeMs);
        assertEquals(-15_000L, offset, "offset snaps 25s music pos back to 10s line");
        assertEquals(
                tappedLineTimeMs,
                SyncTimeline.effectiveSyncedPosMs(baseMusicPosMs, offset, Collections.emptyList()),
                "applying snapped offset lands exactly on tapped line");

        // Reverse case: video is ahead of studio audio (tapped line is later than current pos)
        long aheadOffset = SyncTimeline.computeSnapOffsetMs(10_000L, 14_500L);
        assertEquals(4_500L, aheadOffset, "positive offset when line is ahead");
        assertEquals(
                14_500L,
                SyncTimeline.effectiveSyncedPosMs(10_000L, aheadOffset, Collections.emptyList()),
                "applying positive offset lands exactly on tapped line");
    }

    public static void windowIndexMatchesCurrentLine() {
        List<LrclibLyrics.Line> lines = Arrays.asList(
                new LrclibLyrics.Line(5_000L, "Line 0"),
                new LrclibLyrics.Line(12_000L, "Line 1"),
                new LrclibLyrics.Line(20_000L, "Line 2"));
        assertEquals(-1, LrclibLyrics.windowIndexAt(lines, 1_000L), "before first line");
        assertEquals(0, LrclibLyrics.windowIndexAt(lines, 5_000L), "exact first line");
        assertEquals(1, LrclibLyrics.windowIndexAt(lines, 15_000L), "middle line");
        assertEquals(2, LrclibLyrics.windowIndexAt(lines, 30_000L), "last line");
    }
}
