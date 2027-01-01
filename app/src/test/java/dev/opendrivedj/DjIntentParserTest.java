package dev.opendrivedj;

import dev.opendrivedj.dj.DjIntentParser;
import org.junit.Test;

import static dev.opendrivedj.TestAssert.assertEquals;

public final class DjIntentParserTest {
    public static void runAll() {
        parsesTransportAndKaraokeCommands();
        extractsPlayQueriesInEnglishAndKorean();
    }

    @Test
    public void testParsesTransportAndKaraokeCommands() {
        parsesTransportAndKaraokeCommands();
    }

    @Test
    public void testExtractsPlayQueriesInEnglishAndKorean() {
        extractsPlayQueriesInEnglishAndKorean();
    }

    public static void parsesTransportAndKaraokeCommands() {
        assertEquals(DjIntentParser.Type.PAUSE, DjIntentParser.parse("노래 멈춰").type, "ko pause");
        assertEquals(DjIntentParser.Type.PAUSE, DjIntentParser.parse("멈춰").type, "ko pause short");
        assertEquals(DjIntentParser.Type.PAUSE, DjIntentParser.parse("멈춰줘").type, "ko pause polite");
        assertEquals(DjIntentParser.Type.PAUSE, DjIntentParser.parse("일시 정지").type, "ko pause spaced");
        assertEquals(DjIntentParser.Type.PAUSE, DjIntentParser.parse("pause").type, "en pause");
        assertEquals(DjIntentParser.Type.RESUME, DjIntentParser.parse("resume").type, "en resume");
        assertEquals(DjIntentParser.Type.NEXT, DjIntentParser.parse("다음 곡").type, "ko next");
        assertEquals(DjIntentParser.Type.NEXT, DjIntentParser.parse("다음곡").type, "ko next compact");
        assertEquals(DjIntentParser.Type.PREV, DjIntentParser.parse("이전곡").type, "ko prev compact");
        assertEquals(DjIntentParser.Type.PREV, DjIntentParser.parse("previous song").type, "en prev");
        assertEquals(DjIntentParser.Type.KARAOKE_OPEN, DjIntentParser.parse("가사 화면 띄워줘").type, "ko karaoke open");
        assertEquals(DjIntentParser.Type.KARAOKE_OPEN, DjIntentParser.parse("가사 보여줘").type, "ko lyrics show");
        assertEquals(DjIntentParser.Type.KARAOKE_CLOSE, DjIntentParser.parse("close lyrics").type, "en karaoke close");
        assertEquals(DjIntentParser.Type.NOW_PLAYING, DjIntentParser.parse("지금 무슨 노래야?").type, "ko now playing");
    }

    public static void extractsPlayQueriesInEnglishAndKorean() {
        DjIntentParser.Intent en = DjIntentParser.parse("play city pop classics");
        assertEquals(DjIntentParser.Type.PLAY_QUERY, en.type, "en play type");
        assertEquals("city pop classics", en.query, "en play query");

        DjIntentParser.Intent ko = DjIntentParser.parse("잔잔한 재즈 노래 틀어줘");
        assertEquals(DjIntentParser.Type.PLAY_QUERY, ko.type, "ko play type");
        assertEquals("잔잔한 재즈", ko.query, "ko play query");
    }
}
