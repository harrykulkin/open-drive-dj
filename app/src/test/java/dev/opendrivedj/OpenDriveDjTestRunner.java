package dev.opendrivedj;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Zero-dependency pure-JVM test runner for OpenDriveDJ.
 */
public final class OpenDriveDjTestRunner {
    public static void main(String[] args) {
        Map<String, Runnable> suites = new LinkedHashMap<>();
        suites.put("LrclibLyricsTest", LrclibLyricsTest::runAll);
        suites.put("DescriptionChapterParserTest", DescriptionChapterParserTest::runAll);
        suites.put("AaLyricFormatterTest", AaLyricFormatterTest::runAll);
        suites.put("DjIntentParserTest", DjIntentParserTest::runAll);
        suites.put("ChannelIdCacheTest", ChannelIdCacheTest::runAll);
        suites.put("SkipPressTest", SkipPressTest::runAll);
        suites.put("ButtonGuardTest", ButtonGuardTest::runAll);
        suites.put("SttEndpointPolicyTest", SttEndpointPolicyTest::runAll);
        suites.put("CommentTracklistParserTest", CommentTracklistParserTest::runAll);
        suites.put("DjQueueTest", DjQueueTest::runAll);
        suites.put("DjOrchestratorTest", DjOrchestratorTest::runAll);
        suites.put("DjLlmClientPlanTest", DjLlmClientPlanTest::runAll);
        suites.put("ZeroKeyAndTasteTest", ZeroKeyAndTasteTest::runAll);
        suites.put("LyricsTrackerStateTest", LyricsTrackerStateTest::runAll);
        suites.put("PlaybackSkipPolicyTest", PlaybackSkipPolicyTest::runAll);
        suites.put("CarConnectionStateTest", CarConnectionStateTest::runAll);
        suites.put("DjRemoteActionPlannerTest", DjRemoteActionPlannerTest::runAll);
        suites.put("LocaleSupportTest", LocaleSupportTest::runAll);
        suites.put("YouTubeZeroKeyResolverTest", YouTubeZeroKeyResolverTest::runAll);
        suites.put("SyncPipelineTest", SyncPipelineTest::runAll);

        int passed = 0;
        int failed = 0;
        for (Map.Entry<String, Runnable> e : suites.entrySet()) {
            try {
                e.getValue().run();
                System.out.println("[PASS] " + e.getKey());
                passed++;
            } catch (Throwable t) {
                System.err.println("[FAIL] " + e.getKey() + ": " + t.getMessage());
                t.printStackTrace(System.err);
                failed++;
            }
        }
        System.out.println("Summary: " + passed + " passed, " + failed + " failed.");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
