package dev.opendrivedj;

import dev.opendrivedj.lyrics.LrclibLyrics;
import org.junit.Test;

import java.util.List;

import static dev.opendrivedj.TestAssert.assertEquals;
import static dev.opendrivedj.TestAssert.assertFalse;
import static dev.opendrivedj.TestAssert.assertTrue;

public final class LrclibLyricsTest {
    public static void runAll() {
        normalizesYouTubeTitlesAndSyncsLrcLines();
        extractsNoisyLiveTitlesAndRanksBySimilarity();
        cacheRespectsHitAndMissTtl();
        detectsCompilationAndLoopWithModuloSync();
        combinesBadgesWithoutDuplicates();
        stripsAwardAndEventNoise();
        generatesTrailingTokenDropCandidatesAndGuardsDuration();
    }

    @Test
    public void testNormalizesYouTubeTitlesAndSyncsLrcLines() {
        normalizesYouTubeTitlesAndSyncsLrcLines();
    }

    @Test
    public void testExtractsNoisyLiveTitlesAndRanksBySimilarity() {
        extractsNoisyLiveTitlesAndRanksBySimilarity();
    }

    @Test
    public void testCacheRespectsHitAndMissTtl() {
        cacheRespectsHitAndMissTtl();
    }

    @Test
    public void testDetectsCompilationAndLoopWithModuloSync() {
        detectsCompilationAndLoopWithModuloSync();
    }

    @Test
    public void testCombinesBadgesWithoutDuplicates() {
        combinesBadgesWithoutDuplicates();
    }

    @Test
    public void testStripsAwardAndEventNoise() {
        stripsAwardAndEventNoise();
    }

    @Test
    public void testGeneratesTrailingTokenDropCandidatesAndGuardsDuration() {
        generatesTrailingTokenDropCandidatesAndGuardsDuration();
    }

    public static void stripsAwardAndEventNoise() {
        LrclibLyrics.Extracted e1 = LrclibLyrics.extractCandidates("아일릿 - It's Me 우수작품상", "YouTube");
        assertEquals("It's Me", e1.titles.get(0), "award suffix stripped from title");
        assertEquals("아일릿", e1.artists.get(0), "ko artist preserved");
        double e1Score = LrclibLyrics.scoreCandidate("It's Me", "ILLIT (아일릿)", true, 138.0, e1, 138_000L);
        assertTrue(e1Score >= 0.90, "e1 matches LRCLIB ILLIT (아일릿) record");

        LrclibLyrics.Extracted e2 = LrclibLyrics.extractCandidates(
                "아일릿 - It's Me 2026 시상식 축하무대", "YouTube");
        assertEquals("It's Me", e2.titles.get(0), "year + ceremony + congratulatory stage stripped");

        LrclibLyrics.Extracted e3 = LrclibLyrics.extractCandidates(
                "아이유 - 밤편지 (최우수상 수상)", "IU Official");
        assertEquals("밤편지", e3.titles.get(0), "bracketed award stripped");
        assertFalse(e3.titles.contains("최우수상 수상"), "bracketed award not kept as alt");

        LrclibLyrics.Extracted e4 = LrclibLyrics.extractCandidates(
                "ILLIT - It's Me 대상 수상", "ILLIT");
        assertEquals("It's Me", e4.titles.get(0), "trailing grand prize stripped");

        LrclibLyrics.Extracted e5 = LrclibLyrics.extractCandidates(
                "ILLIT - It's Me Special Stage", "ILLIT");
        assertEquals("It's Me", e5.titles.get(0), "english special stage stripped");

        LrclibLyrics.Extracted soloAward = LrclibLyrics.extractCandidates("가수 - 대상", "가수");
        assertEquals("대상", soloAward.titles.get(0), "standalone award-word title preserved");
    }

    public static void generatesTrailingTokenDropCandidatesAndGuardsDuration() {
        List<String> drops = LrclibLyrics.trailingTokenDropCandidates("It's Me 미지 행사 꼬리말", 3);
        assertEquals(3, drops.size(), "3 trailing drop candidates");
        assertEquals("It's Me 미지 행사", drops.get(0), "first drop");
        assertEquals("It's Me 미지", drops.get(1), "second drop");
        assertEquals("It's Me", drops.get(2), "third drop");

        List<String> shortDrops = LrclibLyrics.trailingTokenDropCandidates("A B", 3);
        assertTrue(shortDrops.isEmpty(), "1-char candidate rejected");

        assertTrue(LrclibLyrics.isDurationCompatible(138_000L, 138.0, 25.0), "exact duration ok");
        assertTrue(LrclibLyrics.isDurationCompatible(138_000L, 155.0, 25.0), "close duration ok");
        assertFalse(LrclibLyrics.isDurationCompatible(138_000L, 278.0, 35.0), "far duration rejected");
        assertTrue(LrclibLyrics.isDurationCompatible(0L, 278.0, 25.0), "unknown track duration allowed");
        assertTrue(LrclibLyrics.isDurationCompatible(138_000L, 0.0, 25.0), "unknown candidate duration allowed");
    }

    public static void detectsCompilationAndLoopWithModuloSync() {
        assertTrue(LrclibLyrics.isCompilationTitle("아이유 히트곡 모음 Playlist"), "ko compilation");
        assertTrue(LrclibLyrics.isCompilationTitle("데이식스 킬링보이스 라이브"), "killing voice");
        assertTrue(LrclibLyrics.isCompilationTitle("90s Ballad Medley"), "medley");
        assertFalse(LrclibLyrics.isCompilationTitle("IU - Through the Night [Official MV]"), "single mv");

        assertTrue(LrclibLyrics.isLoopTitle("【1시간】 윤하 사건의 지평선 반복 듣기"), "ko 1h loop");
        assertTrue(LrclibLyrics.isLoopTitle("Lo-fi Beats 1 Hour Loop"), "en loop");
        assertFalse(LrclibLyrics.isLoopTitle("IU - Blueming"), "non-loop");

        String stripped = LrclibLyrics.stripLoopNoise("【1시간 반복】 윤하 사건의 지평선 (1 hour loop)");
        assertEquals("윤하 사건의 지평선", stripped, "loop noise stripped");

        assertEquals(30_000L, LrclibLyrics.effectivePositionMs(270_000L, 240_000L, true), "modulo wrap");
        assertEquals(270_000L, LrclibLyrics.effectivePositionMs(270_000L, 240_000L, false), "no wrap when off");
        assertEquals(270_000L, LrclibLyrics.effectivePositionMs(270_000L, 0L, true), "no wrap when duration 0");
    }

    public static void combinesBadgesWithoutDuplicates() {
        assertEquals("[2/8] (원곡) (반복)",
                LrclibLyrics.combineBadges("[2/8]", LrclibLyrics.BADGE_ORIGINAL, LrclibLyrics.BADGE_LOOP, "(원곡)"),
                "badges merged cleanly");
    }

    public static void normalizesYouTubeTitlesAndSyncsLrcLines() {
        String[] norm = LrclibLyrics.normalizeTrack("아이유 (IU) - 밤편지 [Official MV] - YouTube", "1theK - Topic");
        assertEquals("밤편지", norm[0], "normalized title");
        assertEquals("아이유", norm[1], "normalized artist");

        String lrc = "[00:05.00]이 밤 그날의 반딧불을\n[00:10.50]당신의 창 가까이 보낼게요\n[00:16.00]음 사랑한다는 말이에요\n";
        List<LrclibLyrics.Line> lines = LrclibLyrics.parseLrc(lrc);
        assertEquals(3, lines.size(), "parsed LRC count");

        LrclibLyrics.Window intro = LrclibLyrics.windowAt(lines, 2000L);
        assertEquals("이 밤 그날의 반딧불을", intro.next, "intro next line");

        LrclibLyrics.Window mid = LrclibLyrics.windowAt(lines, 11000L);
        assertEquals("이 밤 그날의 반딧불을", mid.prev, "mid prev line");
        assertEquals("당신의 창 가까이 보낼게요", mid.current, "mid current line");
        assertEquals("음 사랑한다는 말이에요", mid.next, "mid next line");
    }

    public static void extractsNoisyLiveTitlesAndRanksBySimilarity() {
        LrclibLyrics.Extracted e1 = LrclibLyrics.extractCandidates(
                "아이유(IU) - 밤편지 (Through the Night) Live Clip [스케치북]",
                "1theK");
        assertEquals("밤편지", e1.titles.get(0), "e1 primary title");
        assertTrue(e1.titles.contains("Through the Night"), "e1 bilingual title");
        assertEquals("아이유", e1.artists.get(0), "e1 primary artist");
        assertTrue(e1.artists.contains("IU"), "e1 bilingual artist");
        assertFalse(e1.artists.contains("1theK"), "e1 channel noise filtered");

        LrclibLyrics.Extracted e2 = LrclibLyrics.extractCandidates(
                "데이식스(DAY6) '예뻤어' 밴드 라이브 콘서트 [킬링보이스]",
                "dingo music");
        assertEquals("예뻤어", e2.titles.get(0), "e2 quoted title");
        assertTrue(e2.artists.contains("데이식스"), "e2 ko artist");
        assertTrue(e2.artists.contains("DAY6"), "e2 en artist");

        LrclibLyrics.Extracted e3 = LrclibLyrics.extractCandidates(
                "우효(OOHYO) - 청춘 (DAY) [Official Audio]",
                "OOHYO");
        double rightScore = LrclibLyrics.scoreCandidate(
                "Youth(DAY)", "OOHYO (우효)", true, 225.0, e3, 260_000L);
        double wrongScore = LrclibLyrics.scoreCandidate(
                "청춘", "WrongArtist", true, 225.0, e3, 260_000L);
        assertTrue(rightScore > wrongScore, "rightScore > wrongScore");
        assertTrue(rightScore >= 0.85, "rightScore >= 0.85");

        LrclibLyrics.Extracted e4 = LrclibLyrics.extractCandidates("윤하 사건의 지평선 라이브 직캠 4K", "YouTube");
        double spaceScore = LrclibLyrics.scoreCandidate(
                "사건의 지평선", "윤하 (YOUNHA)", true, 300.0, e4, 305_000L);
        assertTrue(spaceScore >= 0.80, "space-separated artist+title score");

        LrclibLyrics.Extracted e5 = LrclibLyrics.extractCandidates(
                "ILLIT (아일릿) '체포하겠어 (You’re Under Arrest)' | PRESS START♥︎ ENCORE in JAPAN",
                "ILLIT");
        assertEquals("체포하겠어", e5.titles.get(0), "e5 quoted title with curly apostrophe");
        assertTrue(e5.titles.contains("You’re Under Arrest"), "e5 bilingual alt preserved");
        assertEquals("ILLIT", e5.artists.get(0), "e5 artist");
        assertTrue(e5.artists.contains("아일릿"), "e5 ko artist");
        double e5Score = LrclibLyrics.scoreCandidate("체포하겠어", "ILLIT", true, 182.0, e5, 0L);
        assertTrue(e5Score >= 0.90, "e5 exact LRCLIB hit score");

        LrclibLyrics.Extracted e6 = LrclibLyrics.extractCandidates(
                "Queen 'Don't Stop Me Now' Live",
                "Queen Official");
        assertEquals("Don't Stop Me Now", e6.titles.get(0), "e6 straight apostrophe inside quoted title");
    }

    public static void cacheRespectsHitAndMissTtl() {
        LrclibLyrics.clearCache();
        LrclibLyrics.Track tr = new LrclibLyrics.Track("Song", "Artist", List.of(), true);
        LrclibLyrics.putCache("song|artist", tr, 1_000L);
        assertTrue(LrclibLyrics.hasFreshEntry("song|artist", 60_000L), "hit fresh at +59s");
        assertFalse(LrclibLyrics.hasFreshEntry("song|artist", 1_000L + 5 * 60_000L + 1L), "hit expired");
    }
}
