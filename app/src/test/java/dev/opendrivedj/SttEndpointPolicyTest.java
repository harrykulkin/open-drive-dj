package dev.opendrivedj;

import dev.opendrivedj.auto.SttEndpointPolicy;
import dev.opendrivedj.assist.BrowserUnmutePolicy;

import static dev.opendrivedj.TestAssert.assertFalse;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class SttEndpointPolicyTest {
    public static void runAll() {
        assertTrue(SttEndpointPolicy.looksUnfinished("오늘 노래 추천해 주는데"), "ko unfinished");
        assertTrue(SttEndpointPolicy.looksUnfinished("play jazz and"), "en unfinished");
        assertFalse(SttEndpointPolicy.shouldCommitPartial("오늘 노래 추천해 주는데", 1000L, 2500L, 4200L),
                "wait longer when unfinished");
        assertTrue(SttEndpointPolicy.shouldCommitPartial("오늘 노래 추천해 주는데", 1000L, 2500L, 5000L),
                "commit after unfinished silence");
        assertTrue(SttEndpointPolicy.shouldCommitPartial("노래 틀어줘", 1000L, 2000L, 3600L),
                "commit promptly when complete");

        assertTrue(SttEndpointPolicy.isMusicRequest("노래 틀어줘"), "ko music request");
        assertTrue(SttEndpointPolicy.isMusicRequest("play lo-fi beats"), "en music request");
        assertFalse(SttEndpointPolicy.isMusicRequest("뉴스 틀어줘"), "news removed from OpenDriveDJ");
        assertTrue(SttEndpointPolicy.isKaraokeOpenRequest("show lyrics"), "karaoke open");
        assertTrue(SttEndpointPolicy.isKaraokeCloseRequest("가사 닫아줘"), "karaoke close");

        // Assist flavor unmute policy guards
        assertTrue(BrowserUnmutePolicy.matchesUnmuteLabel("탭하여 음소거 해제", ""), "ko unmute pill");
        assertTrue(BrowserUnmutePolicy.matchesUnmuteLabel("", "Tap to unmute"), "en unmute pill");
        assertFalse(BrowserUnmutePolicy.matchesUnmuteLabel("음소거", ""), "must never match mute");
        assertFalse(BrowserUnmutePolicy.matchesUnmuteLabel("Mute", "Mute"), "must never match en mute");
        assertTrue(BrowserUnmutePolicy.isValidUnmuteBounds(24, 180, 380, 270, 1080, 2340), "valid top-left pill");
        assertFalse(BrowserUnmutePolicy.isValidUnmuteBounds(0, 0, 1080, 2340, 1080, 2340), "reject full-screen wrapper");
    }
}
