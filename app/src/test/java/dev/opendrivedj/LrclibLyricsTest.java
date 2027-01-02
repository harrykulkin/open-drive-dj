package dev.opendrivedj;

import dev.opendrivedj.lyrics.FallbackLyricsFetcher;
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
        handlesChannelPrefixAsymmetricHyphenAndInlineBilingual();
        detectsPlusMashupMedleyTitlesWithoutFalsePositives();
        handlesReversedTitleArtistAndCoverFallbackScoring();
        fallbackParsesSyncedAndPlainLyrics();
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

    @Test
    public void testHandlesChannelPrefixAsymmetricHyphenAndInlineBilingual() {
        handlesChannelPrefixAsymmetricHyphenAndInlineBilingual();
    }

    @Test
    public void testDetectsPlusMashupMedleyTitlesWithoutFalsePositives() {
        detectsPlusMashupMedleyTitlesWithoutFalsePositives();
    }

    @Test
    public void testHandlesReversedTitleArtistAndCoverFallbackScoring() {
        handlesReversedTitleArtistAndCoverFallbackScoring();
    }

    @Test
    public void testFallbackParsesSyncedAndPlainLyrics() {
        fallbackParsesSyncedAndPlainLyrics();
    }

    public static void handlesReversedTitleArtistAndCoverFallbackScoring() {
        // Case 1: Reversed "Title - Artist" with rawArtist matching the 2nd segment (cover artist)
        LrclibLyrics.Extracted revWithArtist = LrclibLyrics.extractCandidates(
                "꿈꾸던 어른이 되었나요? - 채아", "채아");
        assertEquals("꿈꾸던 어른이 되었나요?", revWithArtist.titles.get(0),
                "reversed title extracted when rawArtist matches 2nd segment");
        assertEquals("채아", revWithArtist.artists.get(0),
                "reversed artist extracted when rawArtist matches 2nd segment");
        double[] sc1 = LrclibLyrics.scoreCandidateDetailed(
                "꿈꾸던 어른이 되었나요? (The Adult I Dreamed Of)", "MEOMURU (머무르)",
                true, 210.0, revWithArtist, 0L);
        assertTrue(sc1[1] >= 0.90, "title similarity high for original record");
        assertTrue(sc1[0] >= 0.55, "cover match passes minScore (0.55) with rawArtist");

        // Case 2: Reversed "Title - Artist" with empty rawArtist (short artist name must not trigger -0.20)
        LrclibLyrics.Extracted revEmpty = LrclibLyrics.extractCandidates(
                "꿈꾸던 어른이 되었나요? - 채아", "");
        double[] sc2 = LrclibLyrics.scoreCandidateDetailed(
                "꿈꾸던 어른이 되었나요? (The Adult I Dreamed Of)", "MEOMURU (머무르)",
                true, 210.0, revEmpty, 0L);
        assertTrue(sc2[1] >= 0.90, "swapped title similarity high for original record");
        assertTrue(sc2[0] >= 0.55, "swapped long title does not get false short-title -0.20 penalty");

        // Case 3: Genuine short-title mismatch still gets -0.20 penalty
        LrclibLyrics.Extracted shortTitle = LrclibLyrics.extractCandidates("가수A - 사랑", "가수A");
        double[] sc3 = LrclibLyrics.scoreCandidateDetailed(
                "사랑", "홍길동", true, 200.0, shortTitle, 0L);
        assertTrue(sc3[0] < 0.55, "short title with wrong artist remains penalized below minScore");

        // Case 4: Normal "Artist - Title" with matching rawArtist stays unchanged
        LrclibLyrics.Extracted normal = LrclibLyrics.extractCandidates("아이유 - 밤편지", "아이유");
        assertEquals("밤편지", normal.titles.get(0), "normal order title preserved");
        assertEquals("아이유", normal.artists.get(0), "normal order artist preserved");
    }

    public static void detectsPlusMashupMedleyTitlesWithoutFalsePositives() {
        assertTrue(LrclibLyrics.isMultiSongTitle("아일릿 - Magnetic + Cherish", "ILLIT"),
                "korean artist with plus mashup title");
        assertTrue(LrclibLyrics.isMultiSongTitle("NewJeans - Super Shy + ETA [Official MV]", "NewJeans"),
                "english plus mashup title with bracket noise");
        assertTrue(LrclibLyrics.isMultiSongTitle("Magnetic ＋ Cherish", "ILLIT"),
                "fullwidth plus mashup title");

        assertFalse(LrclibLyrics.isMultiSongTitle("IU - Eight (feat. SUGA)", "IU"),
                "featuring track not mashup");
        assertFalse(LrclibLyrics.isMultiSongTitle("Simon & Garfunkel - Bridge Over Troubled Water", ""),
                "ampersand artist not mashup");
        assertFalse(LrclibLyrics.isMultiSongTitle("Artist - Love & War", "Artist"),
                "ampersand title not mashup");
        assertFalse(LrclibLyrics.isMultiSongTitle("IU + Suga - Eight", "IU"),
                "artist collaboration with single song title not mashup");
        assertFalse(LrclibLyrics.isMultiSongTitle("Artist - Song [Eng + Kor]", "Artist"),
                "bracketed plus tag not mashup");
        assertFalse(LrclibLyrics.isMultiSongTitle("Artist - A+", "Artist"),
                "trailing plus without spaces not mashup");
        assertFalse(LrclibLyrics.isMultiSongTitle("Artist - 1 + 1", "Artist"),
                "single-char tokens not mashup");

        // Compilation / playlist patterns (screenshot regression: 7곡 ... 26분)
        assertTrue(LrclibLyrics.isMultiSongTitle("올페스 - 머무르 7곡 꿈꾸던 어른이 되었나요? 26분", "올페스"),
                "7-song 26-min compilation");
        assertTrue(LrclibLyrics.isCompilationTitle("올페스 - 머무르 7곡 꿈꾸던 어른이 되었나요? 26분"),
                "isCompilationTitle detects 7곡/26분");
        assertTrue(LrclibLyrics.isMultiSongTitle("발라드 10곡 연속", ""),
                "10-song count compilation");
        assertTrue(LrclibLyrics.isMultiSongTitle("아이유 히트곡 모음 Playlist", ""),
                "playlist/모음 compilation");
        assertTrue(LrclibLyrics.isMultiSongTitle("감성 발라드 1시간", ""),
                "1-hour compilation without explicit loop marker");
        assertTrue(LrclibLyrics.isMultiSongTitle("카페 재즈 30분", ""),
                "30-min compilation");

        // Non-compilation guards
        assertFalse(LrclibLyrics.isMultiSongTitle("아티스트 - 1분만", "아티스트"),
                "1분 single song not compilation");
        assertFalse(LrclibLyrics.isMultiSongTitle("이효리 - 10분", "이효리"),
                "10분 single song not compilation");
        assertFalse(LrclibLyrics.isMultiSongTitle("아이유 - 30분 전", "아이유"),
                "30분 전 not compilation");
        assertFalse(LrclibLyrics.isMultiSongTitle("아티스트 - 1곡", "아티스트"),
                "1곡 not compilation");
        assertFalse(LrclibLyrics.isMultiSongTitle("【1시간】 윤하 사건의 지평선 반복 듣기", "윤하"),
                "explicit 1h single-song loop not mashup");
        assertFalse(LrclibLyrics.isCompilationTitle("【1시간】 윤하 사건의 지평선 반복 듣기"),
                "explicit 1h single-song loop not compilation");
        assertFalse(LrclibLyrics.isMultiSongTitle("Lo-fi Beats 1 Hour Loop", ""),
                "english explicit 1h loop not mashup");
    }

    public static void handlesChannelPrefixAsymmetricHyphenAndInlineBilingual() {
        // Case 1: rawArtist matches channel prefix "일상 본능"
        LrclibLyrics.Extracted e1 = LrclibLyrics.extractCandidates(
                "일상 본능 - 아일릿 -체포하겠어 You’re Under Arrest",
                "일상 본능");
        assertEquals("아일릿", e1.artists.get(0), "channel prefix removed when matching rawArtist");
        assertFalse(e1.artists.contains("일상 본능"), "channel prefix excluded from artists");
        assertEquals("체포하겠어", e1.titles.get(0), "korean title prioritized first");
        assertTrue(e1.titles.contains("You’re Under Arrest"), "english alt title preserved");
        double e1Score = LrclibLyrics.scoreCandidate("체포하겠어", "ILLIT", true, 182.0, e1, 0L);
        assertTrue(e1Score >= 0.55, "matches ILLIT - 체포하겠어 above minScore (0.55)");

        // Case 2: rawArtist is empty / YouTube
        LrclibLyrics.Extracted e2 = LrclibLyrics.extractCandidates(
                "일상 본능 - 아일릿 -체포하겠어 You’re Under Arrest",
                "");
        assertEquals("아일릿", e2.artists.get(0), "tail artist selected on inline bilingual 3rd segment");
        assertEquals("체포하겠어", e2.titles.get(0), "korean title prioritized when rawArtist empty");
        assertTrue(e2.titles.contains("You’re Under Arrest"), "english alt preserved when rawArtist empty");

        // Case 3: hyphenated word without spaces is NOT split
        LrclibLyrics.Extracted e3 = LrclibLyrics.extractCandidates(
                "Artist - Lo-fi Chill Beat",
                "Artist");
        assertEquals("Artist", e3.artists.get(0), "artist kept for hyphenated word");
        assertEquals("Lo-fi Chill Beat", e3.titles.get(0), "hyphenated word not split");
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

    public static void fallbackParsesSyncedAndPlainLyrics() {
        LrclibLyrics.Track synced = FallbackLyricsFetcher.parseTrack(
                "다들 이렇게 사는걸까", "머무르",
                "[00:14.71]현관문 닫고 불을 켜놓고\n[00:18.70]가방도 못 풀고 주저 앉아", 222_680L);
        assertTrue(synced != null && synced.synced, "synced LRC keeps synced=true");
        assertEquals(2, synced.lines.size(), "synced LRC parses 2 lines");
        assertEquals(222_680L, synced.durationMs, "synced LRC preserves durationMs");

        LrclibLyrics.Track plain = FallbackLyricsFetcher.parseTrack(
                "어른인 척 하는 중", "머무르",
                "베개 자국이 남은 얼굴로\n현관 앞에서 나는 멈춰서\n\n어른인 척 하는 중", 256_000L);
        assertTrue(plain != null && !plain.synced, "plain lyrics fallback sets synced=false");
        assertEquals(3, plain.lines.size(), "plain lyrics skips blank lines");
        assertEquals("베개 자국이 남은 얼굴로", plain.lines.get(0).text, "plain line 0 matches");
        assertEquals(256_000L, plain.durationMs, "plain lyrics preserves durationMs");

        assertTrue(FallbackLyricsFetcher.parseTrack("t", "a", "", 1000L) == null, "empty lyrics returns null");
        assertTrue(FallbackLyricsFetcher.parseTrack("t", "a", "   \n  ", 1000L) == null, "blank lyrics returns null");
    }
}
