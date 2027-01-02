package dev.opendrivedj;

import dev.opendrivedj.dj.DjLlmClient;
import dev.opendrivedj.dj.DjQueue;
import dev.opendrivedj.dj.DjRemoteActionPlanner;
import dev.opendrivedj.playback.ActiveTrackContext;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class DjRemoteActionPlannerTest {
    public static void runAll() {
        plansEmptyAndTransportCommands();
        plansSearchVsZeroKey();
        filtersCandidatesAndBuildsRemainingQueue();
        formatsTrackAndButtonLabels();
        extractsQueryFromExtras();
        decidesLlmInvocationAndFallback();
    }

    @Test
    public void testDecidesLlmInvocationAndFallback() {
        decidesLlmInvocationAndFallback();
    }

    @Test
    public void testPlansEmptyAndTransportCommands() {
        plansEmptyAndTransportCommands();
    }

    @Test
    public void testPlansSearchVsZeroKey() {
        plansSearchVsZeroKey();
    }

    @Test
    public void testFiltersCandidatesAndBuildsRemainingQueue() {
        filtersCandidatesAndBuildsRemainingQueue();
    }

    @Test
    public void testFormatsTrackAndButtonLabels() {
        formatsTrackAndButtonLabels();
    }

    @Test
    public void testExtractsQueryFromExtras() {
        extractsQueryFromExtras();
    }

    public static void plansEmptyAndTransportCommands() {
        assertEquals(DjRemoteActionPlanner.ActionType.EMPTY,
                DjRemoteActionPlanner.plan("   ", true).type, "blank input");
        assertEquals(DjRemoteActionPlanner.ActionType.PAUSE,
                DjRemoteActionPlanner.plan("pause", true).type, "pause command");
        assertEquals(DjRemoteActionPlanner.ActionType.RESUME,
                DjRemoteActionPlanner.plan("계속 틀어", false).type, "resume command");
        assertEquals(DjRemoteActionPlanner.ActionType.NEXT,
                DjRemoteActionPlanner.plan("다음 곡", true).type, "next command");
        assertEquals(DjRemoteActionPlanner.ActionType.NEXT,
                DjRemoteActionPlanner.plan("다음곡", true).type, "next compact command");
        assertEquals(DjRemoteActionPlanner.ActionType.PREV,
                DjRemoteActionPlanner.plan("이전곡", false).type, "prev compact command");
        assertEquals(DjRemoteActionPlanner.ActionType.PAUSE,
                DjRemoteActionPlanner.plan("멈춰", true).type, "pause short command");
        assertEquals(DjRemoteActionPlanner.ActionType.PREV,
                DjRemoteActionPlanner.plan("previous song", false).type, "prev command");
        assertEquals(DjRemoteActionPlanner.ActionType.KARAOKE_OPEN,
                DjRemoteActionPlanner.plan("가사 보여줘", false).type, "open lyrics command");
        assertEquals(DjRemoteActionPlanner.ActionType.KARAOKE_CLOSE,
                DjRemoteActionPlanner.plan("hide lyrics", true).type, "close lyrics command");
        assertEquals(DjRemoteActionPlanner.ActionType.NOW_PLAYING,
                DjRemoteActionPlanner.plan("지금 무슨 노래야?", false).type, "now playing command");
    }

    public static void plansSearchVsZeroKey() {
        DjRemoteActionPlanner.Action withKey = DjRemoteActionPlanner.plan("play city pop classics", true);
        assertEquals(DjRemoteActionPlanner.ActionType.SEARCH_CANDIDATES, withKey.type, "byok play query");
        assertEquals("city pop classics", withKey.query, "extracted play query");

        DjRemoteActionPlanner.Action plainWithKey = DjRemoteActionPlanner.plan("IU 밤편지", true);
        assertEquals(DjRemoteActionPlanner.ActionType.SEARCH_CANDIDATES, plainWithKey.type, "plain text search");
        assertEquals("IU 밤편지", plainWithKey.query, "plain text query preserved");

        DjRemoteActionPlanner.Action withoutKey = DjRemoteActionPlanner.plan("잔잔한 재즈 노래 틀어줘", false);
        assertEquals(DjRemoteActionPlanner.ActionType.ZERO_KEY_SEARCH, withoutKey.type, "zero-key fallback");
        assertEquals("잔잔한 재즈", withoutKey.query, "zero-key extracted query");
    }

    public static void filtersCandidatesAndBuildsRemainingQueue() {
        List<DjQueue.Item> raw = Arrays.asList(
                new DjQueue.Item("aaaaaaaaaaa", "Track One", "Artist A"),
                new DjQueue.Item("bbbbbbbbbbb", "Track Teaser #shorts", "Artist B"),
                new DjQueue.Item("short", "Invalid ID", "Artist C"),
                new DjQueue.Item("aaaaaaaaaaa", "Track One", "Artist A"),
                new DjQueue.Item("ccccccccccc", "Track Two", "Artist D"),
                new DjQueue.Item("ddddddddddd", "Track Three", "Artist E")
        );
        List<DjQueue.Item> filtered = DjRemoteActionPlanner.filterCandidates(raw, 8);
        assertEquals(3, filtered.size(), "filtered candidate count");
        assertEquals("aaaaaaaaaaa", filtered.get(0).videoId, "first candidate");
        assertEquals("ccccccccccc", filtered.get(1).videoId, "second candidate");
        assertEquals("ddddddddddd", filtered.get(2).videoId, "third candidate");

        List<DjQueue.Item> remaining = DjRemoteActionPlanner.remainingAfterSelection(filtered, 0);
        assertEquals(2, remaining.size(), "remaining after picking index 0");
        assertEquals("ccccccccccc", remaining.get(0).videoId, "next queued item");
        assertTrue(DjRemoteActionPlanner.remainingAfterSelection(filtered, 9).isEmpty(), "out of range");

        List<DjQueue.Item> withComp = Arrays.asList(
                new DjQueue.Item("comp0000001", "올페스 - 머무르 7곡 꿈꾸던 어른이 되었나요? 26분", "ch"),
                new DjQueue.Item("single00001", "올페스 - 머무르 (Official Audio)", "ch")
        );
        List<DjQueue.Item> singleFirst = DjRemoteActionPlanner.filterCandidates(withComp, 8, "올페스 머무르");
        assertEquals("single00001", singleFirst.get(0).videoId, "planner puts single before compilation");
        assertEquals("comp0000001", singleFirst.get(1).videoId, "planner defers compilation");
        List<DjQueue.Item> playlistKept = DjRemoteActionPlanner.filterCandidates(withComp, 8, "올페스 플레이리스트");
        assertEquals("comp0000001", playlistKept.get(0).videoId, "planner keeps compilation first when requested");
    }

    public static void formatsTrackAndButtonLabels() {
        assertEquals("No active track",
                DjRemoteActionPlanner.formatTrackStatusLine(null), "null track");
        ActiveTrackContext playing = new ActiveTrackContext(
                "com.brave.browser", "Through the Night (Official)", "IU - Topic", 250000L, 12000L, true, 0L);
        assertEquals("Playing: IU - Through the Night",
                DjRemoteActionPlanner.formatTrackStatusLine(playing), "playing track label");
        assertEquals("Pause", DjRemoteActionPlanner.formatPlayPauseLabel(playing), "pause button when playing");

        ActiveTrackContext paused = new ActiveTrackContext(
                "com.brave.browser", "Blueming", "IU", 210000L, 5000L, false, 0L);
        assertEquals("Paused: IU - Blueming",
                DjRemoteActionPlanner.formatTrackStatusLine(paused), "paused track label");
        assertEquals("Play", DjRemoteActionPlanner.formatPlayPauseLabel(paused), "play button when paused");

        assertEquals("Lyrics: ON", DjRemoteActionPlanner.formatLyricsToggleLabel(true), "lyrics on label");
        assertEquals("Lyrics: OFF", DjRemoteActionPlanner.formatLyricsToggleLabel(false), "lyrics off label");
    }

    public static void extractsQueryFromExtras() {
        assertEquals("dev.opendrivedj.action.ASK_DJ",
                DjRemoteActionPlanner.ACTION_ASK_DJ, "ask dj action constant");
        assertEquals("dev.opendrivedj.extra.QUERY",
                DjRemoteActionPlanner.EXTRA_QUERY, "extra query constant");
        assertEquals("city pop",
                DjRemoteActionPlanner.extractQuery("  city pop  ", "ignored fallback"),
                "prefer EXTRA_QUERY over EXTRA_TEXT");
        assertEquals("drive music",
                DjRemoteActionPlanner.extractQuery("   ", "  drive music  "),
                "fallback to EXTRA_TEXT when EXTRA_QUERY blank");
        assertEquals("night jazz",
                DjRemoteActionPlanner.extractQuery(null, "night jazz"),
                "fallback to EXTRA_TEXT when EXTRA_QUERY null");
        assertEquals("",
                DjRemoteActionPlanner.extractQuery(null, "   "),
                "empty when both absent or blank");
        assertEquals("드라이브 신나는 노래",
                DjRemoteActionPlanner.extractQueryFromUri("opendrivedj://ask?q=%EB%93%9C%EB%9D%BC%EC%9D%B4%EB%B8%8C+%EC%8B%A0%EB%82%98%EB%8A%94+%EB%85%B8%EB%9E%98"),
                "decode utf-8 URI query");
        assertEquals("upbeat pop",
                DjRemoteActionPlanner.extractQueryFromUri("opendrivedj://ask?q=upbeat pop"),
                "plain space URI query");
        assertEquals("night drive",
                DjRemoteActionPlanner.extractQueryFromUri("opendrivedj://ask?query=night%20drive#top"),
                "query param alias with fragment");
        assertEquals("",
                DjRemoteActionPlanner.extractQueryFromUri("opendrivedj://ask"),
                "empty URI without query");
        assertEquals("",
                DjRemoteActionPlanner.extractQueryFromUri("https://example.com/?q=ignored"),
                "ignore non-opendrivedj scheme");
    }

    public static void decidesLlmInvocationAndFallback() {
        DjRemoteActionPlanner.Action search = DjRemoteActionPlanner.plan("드라이브 신나는 노래", true);
        DjRemoteActionPlanner.Action zeroKey = DjRemoteActionPlanner.plan("잔잔한 재즈", false);
        DjRemoteActionPlanner.Action pause = DjRemoteActionPlanner.plan("pause", true);
        DjRemoteActionPlanner.Action lyrics = DjRemoteActionPlanner.plan("가사 보여줘", false);

        assertTrue(DjRemoteActionPlanner.shouldInvokeLlm(search, true), "search invokes LLM when key present");
        assertTrue(DjRemoteActionPlanner.shouldInvokeLlm(zeroKey, true), "zero-key invokes LLM when key present");
        assertTrue(!DjRemoteActionPlanner.shouldInvokeLlm(search, false), "skip LLM when no key");
        assertTrue(!DjRemoteActionPlanner.shouldInvokeLlm(pause, true), "transport pause bypasses LLM");
        assertTrue(!DjRemoteActionPlanner.shouldInvokeLlm(lyrics, true), "lyrics toggle bypasses LLM");

        DjLlmClient.DjPlan plan = new DjLlmClient.DjPlan(
                "playlist",
                Arrays.asList("City Pop 80s Drive", "Tatsuro Yamashita Ride On Time"),
                "",
                "80년대 시티팝 드라이브 선곡으로 준비했어요!");
        assertEquals("City Pop 80s Drive",
                DjRemoteActionPlanner.resolvePlannedQuery(plan, "드라이브"),
                "prefers LLM primary query");
        assertEquals("드라이브",
                DjRemoteActionPlanner.resolvePlannedQuery(null, "드라이브"),
                "null plan falls back to original query");
        assertEquals("드라이브",
                DjRemoteActionPlanner.resolvePlannedQuery(
                        new DjLlmClient.DjPlan("single", Collections.emptyList(), "", ""), "드라이브"),
                "empty plan falls back to original query");
    }
}
